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
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.TextView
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
      // Version 177: the actions of the menu are visible right here; touch one to move it up, down or remove it.
      for ((n, v) in m.items.withIndex()) {
        group.addPreference(
          plain(ctx, "    " + (n + 1) + ". " + NikaMyMenus.itemLabel(ctx, v), getString(R.string.nika_mm_up) + " / " + getString(R.string.nika_mm_down) + " / " + getString(R.string.nika_mm_remove)) {
            changeAction(m.id, n)
          }
        )
      }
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

  private class Row(val group: String, val value: String?, val text: String)

  /**
   * Version 176: the actions of the list of gestures under the headings of their groups. A group opens and closes;
   * the window stays open after an action is added, and the list stays where it was.
   */
  private fun pickAction(id: String) {
    val act = activity ?: return
    val all = GestureListPreference.nikaActionGroups(act)
    if (all.isEmpty()) return
    val other = getString(R.string.nika_mm_other)
    val order = LinkedHashMap<String, MutableList<Array<String>>>()
    for (g in all) {
      order.getOrPut(if (g[0].isEmpty()) other else g[0]) { mutableListOf() }.add(g)
    }
    val open = HashSet<String>()
    val rows = java.util.ArrayList<Row>()
    fun refill() {
      rows.clear()
      for ((name, items) in order) {
        rows.add(Row(name, null, name))
        if (open.contains(name)) {
          for (it in items) rows.add(Row(name, it[1], it[2]))
        }
      }
    }
    refill()
    fun headerText(name: String): String {
      val state = getString(if (open.contains(name)) R.string.nika_mm_expanded else R.string.nika_mm_collapsed)
      return name + ", " + state
    }
    val pad = (16 * act.resources.displayMetrics.density).toInt()
    val tv = android.util.TypedValue()
    val accent =
      if (act.theme.resolveAttribute(android.R.attr.colorAccent, tv, true)) tv.data else 0xFF1A73E8.toInt()
    val adapter =
      object : ArrayAdapter<Row>(act, android.R.layout.simple_list_item_2, android.R.id.text1, rows) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
          // Version 177: like the settings of Nika: the name of the group in blue, the second line "Collapsed/Expanded"
          val v = super.getView(position, null, parent)
          val t1 = v.findViewById<TextView>(android.R.id.text1)
          val t2 = v.findViewById<TextView>(android.R.id.text2)
          val r = rows[position]
          if (r.value == null) {
            t1.text = r.group
            t1.setTextColor(accent)
            t1.setTypeface(null, Typeface.NORMAL)
            t2.visibility = View.VISIBLE
            t2.text = getString(if (open.contains(r.group)) R.string.nika_mm_expanded else R.string.nika_mm_collapsed)
            v.setPadding(pad, pad / 2, pad, pad / 2)
          } else {
            t1.text = r.text
            t1.setTypeface(null, Typeface.NORMAL)
            t2.visibility = View.GONE
            v.setPadding(pad * 2, pad / 2, pad, pad / 2)
          }
          return v
        }
      }
    val dialog =
      AlertDialog.Builder(act)
        .setTitle(R.string.nika_mm_add_action)
        .setAdapter(adapter, null)
        .setNegativeButton(R.string.nika_mm_done, null)
        .create()
    dialog.show()
    // set after show(): so the window does not close after the touch and the list does not jump to the top
    dialog.listView.setOnItemClickListener { _, _, position, _ ->
      val r = rows.getOrNull(position)
      if (r != null) {
        if (r.value == null) {
          if (!open.add(r.group)) open.remove(r.group)
          refill()
          adapter.notifyDataSetChanged()
          dialog.listView.announceForAccessibility(headerText(r.group))
        } else {
          val menus = NikaMyMenus.load(act)
          val menu = menus.firstOrNull { it.id == id }
          if (menu != null) {
            if (menu.items.contains(r.value)) {
              // Version 177: one action only once in a menu
              Toast.makeText(act, getString(R.string.nika_mm_exists, r.text), Toast.LENGTH_SHORT).show()
            } else {
              menu.items.add(r.value)
              NikaMyMenus.save(act, menus)
              Toast.makeText(act, getString(R.string.nika_mm_added, r.text), Toast.LENGTH_SHORT).show()
              rebuild()
            }
          }
        }
      }
    }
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
        }
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }
}
