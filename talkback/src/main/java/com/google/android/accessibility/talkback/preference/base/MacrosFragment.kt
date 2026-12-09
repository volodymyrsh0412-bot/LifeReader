/*
 * Copyright 2026 Nika contributors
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

package com.google.android.accessibility.talkback.preference.base

import android.app.AlertDialog
import android.os.Bundle
import android.widget.EditText
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.macros.NikaMacros

/** Nika: the list of macros. */
class MacrosFragment : NikaKeysBaseFragment(R.xml.nika_list_preferences) {
  override val collapseSections: Boolean = false

  override fun getTitle(): CharSequence = folder ?: getText(R.string.nika_mac_title)

  private val importFile =
    registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
      val ctx = context
      if (uri != null && ctx != null) {
        try {
          val text = ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } ?: ""
          val n = NikaMacros.importText(ctx, text)
          android.widget.Toast.makeText(
              ctx,
              if (n > 0) getString(R.string.nika_mac_imported, n) else getString(R.string.nika_mac_file_error),
              android.widget.Toast.LENGTH_LONG,
            )
            .show()
          rebuild()
        } catch (e: Exception) {
          android.widget.Toast.makeText(ctx, R.string.nika_mac_file_error, android.widget.Toast.LENGTH_SHORT).show()
        }
      }
    }

  private val exportFile =
    registerForActivityResult(
      androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
      val ctx = context
      if (uri != null && ctx != null) {
        try {
          ctx.contentResolver.openOutputStream(uri)?.use { it.write(NikaMacros.toJson(NikaMacros.load(ctx)).toByteArray()) }
          android.widget.Toast.makeText(ctx, R.string.nika_mac_exported, android.widget.Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
          android.widget.Toast.makeText(ctx, R.string.nika_mac_file_error, android.widget.Toast.LENGTH_SHORT).show()
        }
      }
    }

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    rebuild()
  }

  override fun onResume() {
    super.onResume()
    rebuild()
  }

  /** Version 152: the folder shown (null = the list of all: the folders and the macros without a folder). */
  private val folder: String?
    get() = arguments?.getString(ARG_FOLDER)

  private fun plain(ctx: android.content.Context, title: String, summary: String?, click: () -> Unit): Preference {
    val p = Preference(ctx)
    p.title = title
    if (summary != null) p.summary = summary
    p.isPersistent = false
    p.setOnPreferenceClickListener {
      click()
      true
    }
    return p
  }

  private fun rebuild() {
    val ctx = context ?: return
    // An empty group from the XML is removed by the settings filter, so the rows go on the screen itself.
    val group: PreferenceGroup = preferenceScreen ?: return
    group.removeAll()
    val here = folder
    group.addPreference(
      plain(ctx, getString(R.string.nika_mac_add), getString(R.string.nika_mac_summary)) {
        askName(null, "") { name ->
          val all = NikaMacros.load(ctx)
          all.add(NikaMacros.Macro(NikaMacros.newId(), name, folder = here.orEmpty()))
          NikaMacros.save(ctx, all)
          rebuild()
        }
      }
    )
    if (here == null) {
      group.addPreference(
        plain(ctx, getString(R.string.nika_mf_add), null) {
          askName(getString(R.string.nika_mf_add), "", getString(R.string.nika_mf_name_hint)) { name ->
            NikaMacros.addFolder(ctx, name)
            rebuild()
          }
        }
      )
      group.addPreference(plain(ctx, getString(R.string.nika_mac_import), null) { importFile.launch(arrayOf("*/*")) })
      group.addPreference(plain(ctx, getString(R.string.nika_mac_export_all), null) { exportFile.launch("nika-macros.json") })
    } else {
      group.addPreference(
        plain(ctx, getString(R.string.nika_mf_rename, here), null) {
          askName(getString(R.string.nika_mf_rename, here), here, getString(R.string.nika_mf_name_hint)) { name ->
            NikaMacros.renameFolder(ctx, here, name)
            arguments?.putString(ARG_FOLDER, name)
            activity?.title = name
            rebuild()
          }
        }
      )
      group.addPreference(
        plain(ctx, getString(R.string.nika_mf_delete), getString(R.string.nika_mf_delete_summary)) {
          val act = activity ?: return@plain
          AlertDialog.Builder(act)
            .setTitle(getString(R.string.nika_mf_delete) + ": " + here)
            .setPositiveButton(android.R.string.ok) { _, _ ->
              NikaMacros.deleteFolder(ctx, here)
              parentFragmentManager.popBackStack()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        }
      )
    }
    val all = NikaMacros.load(ctx)
    if (here == null) {
      for (f in NikaMacros.folders(ctx)) {
        val p = Preference(ctx)
        p.title = getString(R.string.nika_mf_folder, f)
        p.summary = getString(R.string.nika_mf_count, all.count { it.folder == f })
        p.isPersistent = false
        p.fragment = MacrosFragment::class.java.name
        p.extras.putString(ARG_FOLDER, f)
        group.addPreference(p)
      }
    }
    val shown = all.filter { it.folder == here.orEmpty() }
    if (shown.isEmpty()) {
      val none = Preference(ctx)
      none.title = getString(if (here == null) R.string.nika_mac_empty else R.string.nika_mf_empty)
      none.isSelectable = false
      none.isPersistent = false
      group.addPreference(none)
    }
    for (m in shown) {
      val p = MacroRow(ctx)
      p.title = m.name
      p.summary = getString(R.string.nika_mac_steps, m.steps.size)
      p.isPersistent = false
      p.fragment = MacroEditFragment::class.java.name
      p.extras.putString(MacroEditFragment.ARG_ID, m.id)
      p.move = { chooseMacroFolder(this, m.id) { rebuild() } }
      group.addPreference(p)
    }
  }

  /** A row of a macro with the accessibility action "Move to a folder". */
  private class MacroRow(context: android.content.Context) : Preference(context) {
    var move: (() -> Unit)? = null

    override fun onBindViewHolder(holder: androidx.preference.PreferenceViewHolder) {
      super.onBindViewHolder(holder)
      move?.let { f ->
        androidx.core.view.ViewCompat.addAccessibilityAction(holder.itemView, context.getString(R.string.nika_mf_move)) { _, _ ->
          f()
          true
        }
      }
    }
  }

  private fun askName(title: String?, initial: String, hint: String? = null, done: (String) -> Unit) {
    val act = activity ?: return
    val edit = EditText(act)
    edit.setText(initial)
    edit.hint = hint ?: getString(R.string.nika_mac_name_hint)
    AlertDialog.Builder(act)
      .setTitle(title ?: getString(R.string.nika_mac_add))
      .setView(edit)
      .setPositiveButton(android.R.string.ok) { _, _ ->
        val name = edit.text.toString().trim()
        if (name.isNotEmpty()) done(name)
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  companion object {
    const val ARG_FOLDER = "nika_macro_folder"
  }
}

/** Version 152: "Move to a folder": no folder, the folders, or a new folder. Used by the list and by a macro. */
fun chooseMacroFolder(fragment: androidx.fragment.app.Fragment, id: String, done: () -> Unit) {
  val act = fragment.activity ?: return
  val folders = NikaMacros.folders(act)
  val labels = ArrayList<String>()
  labels.add(act.getString(R.string.nika_mf_none))
  labels.addAll(folders)
  labels.add(act.getString(R.string.nika_mf_new))
  AlertDialog.Builder(act)
    .setTitle(R.string.nika_mf_move)
    .setItems(labels.toTypedArray()) { _, which ->
      when {
        which == 0 -> {
          NikaMacros.moveToFolder(act, id, "")
          done()
        }
        which <= folders.size -> {
          NikaMacros.moveToFolder(act, id, folders[which - 1])
          done()
        }
        else -> {
          val edit = EditText(act)
          edit.hint = act.getString(R.string.nika_mf_name_hint)
          AlertDialog.Builder(act)
            .setTitle(R.string.nika_mf_new)
            .setView(edit)
            .setPositiveButton(android.R.string.ok) { _, _ ->
              val name = edit.text.toString().trim()
              if (name.isNotEmpty()) {
                NikaMacros.moveToFolder(act, id, name)
                done()
              }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        }
      }
    }
    .setNegativeButton(android.R.string.cancel, null)
    .show()
}
