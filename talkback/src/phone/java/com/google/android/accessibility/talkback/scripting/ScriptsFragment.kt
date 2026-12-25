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

import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import com.google.android.accessibility.talkback.R
import java.io.File
import java.io.IOException

private const val AGENT = "ai-agent"

/** The creation whose cancel button already got the focus. */
private var focusedWork = 0L

class ScriptsFragment : ScriptInstallFragment() {
  private val openScript =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri?.let(::importScript)
    }

  private val adaptScript =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri?.let(::adaptFromFile)
    }

  public override fun getTitle(): CharSequence = getText(R.string.title_pref_scripts)

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    val path = arguments?.getString(ARG_IMPORT_FILE) ?: return
    // Asked about once, not again when the screen is recreated.
    arguments?.remove(ARG_IMPORT_FILE)
    if (savedInstanceState != null) return
    // Only ScriptImportActivity's copy, whatever path the arguments name.
    val file = File(requireContext().cacheDir, ScriptImportActivity.SHARED_FILE)
    if (File(path) != file) return
    read {
      try {
        file.readBytes()
      } finally {
        file.delete()
      }
    }
  }

  // NikaDimScript188: the screen "Scripts" keeps the low brightness of the hidden screen
  override fun onResume() {
    super.onResume()
    focusCancel(1200, 3)
    val nikaB = com.google.android.accessibility.utils.widget.DialogUtils.nikaDimBrightness
    if (nikaB >= 0f) {
      activity?.window?.let { w ->
        val nikaA = w.attributes
        nikaA.screenBrightness = nikaB
        w.attributes = nikaA
      }
    }
  }

  override fun onPause() {
    activity?.window?.let { w ->
      val nikaA = w.attributes
      nikaA.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
      w.attributes = nikaA
    }
    super.onPause()
  }

  private val workListener = {
    if (isAdded) {
      rebuild()
      focusCancel(700, 3)
    }
  }

  /**
   * Nika 838: when the creation has begun, the focus goes to the button that cancels it. Once for every creation, so it never
   * takes the focus away from where the person went.
   */
  private fun focusCancel(delay: Long, tries: Int) {
    val work = com.google.android.accessibility.talkback.nikafocus.NikaPluginWork
    val began = work.startedAt
    if (!work.active || focusedWork == began) return
    view?.postDelayed(
      {
        if (isResumed && work.active && work.startedAt == began && focusedWork != began) {
          val title = getString(R.string.nika_pw_cancel)
          val screen = preferenceScreen
          val index = (0 until screen.preferenceCount).firstOrNull { screen.getPreference(it).title == title } ?: -1
          val row = if (index < 0) null else listView?.findViewHolderForAdapterPosition(index)?.itemView
          val window = activity?.hasWindowFocus() == true
          val ok =
            window &&
              row?.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) == true
          com.google.android.accessibility.utils.NikaDiag.log("script", "the focus on the cancel button: $ok, the window $window")
          if (ok) focusedWork = began
          else {
            if (index >= 0) listView?.scrollToPosition(index)
            if (tries > 0) focusCancel(900, tries - 1)
          }
        }
      },
      delay,
    )
  }

  override fun onStart() {
    com.google.android.accessibility.talkback.nikafocus.NikaPluginWork.addListener(workListener)
    super.onStart()
  }

  override fun onStop() {
    com.google.android.accessibility.talkback.nikafocus.NikaPluginWork.removeListener(workListener)
    super.onStop()
  }

  override fun state(): Any = store.all() to store.allOff

  /** Nika 836: a plugin is being written now: since when, and the way to stop it. */
  private fun buildWork(screen: PreferenceScreen) {
    val work = com.google.android.accessibility.talkback.nikafocus.NikaPluginWork
    if (!work.active || store.allOff || store.find(AGENT)?.enabled != true) return
    val time = android.text.format.DateFormat.getTimeFormat(requireContext()).format(java.util.Date(work.startedAt))
    screen.info(getString(R.string.nika_pw_title, time), getString(R.string.nika_pw_note))
    screen.action(getString(R.string.nika_pw_cancel)) {
      if (!runAgent("cancelPlugin")) {
        com.google.android.accessibility.talkback.nikafocus.NikaLocalAi.cancel()
        work.set(requireContext(), "stop")
        toast(getString(R.string.nika_pw_cancelled))
      }
    }
  }

  override fun build(screen: PreferenceScreen) {
    buildWork(screen)
    screen.switch(
      getString(R.string.scripts_all_off),
      getString(R.string.scripts_all_off_summary),
      store.allOff,
    ) {
      store.allOff = it
    }
    screen.action(getString(R.string.script_import), getString(R.string.script_import_summary)) {
      openScript.launch(arrayOf("*/*"))
    }
    screen.action(getString(R.string.nika_plugin_create), getString(R.string.nika_plugin_create_summary)) {
      startAgent("createPlugin")
    }
    screen.action(getString(R.string.nika_plugin_paste), getString(R.string.nika_plugin_paste_summary)) {
      pasteScript()
    }
    screen.action(getString(R.string.nika_adapt_file), getString(R.string.nika_adapt_file_summary)) {
      adaptScript.launch(arrayOf("*/*"))
    }
    screen.item(Preference(requireContext()), getString(R.string.script_sources)) {
      fragment = ScriptSourcesFragment::class.java.name
    }
    if (store.find(ScriptStore.EXAMPLE_ID) == null) {
      screen.action(
        getString(R.string.script_add_example),
        getString(R.string.script_add_example_summary),
      ) {
        read { store.exampleBytes() }
      }
    }
    val (global, app) = store.all().filter { it.id != "ai-agent" }.partition { it.manifest.isGlobal }
    if (global.isEmpty() && app.isEmpty()) screen.info(getString(R.string.scripts_none))
    for ((title, scripts) in
      listOf(R.string.scripts_category_app to app, R.string.scripts_category_global to global)) {
      if (scripts.isEmpty()) continue
      val category = screen.category(getString(title))
      scripts.forEach {
        category.link(
          it.manifest.name,
          requireContext().scriptSummary(it),
          ScriptDetailFragment::class.java,
          it.id,
        )
      }
    }
  }

  private fun pasteScript() {
    val manager = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    val clip = manager.primaryClip
    var text = ""
    if (clip != null && clip.itemCount > 0) {
      text = clip.getItemAt(0).coerceToText(requireContext()).toString()
    }
    if (!text.contains("manifest")) {
      toast(getString(R.string.nika_plugin_paste_empty))
      return
    }
    read { text.toByteArray(Charsets.UTF_8) }
  }

  private fun adaptFromFile(uri: Uri) {
    val resolver = requireContext().contentResolver
    val bytes =
      try {
        resolver.openInputStream(uri)?.use { it.readAtMost(ScriptPackage.MAX_BYTES + 1) }
      } catch (e: Exception) {
        null
      }
    val text = bytes?.toString(Charsets.UTF_8)?.trim().orEmpty()
    if (text.length < 10) {
      toast(getString(R.string.nika_plugin_paste_empty))
      return
    }
    val manager =
      requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE)
        as android.content.ClipboardManager
    manager.setPrimaryClip(android.content.ClipData.newPlainText("nika-adapt", text))
    startAgent("adaptFile")
  }

  private fun runAgent(command: String): Boolean =
    com.google.android.accessibility.talkback.macros.NikaScriptCmds.runner?.invoke(AGENT, command) == true

  private fun startAgent(command: String) {
    if (runAgent(command)) return
    val act = activity ?: return
    val agent = store.find(AGENT)
    com.google.android.accessibility.utils.NikaDiag.log(
      "script",
      "the agent does not answer: installed " + (agent != null) + ", on " + agent?.enabled + ", all off " + store.allOff,
    )
    android.app.AlertDialog.Builder(act)
      .setTitle(R.string.nika_agent_off_title)
      .setMessage(R.string.nika_agent_off_message)
      .setPositiveButton(R.string.nika_agent_off_yes) { _, _ -> wakeAgent(command) }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  /** Turns the agent on with its permissions, starts it again and runs the command as soon as it is ready. */
  private fun wakeAgent(command: String) {
    val context = context?.applicationContext ?: return
    if (store.find(AGENT) == null) NikaBuiltInAgent.reinstall(context, store)
    store.allOff = false
    store.find(AGENT)?.let { agent ->
      agent.manifest.permissions.filterNot { agent.has(it) }.forEach { store.setGranted(AGENT, it, true) }
    }
    store.setEnabled(AGENT, false)
    store.setEnabled(AGENT, true)
    val handler = android.os.Handler(android.os.Looper.getMainLooper())
    var tries = 0
    val again =
      object : Runnable {
        override fun run() {
          if (runAgent(command)) return
          tries++
          if (tries < 12) {
            handler.postDelayed(this, 500)
          } else {
            com.google.android.accessibility.utils.NikaDiag.log("script", "the agent did not start")
            android.widget.Toast.makeText(context, R.string.nika_agent_failed, android.widget.Toast.LENGTH_LONG).show()
          }
        }
      }
    handler.postDelayed(again, 700)
  }

  private fun importScript(uri: Uri) {
    val resolver = requireContext().contentResolver
    read {
      resolver.openInputStream(uri)?.use { it.readAtMost(ScriptPackage.MAX_BYTES + 1) }
        ?: throw IOException("The file could not be opened")
    }
  }

  companion object {
    /** A script to ask about installing as the screen opens, from [ScriptImportActivity]. */
    const val ARG_IMPORT_FILE = "import_file"
  }
}
