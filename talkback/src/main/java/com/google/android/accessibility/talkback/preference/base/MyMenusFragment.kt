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
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.macros.NikaMyMenus

/** Version 174: "My menus": menus with a name of their own and the actions of the list of gestures in them. */
class MyMenusFragment : NikaKeysBaseFragment(R.xml.nika_list_preferences) {
  override val collapseSections: Boolean = false

  override fun getTitle(): CharSequence = getText(R.string.nika_mm_title)

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    rebuild()
  }

  override fun onResume() {
    super.onResume()
    rebuild()
  }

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
    val group: PreferenceGroup = preferenceScreen ?: return
    group.removeAll()
    group.addPreference(
      plain(ctx, getString(R.string.nika_mm_add), getString(R.string.nika_mm_summary)) {
        askName(getString(R.string.nika_mm_add), "") { name ->
          val all = NikaMyMenus.load(ctx)
          all.add(NikaMyMenus.Menu(NikaMyMenus.newId(), name))
          NikaMyMenus.save(ctx, all)
          rebuild()
        }
      }
    )
    val menus = NikaMyMenus.load(ctx)
    if (menus.isEmpty()) {
      val none = Preference(ctx)
      none.title = getString(R.string.nika_mm_none)
      none.isSelectable = false
      none.isPersistent = false
      group.addPreference(none)
    }
    for (m in menus) {
      group.addPreference(plain(ctx, m.name, getString(R.string.nika_mm_count, m.items.size)) { chooseWhat(m.id) })
    }
  }

  private fun askName(title: String, initial: String, done: (String) -> Unit) {
    val act = activity ?: return
    val edit = EditText(act)
    edit.setText(initial)
    edit.hint = getString(R.string.nika_mm_name_hint)
    AlertDialog.Builder(act)
      .setTitle(title)
      .setView(edit)
      .setPositiveButton(android.R.string.ok) { _, _ ->
        val name = edit.text.toString().trim()
        if (name.isNotEmpty()) done(name)
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  /** What to do with a menu. */
  private fun chooseWhat(id: String) {
    val act = activity ?: return
    val labels =
      arrayOf<CharSequence>(
        getString(R.string.nika_mm_add_action),
        getString(R.string.nika_mm_list_actions),
        getString(R.string.nika_mm_rename),
        getString(R.string.nika_mm_delete),
      )
    AlertDialog.Builder(act)
      .setTitle(NikaMyMenus.find(act, id)?.name ?: "")
      .setItems(labels) { _, which ->
        when (which) {
          0 -> pickAction(id)
          1 -> listActions(id)
          2 -> rename(id)
          else -> confirmDelete(id)
        }
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  private fun rename(id: String) {
    val ctx = context ?: return
    val all = NikaMyMenus.load(ctx)
    val menu = all.firstOrNull { it.id == id } ?: return
    askName(getString(R.string.nika_mm_rename), menu.name) { name ->
      menu.name = name
      NikaMyMenus.save(ctx, all)
      rebuild()
    }
  }

  private fun confirmDelete(id: String) {
    val act = activity ?: return
    val all = NikaMyMenus.load(act)
    val menu = all.firstOrNull { it.id == id } ?: return
    AlertDialog.Builder(act)
      .setTitle(getString(R.string.nika_mm_delete) + ": " + menu.name)
      .setPositiveButton(android.R.string.ok) { _, _ ->
        all.removeAll { it.id == id }
        NikaMyMenus.save(act, all)
        rebuild()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  /** Every action of the list of gestures, as a list; the chosen one goes to the end of the menu. */
  private fun pickAction(id: String) {
    val act = activity ?: return
    val list = GestureListPreference.nikaActionList(act)
    if (list.isEmpty()) return
    val labels = list.map { it[1] as CharSequence }.toTypedArray()
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_mm_add_action)
      .setItems(labels) { _, which ->
        val all = NikaMyMenus.load(act)
        val menu = all.firstOrNull { it.id == id }
        if (menu != null) {
          menu.items.add(list[which][0])
          NikaMyMenus.save(act, all)
          Toast.makeText(act, getString(R.string.nika_mm_added, list[which][1]), Toast.LENGTH_SHORT).show()
          rebuild()
          pickAction(id)
        }
      }
      .setNegativeButton(R.string.nika_mm_done, null)
      .show()
  }

  /** The actions of a menu: the one chosen can go up, down or be removed. */
  private fun listActions(id: String) {
    val act = activity ?: return
    val menu = NikaMyMenus.find(act, id) ?: return
    if (menu.items.isEmpty()) {
      Toast.makeText(act, R.string.nika_mm_empty, Toast.LENGTH_SHORT).show()
      return
    }
    val labels = menu.items.map { NikaMyMenus.itemLabel(act, it) as CharSequence }.toTypedArray()
    AlertDialog.Builder(act)
      .setTitle(menu.name)
      .setItems(labels) { _, which -> changeAction(id, which) }
      .setNegativeButton(R.string.nika_mm_done, null)
      .show()
  }

  private fun changeAction(id: String, index: Int) {
    val act = activity ?: return
    val labels =
      arrayOf<CharSequence>(
        getString(R.string.nika_mm_up),
        getString(R.string.nika_mm_down),
        getString(R.string.nika_mm_remove),
      )
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_mm_list_actions)
      .setItems(labels) { _, which ->
        val all = NikaMyMenus.load(act)
        val menu = all.firstOrNull { it.id == id }
        if (menu != null && index in menu.items.indices) {
          when (which) {
            0 -> if (index > 0) java.util.Collections.swap(menu.items, index, index - 1)
            1 -> if (index < menu.items.size - 1) java.util.Collections.swap(menu.items, index, index + 1)
            else -> menu.items.removeAt(index)
          }
          NikaMyMenus.save(act, all)
          rebuild()
          listActions(id)
        }
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }
}
