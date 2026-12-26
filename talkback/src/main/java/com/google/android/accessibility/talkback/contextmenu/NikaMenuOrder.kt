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

package com.google.android.accessibility.talkback.contextmenu

import android.content.Context
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika: the order of the items of the Nika menu, and which items are hidden, chosen by the person.
 * An item is known by the name of its id (for example "i:read_from_top") or, when it has none, by
 * its title ("t:..."). The list also holds the items that are switched on in the menu settings but
 * were not shown yet, so the screen is never empty.
 */
object NikaMenuOrder {
  const val ORDER_KEY = "nika_menu_order"
  const val HIDDEN_KEY = "nika_menu_hidden"
  const val DELETED_KEY = "nika_menu_deleted"
  const val TITLES_KEY = "nika_menu_titles"
  const val CUSTOM_KEY = "nika_menu_custom"
  private const val SEP = "\n"

  /** Menu settings check box key, its default, the title and the id name of the menu item. */
  private val SEEDS: List<Array<String>> =
    listOf(
      arrayOf("pref_show_context_menu_typo_suggestions_setting_key", "pref_show_context_menu_typo_suggestions_default", "title_edittext_typo_suggestions", "typo_suggestions_menu"),
      arrayOf("pref_show_context_menu_custom_action_setting_key", "pref_show_context_menu_custom_action_default", "title_custom_action", "custom_action_menu"),
      arrayOf("pref_show_context_menu_text_formatting_setting_key", "pref_show_context_menu_text_formatting_default", "title_text_formatting_menu", "text_formatting"),
      arrayOf("pref_show_context_menu_page_navigation_setting_key", "pref_show_context_menu_page_navigation_default", "title_viewpager_controls", "viewpager_menu"),
      arrayOf("pref_show_context_menu_labeling_setting_key", "pref_show_context_menu_labeling_default", "title_labeling_controls", "labeling_breakout_add_label"),
      arrayOf("pref_show_context_menu_image_caption_setting_key", "pref_show_context_menu_image_caption_default", "title_image_caption", "image_caption_menu"),
      arrayOf("pref_show_context_menu_summarize_view_setting_key", "pref_show_context_menu_summarize_view_default", "title_summarize_view", "summarize_view_menu"),
      arrayOf("pref_show_context_menu_granularity_setting_key", "pref_show_context_menu_granularity_default", "title_granularity", "granularity_menu"),
      arrayOf("pref_show_context_menu_read_from_top_setting_key", "pref_show_context_menu_read_from_top_default", "title_read_from_top", "read_from_top"),
      arrayOf("pref_show_context_menu_read_from_current_setting_key", "pref_show_context_menu_read_from_current_default", "shortcut_read_from_current", "read_from_current"),
      arrayOf("pref_show_context_menu_copy_last_spoken_phrase_setting_key", "pref_show_context_menu_copy_last_spoken_phrase_default", "title_copy_last_spoken_phrase", "copy_last_utterance_to_clipboard"),
      arrayOf("pref_show_context_menu_append_last_spoken_phrase_setting_key", "pref_show_context_menu_append_last_spoken_phrase_default", "title_append_last_spoken_phrase", "append_last_utterance_to_clipboard"),
      arrayOf("pref_show_context_menu_spell_last_spoken_phrase_setting_key", "pref_show_context_menu_spell_last_spoken_phrase_default", "title_spell_last_spoken_phrase", "spell_last_utterance"),
      arrayOf("pref_show_context_menu_repeat_last_spoken_phrase_setting_key", "pref_show_context_menu_repeat_last_spoken_phrase_default", "title_repeat_last_spoken_phrase", "repeat_last_utterance"),
      arrayOf("pref_show_context_menu_find_on_screen_setting_key", "pref_show_context_menu_find_on_screen_default", "title_show_screen_search", "screen_search"),
      arrayOf("pref_show_context_menu_voice_commands_setting_key", "pref_show_context_menu_voice_commands_default", "title_show_voice_commands", "voice_commands"),
      arrayOf("pref_show_context_menu_show_keyboard_shortcuts_setting_key", "pref_show_context_menu_show_keyboard_shortcuts_default", "title_show_keyboard_shortcuts", "show_keyboard_shortcuts"),
      arrayOf("pref_show_context_menu_talkback_settings_setting_key", "pref_show_context_menu_talkback_settings_default", "talkback_show_talkback_settings", "talkback_settings"),
      arrayOf("pref_show_context_menu_tts_settings_setting_key", "pref_show_context_menu_tts_settings_default", "tts_preferences_title", "tts_settings"),
      arrayOf("pref_show_context_menu_braille_display_settings_setting_key", "pref_show_context_menu_braille_display_settings_default", "title_show_braille_display_settings", "braille_display_settings"),
      arrayOf("pref_show_context_menu_pause_backtalk_setting_key", "pref_show_context_menu_pause_backtalk_default", "title_pause_backtalk", "pause_backtalk"),
      arrayOf("pref_show_context_menu_verbosity_setting_key", "pref_show_context_menu_verbosity_default", "title_pref_selector_verbosity", "verbosity"),
      arrayOf("pref_show_context_menu_inspect_item_setting_key", "pref_show_context_menu_inspect_item_default", "shortcut_inspect_item", "inspect_item"),
      arrayOf("pref_show_context_menu_copy_screen_tree_setting_key", "pref_show_context_menu_copy_screen_tree_default", "shortcut_copy_screen_tree", "copy_screen_tree"),
    )

