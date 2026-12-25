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
  companion object {
    /** Version 164: the title of the found item; the opened screen expands its section and scrolls to it. */
    @JvmField var jumpTitle: String? = null

    /** Version 164: words of other languages and other forms, so «обновления», «update», «оновити» find the same. */
    private val SYNONYMS: List<List<String>> =
      listOf(
        listOf("оновл", "оновит", "обновл", "обнов", "update", "upgrad", "збірк", "сборк", "версі", "верси", "version"),
        listOf("сповіщ", "уведомл", "notif", "оповіщ", "апавяшч", "powiadom"),
        listOf("заблок", "блокув", "блокир", "lock", "екран вимкн", "экран выключ", "screen off", "screenoff"),
        listOf("символ", "symbol", "знак", "пунктуац", "punctu", "розділов", "препинан"),
        listOf("гучн", "громк", "volum", "звук", "sound"),
        listOf("голос", "voice", "синтез", "tts", "мовлен", "речь", "реч", "speech"),
        listOf("швидк", "скорост", "speed", "rate", "темп"),
        listOf("жест", "gestur", "свайп", "swipe"),
        listOf("клавіат", "клавиат", "keyboard"),
        listOf("мов", "язык", "languag", "lang"),
        listOf("годин", "часы", "время", "clock", "time"),
        listOf("батаре", "акумулят", "аккумулят", "battery", "заряд"),
        listOf("вібрац", "вибрац", "vibrat", "вібро", "вибро"),
        listOf("резерв", "backup", "копі", "копи", "відновл", "восстанов", "restore"),
        listOf("переклад", "перевод", "translat"),
        listOf("розпізн", "распозн", "ocr", "recogn"),
        listOf("налашт", "настро", "setting"),
        listOf("пошук", "поиск", "search", "знайт", "найти"),
        listOf("посилан", "ссылк", "link"),
        listOf("журнал", "діагност", "диагност", "diary", "log", "щоденн"),
        listOf("дзвін", "звонк", "call", "дзвінк"),
        listOf("смайл", "емодз", "эмодз", "emoji"),
        listOf("велик", "заглавн", "capital"),
        listOf("штучн", "искусствен", "gemini", "ai ", "шi"),
        listOf("фокус", "focus", "курсор", "cursor"),
        listOf("зображ", "изображ", "image", "фото", "картин"),
      )

    private val ENDINGS =
      Regex("(ання|ення|іння|ання|ями|ами|ові|еві|ого|ому|ими|ими|ій|ий|ої|ою|ою|ів|ям|ам|ах|ях|ия|ие|ий|ой|ая|ое|ые|ую|ть|ти|ться|ся|ла|ло|ли|а|я|у|ю|і|и|е|о|ь|s|es|ing|ed)$")

    /** The word without its ending (at least 4 letters stay). */
    fun stem(w: String): String {
      if (w.length <= 4) return w
      val cut = ENDINGS.replace(w, "")
      return if (cut.length >= 4) cut else w.substring(0, 4)
    }

    /** Version 189: the number of edits (insert, delete, change) between two words. */
    fun editDistance(a: String, b: String): Int {
      if (a == b) return 0
      var prev = IntArray(b.length + 1) { it }
      for (i in 1..a.length) {
        val cur = IntArray(b.length + 1)
        cur[0] = i
        for (j in 1..b.length) {
          val c = if (a[i - 1] == b[j - 1]) 0 else 1
          cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + c)
        }
        prev = cur
      }
      return prev[b.length]
    }

    /** All the forms one query word may take in the settings. */
    fun forms(word: String): Set<String> {
      val st = stem(word.replace('ё', 'е'))
      val out = linkedSetOf(st)
      for (g in SYNONYMS) if (g.any { st.startsWith(it.trim()) || it.trim().startsWith(st) }) out.addAll(g.map { it.trim() })
      return out
    }

    /** Version 164: the opened screen expands the section of the found item and scrolls to it. */
    @JvmStatic
    fun jump(fragment: androidx.preference.PreferenceFragmentCompat) {
      val want = jumpTitle ?: return
      jumpTitle = null
      val screen = fragment.preferenceScreen ?: return
      val found = findByTitle(screen, want) ?: return
      var parent = found.parent
      while (parent != null) {
        // Version 165: by name, as the compiled category of this app may not show the method at build time.
        try {
          parent.javaClass.getMethod("setCollapsed", java.lang.Boolean.TYPE).invoke(parent, false)
        } catch (e: Exception) {
          // not a collapsible category
        }
        parent = parent.parent
      }
      fragment.view?.post {
        try {
          fragment.scrollToPreference(found)
        } catch (e: RuntimeException) {
          // the list is not ready
        }
      }
    }

    private fun findByTitle(group: PreferenceGroup, title: String): Preference? {
      for (i in 0 until group.preferenceCount) {
        val p = group.getPreference(i)
        if (p.title?.toString() == title) return p
        if (p is PreferenceGroup) findByTitle(p, title)?.let { return it }
      }
      return null
    }
  }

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
          val otherDevice =
            ev == XmlPullParser.START_TAG &&
              p.getAttributeValue(androidNs, "key") == "pref_nika_watch" &&
              !com.google.android.accessibility.talkback.watch.NikaWatch.isWatch()
          if (ev == XmlPullParser.START_TAG && p.name != "PreferenceScreen" && !otherDevice) {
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
    // Version 164: other forms and other languages of every word; the items with the words in their name come first.
    val words = query.lowercase(Locale.getDefault()).replace('ё', 'е').split(Regex("[\\s,.;]+")).filter { it.isNotEmpty() }
    val wordForms = words.map { forms(it) }
    // Version 189: a word with a typo is found too (one wrong letter in a short word, two in a long one).
    fun has(hay: String, f: Set<String>): Boolean {
      if (f.any { hay.contains(it) }) return true
      val tokens = hay.split(Regex("[^\\p{L}\\p{Nd}]+")).filter { it.length >= 3 }
      return f.any { w ->
        w.length >= 4 && tokens.any { tk ->
          val max = if (w.length >= 8) 2 else 1
          val cut = if (tk.length > w.length + max) tk.substring(0, w.length + max) else tk
          editDistance(w, tk.take(w.length)) <= max || editDistance(w, cut) <= max
        }
      }
    }
    val found =
      all.mapNotNull { e ->
        val title = e.title.lowercase(Locale.getDefault()).replace('ё', 'е')
        val hay = (title + " " + e.summary + " " + e.section).lowercase(Locale.getDefault()).replace('ё', 'е')
        if (!wordForms.all { has(hay, it) }) return@mapNotNull null
        val inTitle = wordForms.count { has(title, it) }
        val exact = if (title.contains(query.lowercase(Locale.getDefault()))) 100 else 0
        Pair(e, exact + inTitle * 10 - (if (e.action) 5 else 0))
      }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.title + "|" + it.section }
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
          // Version 164: an item that opens its own screen opens it; any other opens its screen at the item.
          if (e.opens == null) jumpTitle = e.title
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
