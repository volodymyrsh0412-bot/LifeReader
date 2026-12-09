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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceViewHolder
import com.google.android.accessibility.talkback.R
import java.util.Locale

/**
 * Nika (version 150): a search field at the top of every screen of the settings. While the words are typed, only the
 * items whose name or description has them stay on the screen (a heading that has them keeps all its items); the
 * closed headings are opened during the search and closed again when the field is empty. After a short pause the
 * number of the items found is spoken.
 */
object NikaLiveSearch {
  const val KEY = "nika_live_search"
  private const val MIN_ITEMS = 6

  @JvmStatic
  fun attach(fragment: PreferenceFragmentCompat) {
    try {
      if (fragment is NikaSettingsSearchFragment) return
      val ctx = fragment.context ?: return
      val screen = fragment.preferenceScreen ?: return
      if (screen.findPreference<Preference>(KEY) != null) return
      if (count(screen) < MIN_ITEMS) return
      val p = NikaLiveSearchPreference(ctx)
      p.key = KEY
      p.order = -100000
      p.isPersistent = false
      screen.addPreference(p)
    } catch (e: Throwable) {
      // a screen without the search is still a working screen
    }
  }

  private fun count(g: PreferenceGroup): Int {
    var n = 0
    for (i in 0 until g.preferenceCount) {
      val p = g.getPreference(i)
      n += if (p is PreferenceGroup) count(p) else 1
    }
    return n
  }
}

class NikaLiveSearchPreference(context: Context) : Preference(context) {
  private val handler = Handler(Looper.getMainLooper())
  private var query = ""
  private var shown: HashMap<Preference, Boolean>? = null
  private val opened = ArrayList<Preference>()
  private var edit: EditText? = null
  private var found = 0
  private val filterLater = Runnable { filter() }
  private val sayLater = Runnable { say() }

  init {
    layoutResource = R.layout.nika_live_search
    isSelectable = false
    isIconSpaceReserved = false
  }

  override fun onBindViewHolder(holder: PreferenceViewHolder) {
    super.onBindViewHolder(holder)
    val e = holder.findViewById(R.id.nika_live_search_edit) as? EditText ?: return
    edit = e
    if (e.tag === this) return
    e.tag = this
    e.setText(query)
    e.addTextChangedListener(
      object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

        override fun afterTextChanged(s: Editable?) {
          query = s?.toString().orEmpty()
          handler.removeCallbacks(filterLater)
          handler.postDelayed(filterLater, 250L)
        }
      }
    )
  }

  override fun onDetached() {
    handler.removeCallbacks(filterLater)
    handler.removeCallbacks(sayLater)
    if (shown != null) restore()
    super.onDetached()
  }

  private fun all(g: PreferenceGroup, out: ArrayList<Preference>) {
    for (i in 0 until g.preferenceCount) {
      val p = g.getPreference(i)
      if (p === this) continue
      out.add(p)
      if (p is PreferenceGroup) all(p, out)
    }
  }

  private fun callBool(p: Any, name: String): Boolean? =
    try {
      p.javaClass.getMethod(name).invoke(p) as? Boolean
    } catch (e: Throwable) {
      null
    }

  private fun setCollapsed(p: Any, value: Boolean) {
    try {
      p.javaClass.getMethod("setCollapsed", java.lang.Boolean.TYPE).invoke(p, value)
    } catch (e: Throwable) {
      // a heading that cannot be closed
    }
  }

  private fun filter() {
    val root = parent ?: return
    val words =
      query.trim().lowercase(Locale.getDefault()).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) {
      if (shown != null) {
        restore()
        handler.removeCallbacks(sayLater)
        edit?.announceForAccessibility(context.getString(R.string.nika_live_search_all))
      }
      return
    }
    if (shown == null) {
      // Open the closed headings first, so that their items can be found; they are closed again later.
      val list = ArrayList<Preference>()
      all(root, list)
      for (p in list) {
        if (p is PreferenceGroup && callBool(p, "isCollapsed") == true) {
          setCollapsed(p, false)
          opened.add(p)
        }
      }
      val map = HashMap<Preference, Boolean>()
      list.clear()
      all(root, list)
      for (p in list) map[p] = p.isVisible
      shown = map
    }
    found = 0
    walk(root, words, false)
    handler.removeCallbacks(sayLater)
    handler.postDelayed(sayLater, 900L)
  }

  private fun matches(p: Preference, words: List<String>): Boolean {
    val hay = ((p.title ?: "").toString() + " " + (p.summary ?: "").toString()).lowercase(Locale.getDefault())
    return words.all { hay.contains(it) }
  }

  /** Returns true if something in [g] stays visible. */
  private fun walk(g: PreferenceGroup, words: List<String>, parentMatch: Boolean): Boolean {
    val map = shown ?: return false
    var any = false
    for (i in 0 until g.preferenceCount) {
      val p = g.getPreference(i)
      if (p === this) continue
      if (map[p] != true) continue
      val self = matches(p, words)
      val visible =
        if (p is PreferenceGroup) {
          val inside = walk(p, words, parentMatch || self)
          inside || self || parentMatch
        } else {
          if (self || parentMatch) found++
          self || parentMatch
        }
      if (p.isVisible != visible) p.isVisible = visible
      if (visible) any = true
    }
    return any
  }

  private fun restore() {
    val map = shown ?: return
    shown = null
    for ((p, v) in map) if (p.isVisible != v) p.isVisible = v
    for (p in opened) setCollapsed(p, true)
    opened.clear()
  }

  private fun say() {
    if (shown == null) return
    val text =
      if (found == 0) context.getString(R.string.nika_live_search_none)
      else context.getString(R.string.nika_live_search_found, found)
    edit?.announceForAccessibility(text)
  }
}