  /** Nika 843: the item for links, numbers and cards. Its title in the menu changes, in the settings it is always the same. */
  private const val LINKS = "i:nika_links_item"
  private const val OLD_LINKS = "i:nika_link_item"

  /** Nika 843: the functions that wait in "Can be added" until the person puts them into the menu. */
  private val OPTIONAL =
    linkedMapOf(
      "i:nika_describe_screen" to R.string.nika_act_describe_screen,
      "i:nika_bme_call" to R.string.nika_act_bme_call,
      "i:nika_share_screen" to R.string.nika_act_share_screen,
    )

  /** Nika 844: Be My Eyes is one of the ways of "Describe": its two items stay only where the person has put them. */
  private val OLD = listOf("i:nika_bme_item", "i:nika_bme_screen")

  /** Nika 844: these titles have changed; an old title could be taken for the title of another item. */
  private val RENAMED =
    mapOf(
      "i:image_caption_menu" to R.string.title_image_caption,
      "i:summarize_view_menu" to R.string.title_summarize_view,
      "i:nika_link_item" to R.string.nika_act_describe_item,
    )

  /** True when the person has put this item into the menu. */
  @JvmStatic fun isChosen(context: Context, key: String): Boolean = key in load(context, ORDER_KEY) && key !in load(context, DELETED_KEY)

  /** True for the functions of Nika and for the commands of scripts; the usual items of the menu come and go by themselves. */
  private fun isNew(key: String): Boolean = key != LINKS && (key.startsWith("t:") || key.startsWith("i:nika_"))

  /** Puts the items of version 843 into the lists, once. */
  private fun prepare(context: Context) {
    val order = load(context, ORDER_KEY)
    val gone = load(context, DELETED_KEY)
    val hidden = load(context, HIDDEN_KEY)
    val titles = loadTitles(context)
    var changed = false
    // Nika 846: the command of the script Nika AI has become an action of Nika: it stays in its place, or waits as before.
    val oldShare = "t:Поділитися знімком екрана"
    val newShare = "i:nika_share_screen"
    val shareAt = order.indexOf(oldShare)
    if (shareAt >= 0) {
      if (newShare in order || oldShare in gone) order.removeAt(shareAt) else order[shareAt] = newShare
      changed = true
    }
    if (gone.remove(oldShare)) changed = true
    if (hidden.remove(oldShare)) save(context, HIDDEN_KEY, hidden)
    if (titles.remove(oldShare) != null) changed = true
    for ((key, title) in OPTIONAL) {
      if (key !in order && key !in gone) {
        gone.add(key)
        changed = true
      }
      val text = context.getString(title)
      if (titles[key] != text) {
        titles[key] = text
        changed = true
      }
    }
    for (key in OLD) if (key !in order && gone.remove(key)) changed = true
    for ((key, title) in RENAMED) {
      val text = context.getString(title)
      if (key in titles && titles[key] != text) {
        titles[key] = text
        changed = true
      }
    }
    if (LINKS !in order && LINKS !in gone) {
      // Links were one item with the pictures: they stay where it was; if it was taken away, the links wait too.
      val at = order.indexOf(OLD_LINKS)
      if (OLD_LINKS in gone || OLD_LINKS in hidden) gone.add(LINKS) else if (at >= 0) order.add(at + 1, LINKS) else order.add(LINKS)
      changed = true
    }
    val links = context.getString(R.string.nika_links_title)
    if (titles[LINKS] != links) {
      titles[LINKS] = links
      changed = true
    }
    if (!changed) return
    save(context, ORDER_KEY, order)
    save(context, DELETED_KEY, gone)
    saveTitles(context, titles)
  }

