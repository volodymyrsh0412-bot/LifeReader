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
import android.content.res.XmlResourceParser
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import com.google.android.accessibility.talkback.R
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

/**
 * Nika (version 144): "Search in the settings". All the screens of the settings are read from their files (starting
 * from the main screen, through every item that opens another screen); the items whose name or description has the
 * words are listed; a tap opens the screen where the item is.
 */
class NikaSettingsSearchFragment : TalkbackBaseFragment(R.xml.nika_search_preferences) {
  private class Entry(val title: String, val summary: String, val section: String, val screen: String, val opens: String?, val action: Boolean = false)

  private var query = ""
  private var index: List<Entry>? = null

  override fun getTitle(): CharSequence = getText(R.string.nika_search_title)

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    rebuild()
    if (query.isEmpty()) android.os.Handler(android.os.Looper.getMainLooper()).post { ask() }
  }

  private fun ask() {
    val act = activity ?: return
    val edit = EditText(act)
    edit.inputType = InputType.TYPE_CLASS_TEXT
    edit.setText(query)
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_search_what)
      .setView(edit)
      .setPositiveButton(R.string.nika_search_find) { _, _ ->
        query = edit.text.toString().trim()
        rebuild()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  private val androidNs = "http://schemas.android.com/apk/res/android"

  private fun attr(p: XmlResourceParser, name: String): String {
    val res = p.getAttributeResourceValue(androidNs, name, 0)
    if (res != 0) {
      return try {
        resources.getString(res)
      } catch (e: Exception) {
        ""
      }
    }
    val v = p.getAttributeValue(androidNs, name) ?: return ""
    return if (v.startsWith("@")) "" else v
  }

  private fun xmlOf(fragment: String): Int {
    return try {
      val f = Class.forName(fragment).getDeclaredConstructor().newInstance()
      if (f is TalkbackBaseFragment) f.xmlResId.coerceAtLeast(0) else 0
    } catch (e: Throwable) {
      0
    }
  }

  private fun build(): List<Entry> {
    val out = ArrayList<Entry>()
    val seen = HashSet<String>()
    val root = TalkBackPreferenceFragment::class.java.name
    val queue = ArrayDeque<Triple<String, Int, String>>()
    queue.add(Triple(root, R.xml.preferences, getString(R.string.nika_search_main)))
    seen.add(root)
    while (queue.isNotEmpty() && out.size < 3000) {
      val (screen, xml, section) = queue.removeFirst()
      if (xml == 0) continue
      val p =
        try {
          resources.getXml(xml)
        } catch (e: Exception) {
          continue
        }
      try {
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
          if (ev == XmlPullParser.START_TAG && p.name != "PreferenceScreen") {
            val title = attr(p, "title")
            var summary = attr(p, "summary")
            if (summary.contains("%s")) summary = ""
            val frag = p.getAttributeValue(androidNs, "fragment")
            if (title.isNotEmpty()) out.add(Entry(title, summary, section, screen, frag))
            if (frag != null && seen.add(frag)) queue.add(Triple(frag, xmlOf(frag), title.ifEmpty { section }))
          }
          ev = p.next()
        }
      } catch (e: Exception) {
        // a broken file: the rest is still searched
      } finally {
        p.close()
      }
    }
    addActions(out, root)
    return out
  }

  /**
   * Version 153: the actions for gestures and keys ("Links and numbers" and the others) are found too. They are not
   * settings: a found action opens the gestures, and Nika says to choose a gesture and then this action.
   */
  private fun addActions(out: ArrayList<Entry>, root: String) {
    try {
      val gestures =
        out.firstOrNull { (it.opens ?: "").contains("GestureShortcut") }?.opens
          ?: out.firstOrNull { (it.opens ?: "").contains("Gesture") }?.opens
      val fields = R.string::class.java.fields
      val names = HashSet<String>()
      for (f in fields) names.add(f.name)
      val section = getString(R.string.nika_search_action)
      val seenTitles = HashSet<String>()
      for (f in fields) {
        val n = f.name
        val isAction =
          n.startsWith("nika_act_") ||
            (n.startsWith("shortcut_") && !n.startsWith("shortcut_value_") && names.contains("shortcut_value_" + n.removePrefix("shortcut_")))
        if (!isAction) continue
        val title =
          try {
            getString(f.getInt(null))
          } catch (e: Exception) {
            continue
          }
        if (title.isBlank() || title.contains("%") || !seenTitles.add(title.lowercase(Locale.getDefault()))) continue
        out.add(Entry(title, "", section, root, gestures, true))
      }
    } catch (e: Throwable) {
      // only the settings
    }
  }

  private fun rebuild() {
    val ctx = context ?: return
    val group: PreferenceGroup = preferenceScreen ?: return
    group.removeAll()
    val what = Preference(ctx)
    what.title = getString(R.string.nika_search_what)
    what.summary = query.ifEmpty { getString(R.string.nika_search_empty) }
    what.isPersistent = false
    what.isIconSpaceReserved = false
    what.setOnPreferenceClickListener {
      ask()
      true
    }
    group.addPreference(what)
    if (query.isEmpty()) return
    val all = index ?: build().also { index = it }
    val words = query.lowercase(Locale.getDefault()).split(Regex("\\s+")).filter { it.isNotEmpty() }
    val found =
      all.filter { e ->
        val hay = (e.title + " " + e.summary + " " + e.section).lowercase(Locale.getDefault())
        words.all { hay.contains(it) }
      }.distinctBy { it.title + "|" + it.section }
    val count = Preference(ctx)
    count.title = getString(R.string.nika_search_count, found.size)
    count.isPersistent = false
    count.isIconSpaceReserved = false
    group.addPreference(count)
    for (e in found.take(80)) {
      val p = Preference(ctx)
      p.title = e.title
      p.summary = getString(R.string.nika_search_in, e.section) + (if (e.summary.isNotEmpty()) ". " + e.summary else "")
      p.isPersistent = false
      p.isIconSpaceReserved = false
      p.setOnPreferenceClickListener {
        if (e.action) {
          val hint = getString(R.string.nika_search_action_hint, e.title)
          android.widget.Toast.makeText(ctx, hint, android.widget.Toast.LENGTH_LONG).show()
          if (e.opens != null) open(e.opens)
        } else {
          open(e.opens ?: e.screen)
        }
        true
      }
      group.addPreference(p)
    }
  }

  private fun open(fragment: String) {
    val act = activity ?: return
    try {
      val f = parentFragmentManager.fragmentFactory.instantiate(act.classLoader, fragment)
      parentFragmentManager.beginTransaction().replace(id, f).addToBackStack(null).commit()
    } catch (e: Exception) {
      android.widget.Toast.makeText(act, getString(R.string.nika_search_cannot), android.widget.Toast.LENGTH_LONG).show()
    }
  }
}
