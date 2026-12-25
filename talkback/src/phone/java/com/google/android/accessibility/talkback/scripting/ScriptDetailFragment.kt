/*
 * Copyright 2026 Backtalk contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

package com.google.android.accessibility.talkback.scripting

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.core.net.toUri
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import com.google.android.accessibility.talkback.R

class ScriptDetailFragment : ScriptScreenFragment() {

  public override fun getTitle(): CharSequence =
    store.find(scriptId)?.manifest?.name ?: getText(R.string.title_pref_scripts)

  override fun state(): Any? = store.find(scriptId)?.let { it.manifest to it.revision }

  override fun build(screen: PreferenceScreen) {
    val script = orClose(store.find(scriptId)) ?: return
    val context = requireContext()
    val manifest = script.manifest
    screen.switch(getString(R.string.script_enabled), null, script.enabled) {
      store.setEnabled(scriptId, it)
    }
    screen.info(manifest.name, context.scriptAbout(manifest))
    manifest.compatibilityWarning(context)?.let {
      screen.info(getString(R.string.script_compatibility_title), it)
    }
    manifest.homepage?.let { address ->
      screen.action(getString(R.string.script_homepage)) {
        val title = getString(R.string.script_homepage_confirm_title)
        confirm(title, address, R.string.script_homepage_open) { open(address) }
      }
    }
    if (manifest.settings.isNotEmpty()) {
      screen.link(
        getString(R.string.script_settings_category),
        null,
        ScriptSettingsFragment::class.java,
        scriptId,
      )
    }
    addPermissions(screen.category(getString(R.string.script_permissions_title)), script)
    if (manifest.commands.isNotEmpty()) {
      addCommands(screen.category(getString(R.string.script_commands_category)), manifest)
    }
    addManagement(screen.category(getString(R.string.script_manage_category)), manifest)
  }

  private fun addPermissions(category: PreferenceGroup, script: InstalledScript) {
    val declared = ScriptPermission.entries.filter { it in script.manifest.permissions }
    if (declared.isEmpty()) {
      category.info(getString(R.string.script_permissions_none))
      return
    }
    category.info(getString(R.string.script_permissions_summary))
    for (permission in declared) {
      category.switch(requireContext().permissionText(permission), null, script.has(permission)) {
        store.setGranted(scriptId, permission, it)
      }
    }
  }

  private fun addCommands(category: PreferenceGroup, manifest: ScriptManifest) {
    for (command in manifest.commands) {
      val summary =
        store
          .bindingsOf(scriptId, command)
          .filter { store.isBindingOn(scriptId, command.id, it) }
          .joinToString(", ") { requireContext().bindingText(it) }
          .ifEmpty { getString(R.string.script_binding_none) }
      category.link(command.title, summary, ScriptCommandFragment::class.java, scriptId) {
        putString(ScriptCommandFragment.ARG_COMMAND, command.id)
      }
    }
  }

  private fun addManagement(category: PreferenceGroup, manifest: ScriptManifest) {
    category.action(getString(R.string.script_move_up), getString(R.string.script_order_summary)) {
      store.move(scriptId, -1)
    }
    category.action(getString(R.string.script_move_down)) { store.move(scriptId, 1) }
    category.link(
      getString(R.string.script_log),
      getString(R.string.script_log_summary),
      ScriptLogFragment::class.java,
      scriptId,
    )
    category.action(getString(R.string.nika_script_share), getString(R.string.nika_script_share_note)) {
      withKeyCheck { shareScript(manifest) }
    }
    category.action(getString(R.string.nika_script_copy)) { withKeyCheck { copyCode() } }
    category.action(getString(R.string.script_clear_storage)) {
      store.storageClear(scriptId)
      toast(R.string.script_storage_cleared)
    }
    category.action(getString(R.string.script_remove)) {
      confirm(
        getString(R.string.script_remove_title, manifest.name),
        getString(R.string.script_remove_message),
        R.string.script_remove,
      ) {
        store.remove(scriptId)
        ScriptLog.clear(scriptId)
        toast(getString(R.string.script_removed, manifest.name))
      }
    }
  }

  /** Asks first when the code has something like the key of a service. The settings are kept apart and are never sent. */
  private fun withKeyCheck(go: () -> Unit) {
    val secret =
      store.codeFiles(scriptId).any { (_, file) ->
        val text = file.readText()
        com.google.android.accessibility.utils.NikaSecrets.hide(text) != text
      }
    if (!secret) return go()
    confirm(getString(R.string.nika_script_key_title), getString(R.string.nika_script_key_message), R.string.nika_script_key_yes, go)
  }

  /** One file goes as .js, several go as .zip; Nika installs both. */
  private fun shareScript(manifest: ScriptManifest) {
    val context = requireContext()
    try {
      val files = store.codeFiles(scriptId)
      val dir = java.io.File(context.externalCacheDir ?: throw java.io.IOException("no storage"), "nika-share")
      dir.mkdirs()
      val name = manifest.name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "").trim().take(60).ifEmpty { scriptId }
      val single = files.singleOrNull()
      val out = java.io.File(dir, name + (if (single != null) ".js" else ".zip"))
      if (single != null) {
        single.second.copyTo(out, overwrite = true)
      } else {
        java.util.zip.ZipOutputStream(out.outputStream()).use { zip ->
          for ((path, file) in files) {
            zip.putNextEntry(java.util.zip.ZipEntry(path))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
          }
        }
      }
      val uri =
        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".providers.FileProvider", out)
      val send =
        Intent(Intent.ACTION_SEND)
          .setType(if (single != null) "text/javascript" else "application/zip")
          .putExtra(Intent.EXTRA_STREAM, uri)
          .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      send.clipData = android.content.ClipData.newRawUri("", uri)
      startActivity(Intent.createChooser(send, null))
    } catch (e: Exception) {
      com.google.android.accessibility.utils.NikaDiag.log("script", "the script was not shared: $e")
      toast(R.string.nika_script_share_failed)
    }
  }

  private fun copyCode() {
    val code = store.readFile(scriptId, ScriptPackage.MAIN)?.toString(Charsets.UTF_8).orEmpty()
    // The clipboard of Android does not take more than about a megabyte, two bytes for a letter.
    if (code.isEmpty() || code.length > 300_000 || store.codeFiles(scriptId).size > 1) {
      toast(R.string.nika_script_too_big)
      return
    }
    val manager =
      requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    try {
      manager.setPrimaryClip(android.content.ClipData.newPlainText("script", code))
      toast(R.string.nika_script_copied)
    } catch (e: RuntimeException) {
      toast(R.string.nika_script_too_big)
    }
  }

  private fun open(address: String) =
    try {
      startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
    } catch (e: ActivityNotFoundException) {
      toast(getString(R.string.script_homepage_failed, address))
    }
}