  private fun prefs(context: Context) = SharedPreferencesUtils.getSharedPreferences(context)

  @JvmStatic
  fun load(context: Context, key: String): MutableList<String> {
    val raw =
      try {
        prefs(context).getString(key, "") ?: ""
      } catch (e: RuntimeException) {
        ""
      }
    // Only real keys ("i:..." or "t:...") are kept: a piece of a title that has several lines is not a key.
    return if (raw.isEmpty()) mutableListOf() else raw.split(SEP).filter { it.startsWith("i:") || it.startsWith("t:") }.toMutableList()
  }

  @JvmStatic
  fun save(context: Context, key: String, list: List<String>) {
    try {
      prefs(context).edit().putString(key, list.joinToString(SEP)).apply()
    } catch (e: RuntimeException) {
      // skip
    }
  }

  @JvmStatic
  fun isCustom(context: Context): Boolean =
    try {
      prefs(context).getBoolean(CUSTOM_KEY, false)
    } catch (e: RuntimeException) {
      false
    }

  @JvmStatic
  fun setCustom(context: Context) {
    try {
      prefs(context).edit().putBoolean(CUSTOM_KEY, true).apply()
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun loadTitles(context: Context): MutableMap<String, String> {
    val map = LinkedHashMap<String, String>()
    for (line in load(context, TITLES_KEY)) {
      val i = line.indexOf('\t')
      if (i > 0) map[line.substring(0, i)] = line.substring(i + 1)
    }
    return map
  }

  private fun saveTitles(context: Context, map: Map<String, String>) =
    save(context, TITLES_KEY, map.map { it.key + "\t" + it.value.replace('\n', ' ') })

  /** The title to show for a key in the settings. */
  @JvmStatic
  fun titleOf(context: Context, key: String): String =
    loadTitles(context)[key] ?: key.substringAfter(":")

  private fun titleOfItem(item: ContextMenuItem): String = (item.title?.toString() ?: "").replace('\n', ' ').trim()

  private fun keyOf(context: Context, item: ContextMenuItem): String {
    val title = titleOfItem(item)
    return try {
      val id = item.itemId
      val name = if (id > 0) context.resources.getResourceEntryName(id) else ""
      // Commands of scripts share one id, so each of them is known by its title.
      if (id > 0 && name != "script_command") "i:$name" else "t:$title"
    } catch (e: Exception) {
      "t:$title"
    }
  }

  private fun res(context: Context, name: String, type: String): Int =
    context.resources.getIdentifier(name, type, context.packageName)

  /** Items that are switched on in the menu settings, as (key, title) in the settings order. */
  private fun switchedOn(context: Context): List<Pair<String, String>> {
    val result = ArrayList<Pair<String, String>>()
    val p = prefs(context)
    for (row in SEEDS) {
      try {
        val keyRes = res(context, row[0], "string")
        val defRes = res(context, row[1], "bool")
        val titleRes = res(context, row[2], "string")
        if (keyRes == 0 || titleRes == 0) continue
        val default = if (defRes != 0) context.resources.getBoolean(defRes) else true
        if (!p.getBoolean(context.getString(keyRes), default)) continue
        result.add(Pair("i:" + row[3], context.getString(titleRes)))
      } catch (e: Exception) {
        // skip this row
      }
    }
    return result
  }

  /** The list for the settings screen: the saved order plus the items that are switched on. One row for one title. */
  @JvmStatic
  fun listForScreen(context: Context): List<Pair<String, String>> {
    prepare(context)
    val order = load(context, ORDER_KEY)
    val titles = loadTitles(context)
    val old = "i:script_command"
    var changed = false
    if (order.remove(old)) changed = true
    val gone = load(context, DELETED_KEY)
    if (gone.remove(old)) save(context, DELETED_KEY, gone)
    val deletedTitles = HashSet<String>()
    for (k in gone) deletedTitles.add(titles[k] ?: k.substringAfter(":"))
    if (order.removeAll { gone.contains(it) || deletedTitles.contains(titles[it] ?: it.substringAfter(":")) }) changed = true
    for ((key, title) in switchedOn(context)) {
      if (gone.contains(key) || deletedTitles.contains(title)) continue
      if (!order.contains(key)) {
        order.add(key)
        changed = true
      }
      if (!titles.containsKey(key)) {
        titles[key] = title
        saveTitles(context, titles)
      }
    }
    val seen = HashSet<String>()
    if (order.removeAll { !seen.add(titles[it] ?: it.substringAfter(":")) }) changed = true
    if (changed) save(context, ORDER_KEY, order)
    return order.map { Pair(it, titles[it] ?: it.substringAfter(":")) }
  }

  /** The items that the person deleted from the list, as (key, title), one for one title. */
  @JvmStatic
  fun deletedList(context: Context): List<Pair<String, String>> {
    val titles = loadTitles(context)
    val seen = HashSet<String>()
    return load(context, DELETED_KEY).map { Pair(it, titles[it] ?: it.substringAfter(":")) }.filter { seen.add(it.second) }
  }

  /**
   * Remembers the items of the menu and, once the person has changed the order, puts the items in
   * that order. Hidden items are removed. Never throws.
   */
  @JvmStatic
  fun apply(context: Context, items: MutableList<ContextMenuItem>) {
    try {
      // A new phone: what comes with Nika stays in the menu as before.
      val fresh = load(context, ORDER_KEY).isEmpty()
      prepare(context)
      val stored = load(context, ORDER_KEY)
      val gone = load(context, DELETED_KEY)
      var goneChanged = false
      val hidden = load(context, HIDDEN_KEY).toHashSet()
      hidden.addAll(load(context, DELETED_KEY))
      val titles = loadTitles(context)
      val known = LinkedHashSet<String>()
      known.addAll(stored)
      known.addAll(hidden)
      // An item that is known under another key but has the same title is the same item.
      val keys =
        items.map { item ->
          val k = keyOf(context, item)
          val title = titleOfItem(item)
          if (known.contains(k) || title.isEmpty() || k == LINKS) k else (known.firstOrNull { it != k && titles[it] == title } ?: k)
        }
      var titlesChanged = false
      var changed = false
      for ((i, k) in keys.withIndex()) {
        val t = titleOfItem(items[i])
        if (t.isNotEmpty() && titles[k] != t && k != LINKS) {
          titles[k] = t
          titlesChanged = true
        }
        if (stored.contains(k) || hidden.contains(k)) continue
        if (!fresh && isNew(k)) {
          // Nika 843: a new function or a new script does not go into the menu by itself: it waits in "Can be added".
          gone.add(k)
          hidden.add(k)
          goneChanged = true
          continue
        }
        var at = -1
        for (j in i + 1 until keys.size) {
          val idx = stored.indexOf(keys[j])
          if (idx >= 0) {
            at = idx
            break
          }
        }
        if (at >= 0) stored.add(at, k) else stored.add(k)
        changed = true
      }
      if (titlesChanged) saveTitles(context, titles)
      if (changed) save(context, ORDER_KEY, stored)
      if (goneChanged) save(context, DELETED_KEY, gone)
      val custom = isCustom(context)
      val pairs = items.indices.map { Pair(items[it], keys[it]) }
      val sorted = if (custom) pairs.sortedBy { val p = stored.indexOf(it.second); if (p < 0) Int.MAX_VALUE else p } else pairs
      val result = sorted.filter { !hidden.contains(it.second) }.map { it.first }
      if (result.isEmpty()) return
      items.clear()
      items.addAll(result)
    } catch (e: RuntimeException) {
      // the menu keeps its normal order
    }
  }
}
