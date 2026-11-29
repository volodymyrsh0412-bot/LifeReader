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
package com.google.android.accessibility.talkback.notifications

import android.content.Context
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika: extra filters of the spoken notifications: a dictionary of replacements, words that stop a
 * notification or that it must have, skipping of links and of repeated parts.
 */
object NikaNotifFilters {
  const val PREF_DICT = "nika_notif_dict"
  const val PREF_BLOCK = "nika_notif_block"
  const val PREF_ALLOW = "nika_notif_allow"
  const val PREF_NO_LINKS = "nika_notif_nolinks"
  const val PREF_NO_REPEAT = "nika_notif_norepeat"
  private val URL = Regex("(https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
  private val last = HashMap<String, Pair<String, Long>>()

  private fun str(context: Context, key: String): String =
    try {
      SharedPreferencesUtils.getSharedPreferences(context).getString(key, "") ?: ""
    } catch (e: RuntimeException) {
      ""
    }

  private fun flag(context: Context, key: String): Boolean =
    try {
      SharedPreferencesUtils.getSharedPreferences(context).getBoolean(key, false)
    } catch (e: RuntimeException) {
      false
    }

  private fun words(raw: String): List<String> =
    raw.split("\n", ",", ";").map { it.trim() }.filter { it.isNotEmpty() }

  /** Whether any filter is on, so the default text of the notification cannot be used as it is. */
  @JvmStatic
  fun isOn(context: Context): Boolean =
    str(context, PREF_DICT).isNotBlank() ||
      str(context, PREF_BLOCK).isNotBlank() ||
      str(context, PREF_ALLOW).isNotBlank() ||
      flag(context, PREF_NO_LINKS) ||
      flag(context, PREF_NO_REPEAT)

  /** Only the dictionary and the links: for the text of a list of notifications. */
  @JvmStatic
  fun clean(context: Context, text: String, wordForLink: String?): String {
    var out = text
    for (line in str(context, PREF_DICT).split("\n")) {
      val i = line.indexOf('=')
      if (i <= 0) continue
      val from = line.substring(0, i).trim()
      if (from.isEmpty()) continue
      out = out.replace(from, line.substring(i + 1).trim(), ignoreCase = true)
    }
    if (wordForLink != null && flag(context, PREF_NO_LINKS)) out = URL.replace(out, wordForLink)
    return out
  }

  /** The text to speak, or null when the notification must not be spoken. */
  @JvmStatic
  fun process(context: Context, pkg: String?, text: String): String? {
    val low = text.lowercase()
    val block = words(str(context, PREF_BLOCK))
    if (block.any { low.contains(it.lowercase()) }) return null
    val allow = words(str(context, PREF_ALLOW))
    if (allow.isNotEmpty() && allow.none { low.contains(it.lowercase()) }) return null
    var out = clean(context, text, "\u0000")
    out = out.replace("\u0000", "").replace(Regex("\\s+"), " ").trim()
    if (flag(context, PREF_NO_REPEAT)) {
      // The same sentence twice in one notification is spoken once.
      val seen = HashSet<String>()
      out = out.split(". ").filter { seen.add(it.trim().lowercase()) }.joinToString(". ")
      // The same notification of the same app a moment later is skipped.
      val key = pkg ?: ""
      val now = System.currentTimeMillis()
      val prev = last[key]
      last[key] = Pair(out, now)
      if (prev != null && prev.first == out && now - prev.second < 60_000L) return null
    }
    return out
  }
}
