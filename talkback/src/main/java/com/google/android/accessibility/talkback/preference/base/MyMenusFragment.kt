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
          val all = NikaMyMenus.loadAll(ctx)
          all.add(NikaMyMenus.Menu(NikaMyMenus.newId(), name))
          NikaMyMenus.save(ctx, all)
          rebuild()
        }
      }
    )
    val menus = NikaMyMenus.loadAll(ctx).filter { it.parent == null }
    if (menus.isEmpty()) {
      val none = Preference(ctx)
      none.title = getString(R.string.nika_mm_none)
      none.isSelectable = false
      none.isPersistent = false
      group.addPreference(none)
    }
    // Version 815: only the names of the menus are here; the actions and the submenus of a menu are on its own page.
    for (m in menus) {
      group.addPreference(plain(ctx, m.name, getString(R.string.nika_mm_count, m.items.size)) { openPage(m.id) })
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

  /** The names of the menus from the first level to this one, like "Scripts / Editing". */
  private fun pathOf(all: List<NikaMyMenus.Menu>, menu: NikaMyMenus.Menu): String {
    val names = ArrayList<String>()
    var m: NikaMyMenus.Menu? = menu
    var guard = 0
    while (m != null && guard < 20) {
      names.add(0, m.name)
      val parent = m.parent
      m = if (parent == null) null else all.firstOrNull { it.id == parent }
      guard++
    }
    return names.joinToString(" / ")
  }

  /**
   * Version 815: the page of a menu: add an action, add a submenu, then its actions and submenus (touch one to open it, move
   * it or remove it), then rename and delete. A submenu has the same page, and "Back" goes to the menu it is in.
   */
  private fun openPage(id: String) {
    val act = activity ?: return
    val all = NikaMyMenus.loadAll(act)
    val menu = all.firstOrNull { it.id == id } ?: return
    val canAddSub = NikaMyMenus.depth(all, menu) < NikaMyMenus.MAX_DEPTH
    val labels = ArrayList<CharSequence>()
    val kinds = ArrayList<Int>() // 0 add action, 1 add submenu, 2 an item, 3 rename, 4 delete
    val indexes = ArrayList<Int>()
    labels.add(getString(R.string.nika_mm_add_action)); kinds.add(0); indexes.add(-1)
    if (canAddSub) {
      labels.add(getString(R.string.nika_mm_add_sub)); kinds.add(1); indexes.add(-1)
    }
    for ((n, v) in menu.items.withIndex()) {
      val sub = if (NikaMyMenus.isAction(v)) all.firstOrNull { it.id == v.removePrefix(NikaMyMenus.PREFIX) } else null
      labels.add(
        if (sub != null) getString(R.string.nika_mm_sub_label, sub.name, sub.items.size)
        else NikaMyMenus.itemLabel(act, v)
      )
      kinds.add(2)
      indexes.add(n)
    }
    labels.add(getString(R.string.nika_mm_rename)); kinds.add(3); indexes.add(-1)
    labels.add(getString(R.string.nika_mm_delete)); kinds.add(4); indexes.add(-1)
    val parent = menu.parent
    AlertDialog.Builder(act)
      .setTitle(pathOf(all, menu))
      .setItems(labels.toTypedArray()) { _, which ->
        when (kinds[which]) {
          0 -> pickAction(id)
          1 ->
            askName(getString(R.string.nika_mm_add_sub), "") { name ->
              val list = NikaMyMenus.loadAll(act)
              val owner = list.firstOrNull { it.id == id }
              if (owner != null) {
                val sub = NikaMyMenus.Menu(NikaMyMenus.newId(), name)
                sub.parent = id
                list.add(sub)
                owner.items.add(NikaMyMenus.actionOf(sub.id))
                NikaMyMenus.save(act, list)
              }
              rebuild()
              openPage(id)
            }
          2 -> changeAction(id, indexes[which])
          3 -> rename(id)
          else -> confirmDelete(id)
        }
      }
      .setNegativeButton(if (parent != null) R.string.nika_mm_back else R.string.nika_mm_done) { _, _ ->
        if (parent != null) openPage(parent)
      }
      .show()
  }

  private fun rename(id: String) {
    val ctx = context ?: return
    val all = NikaMyMenus.loadAll(ctx)
    val menu = all.firstOrNull { it.id == id } ?: return
    askName(getString(R.string.nika_mm_rename), menu.name) { name ->
      menu.name = name
      NikaMyMenus.save(ctx, all)
      rebuild()
      openPage(id)
    }
  }

  private fun confirmDelete(id: String) {
    val act = activity ?: return
    val all = NikaMyMenus.loadAll(act)
    val menu = all.firstOrNull { it.id == id } ?: return
    AlertDialog.Builder(act)
      .setTitle(getString(R.string.nika_mm_delete) + ": " + menu.name)
      .setPositiveButton(android.R.string.ok) { _, _ ->
        val parent = menu.parent
        NikaMyMenus.deleteTree(all, id)
        NikaMyMenus.save(act, all)
        rebuild()
        if (parent != null) openPage(parent)
      }
      .setNegativeButton(android.R.string.cancel) { _, _ -> openPage(id) }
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
        .setNegativeButton(R.string.nika_mm_done) { _, _ -> openPage(id) }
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
          val menus = NikaMyMenus.loadAll(act)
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

  private fun changeAction(id: String, index: Int) {
    val act = activity ?: return
    val before = NikaMyMenus.loadAll(act).firstOrNull { it.id == id } ?: return
    val value = before.items.getOrNull(index) ?: return
    val isSub = NikaMyMenus.isAction(value)
    val labels = ArrayList<CharSequence>()
    if (isSub) labels.add(getString(R.string.nika_mm_open))
    labels.add(getString(R.string.nika_mm_up))
    labels.add(getString(R.string.nika_mm_down))
    labels.add(getString(R.string.nika_mm_remove))
    val shift = if (isSub) 1 else 0
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_mm_list_actions)
      .setItems(labels.toTypedArray()) { _, which ->
        if (isSub && which == 0) {
          openPage(value.removePrefix(NikaMyMenus.PREFIX))
          return@setItems
        }
        val all = NikaMyMenus.loadAll(act)
        val menu = all.firstOrNull { it.id == id }
        if (menu != null && index in menu.items.indices) {
          when (which - shift) {
            0 -> if (index > 0) java.util.Collections.swap(menu.items, index, index - 1)
            1 -> if (index < menu.items.size - 1) java.util.Collections.swap(menu.items, index, index + 1)
            else -> {
              val removed = menu.items.removeAt(index)
              // a submenu belongs to its menu: it goes away with the item
              if (NikaMyMenus.isAction(removed)) {
                val subId = removed.removePrefix(NikaMyMenus.PREFIX)
                if (all.firstOrNull { it.id == subId }?.parent == id) NikaMyMenus.deleteTree(all, subId)
              }
            }
          }
          NikaMyMenus.save(act, all)
          rebuild()
        }
        openPage(id)
      }
      .setNegativeButton(android.R.string.cancel) { _, _ -> openPage(id) }
      .show()
  }
}
