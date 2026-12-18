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
package com.google.android.accessibility.talkback.ask

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Nika: how to address the person (by the name) and the own list of subscribers ("Мої абоненти"). */
object NikaAskPeople {
  const val P_SUBS = "nika_ask_subs"

  /** A subscriber: names the person may say, how to reach (phone, telegram, viber, whatsapp) and the number or link. */
  class Sub(val names: List<String>, val kind: String, val value: String)

  private val FEMALE_WITHOUT_A = setOf("любов", "юдіф", "рахіль", "есфір", "нінель", "ірен", "любовь", "ингрид", "інгрід", "керолайн")
  private val MALE_WITH_A = setOf("микола", "лука", "сава", "хома", "кузьма", "ілля", "фома", "данила", "никита", "микита", "мина", "гаврило", "єгор")
  private val EITHER = setOf("саша", "женя", "валя", "слава", "шура", "жека", "тоня")

  /** male, female or unknown, by the first name. */
  @JvmStatic
  fun guessGender(name: String): String {
    val first = name.trim().split(Regex("\\s+")).firstOrNull().orEmpty().lowercase().replace("'", "").replace("’", "")
    if (first.length < 2) return "unknown"
    if (EITHER.contains(first)) return "unknown"
    if (FEMALE_WITHOUT_A.contains(first)) return "female"
    if (MALE_WITH_A.contains(first)) return "male"
    val last = first.last()
    if (last == 'а' || last == 'я') return "female"
    // Names ending in a consonant, "й" or a soft sign are mostly male: Іван, Сергій, Олександр, Ігор. A few ending in "ь" are female.
    if (last == 'ь') return if (first.endsWith("ль") || first.endsWith("нь")) "unknown" else "male"
    if (last in "бвгґджзклмнпрстфхцчшщйbcdfghjklmnpqrstvwxz") return "male"
    return "unknown"
  }

  /** male, female or neutral: the form the helper uses to address the person. */
  @JvmStatic
  fun addressForm(context: Context): String {
    return when (val s = NikaAskSettings.addressSetting(context)) {
      "male", "female", "neutral" -> s
      else -> {
        val name = NikaAskSettings.personName(context)
        if (name.isEmpty()) {
          "neutral"
        } else {
          when (guessGender(name)) {
            "male" -> "male"
            "female" -> "female"
            else -> "neutral"
          }
        }
      }
    }
  }

  @JvmStatic
  fun normalize(s: String): String =
    s.lowercase().replace("'", "").replace("’", "").replace("ʼ", "").trim()

  /** Close enough for a spoken name in another case: "мамі" and "мама", "Івану" and "Іван". */
  @JvmStatic
  fun similar(a0: String, b0: String): Boolean {
    val a = normalize(a0)
    val b = normalize(b0)
    if (a.isEmpty() || b.isEmpty()) return false
    if (a == b) return true
    val min = Math.min(a.length, b.length)
    var common = 0
    while (common < min && a[common] == b[common]) common++
    return common >= 3 && common >= min - 2
  }

  /** The spoken name matches the full name when every spoken word is similar to some word of the full name. */
  @JvmStatic
  fun nameMatches(spoken: String, full: String): Boolean {
    val sw = normalize(spoken).split(Regex("\\s+")).filter { it.isNotEmpty() }
    val fw = normalize(full).split(Regex("[\\s,.-]+")).filter { it.isNotEmpty() }
    if (sw.isEmpty() || fw.isEmpty()) return false
    return sw.all { w -> fw.any { similar(w, it) } }
  }

  @JvmStatic
  fun load(context: Context): MutableList<Sub> {
    val out = ArrayList<Sub>()
    try {
      val raw = NikaAskSettings.prefs(context).getString(P_SUBS, null) ?: return out
      val arr = JSONArray(raw)
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val names = ArrayList<String>()
        val na = o.optJSONArray("names")
        if (na != null) for (j in 0 until na.length()) names.add(na.optString(j))
        out.add(Sub(names, o.optString("kind", "phone"), o.optString("value", "")))
      }
    } catch (e: Exception) {
      // a broken list is shown as an empty one
    }
    return out
  }

  @JvmStatic
  fun save(context: Context, list: List<Sub>) {
    val arr = JSONArray()
    for (s in list) {
      val o = JSONObject()
      o.put("names", JSONArray(s.names))
      o.put("kind", s.kind)
      o.put("value", s.value)
      arr.put(o)
    }
    NikaAskSettings.prefs(context).edit().putString(P_SUBS, arr.toString()).apply()
  }

  /** Subscribers that the spoken name fits; [via] narrows the way (phone, telegram, viber, whatsapp) or is empty. */
  @JvmStatic
  fun find(context: Context, spoken: String, via: String): List<Sub> {
    val want = via.lowercase().trim()
    return load(context).filter { s ->
      s.names.any { nameMatches(spoken, it) } && (want.isEmpty() || want == "any" || s.kind == want)
    }
  }

  @JvmStatic
  fun kindLabel(context: Context, kind: String): String =
    when (kind) {
      "telegram" -> "Telegram"
      "viber" -> "Viber"
      "whatsapp" -> "WhatsApp"
      else -> context.getString(com.google.android.accessibility.talkback.R.string.nika_ask_kind_phone)
    }
}
