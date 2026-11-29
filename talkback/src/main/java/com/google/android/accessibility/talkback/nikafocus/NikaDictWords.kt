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

package com.google.android.accessibility.talkback.nikafocus

import android.content.Context
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika: words that are said while dictating are turned into signs: "comma" into ",", "question mark"
 * into "?". There is a built-in list and a list of the user. A line of the list of the user is the word,
 * a separator and the sign, for example "крапка - .".
 */
object NikaDictWords {
  const val PREF_BUILTIN = "nika_dw_builtin"
  const val PREF_CAPS = "nika_dw_caps"
  const val PREF_WORDS = "nika_dw_words"

  private val SEPARATORS = listOf("->", "\u2192", "=", "\u2014", "\u2013", " - ", "\t")

  private val BUILTIN: List<Pair<String, String>> =
    listOf(
      "крапка з комою" to ";",
      "знак оклику" to "!",
      "знак питання" to "?",
      "три крапки" to "\u2026",
      "крапка" to ".",
      "кома" to ",",
      "двокрапка" to ":",
      "тире" to "\u2014",
      "дефіс" to "-",
      "відкрити дужку" to "(",
      "закрити дужку" to ")",
      "відкрити лапки" to "\u00AB",
      "закрити лапки" to "\u00BB",
      "новий рядок" to "\n",
      "новий абзац" to "\n\n",
      "точка с запятой" to ";",
      "восклицательный знак" to "!",
      "вопросительный знак" to "?",
      "многоточие" to "\u2026",
      "точка" to ".",
      "запятая" to ",",
      "двоеточие" to ":",
      "дефис" to "-",
      "открыть скобку" to "(",
      "закрыть скобку" to ")",
      "открыть кавычки" to "\u00AB",
      "закрыть кавычки" to "\u00BB",
      "новая строка" to "\n",
      "новый абзац" to "\n\n",
      "semicolon" to ";",
      "exclamation mark" to "!",
      "exclamation point" to "!",
      "question mark" to "?",
      "ellipsis" to "\u2026",
      "full stop" to ".",
      "period" to ".",
      "comma" to ",",
      "colon" to ":",
      "dash" to "\u2014",
      "hyphen" to "-",
      "open bracket" to "(",
      "close bracket" to ")",
      "new line" to "\n",
      "new paragraph" to "\n\n",
    )

  /** The built-in words, one per line, as they are shown to the user. */
  @JvmStatic
  fun builtinText(): String =
    BUILTIN.joinToString("\n") { it.first + " - " + it.second.replace("\n", "\\n") }

  /** The lines of the list of the user: the word and the sign. */
  @JvmStatic
  fun parse(text: String): List<Pair<String, String>> {
    val result = ArrayList<Pair<String, String>>()
    for (raw in text.split("\n")) {
      val line = raw.trim()
      if (line.isEmpty()) continue
      var at = -1
      var len = 0
      for (sep in SEPARATORS) {
        val i = line.indexOf(sep)
        if (i > 0 && (at < 0 || i < at)) {
          at = i
          len = sep.length
        }
      }
      if (at < 0) continue
      val word = line.substring(0, at).trim()
      val sign = line.substring(at + len).trim().replace("\\n", "\n")
      if (word.isNotEmpty() && sign.isNotEmpty()) result.add(word to sign)
    }
    return result
  }

  @JvmStatic
  fun apply(context: Context, text: String): String {
    val prefs = SharedPreferencesUtils.getSharedPreferences(context)
    val pairs = ArrayList<Pair<String, String>>()
    pairs.addAll(parse(prefs.getString(PREF_WORDS, "") ?: ""))
    if (prefs.getBoolean(PREF_BUILTIN, true)) pairs.addAll(BUILTIN)
    var out = text
    // The longest words first, so that "крапка з комою" is not cut into two words.
    for ((word, sign) in pairs.sortedByDescending { it.first.length }) {
      val re = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(word) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
      out = re.replace(out) { sign }
    }
    out = Regex("\\s+([,.!?:;\u2026)])").replace(out) { it.groupValues[1] }
    out = Regex("([(\u00AB])\\s+").replace(out) { it.groupValues[1] }
    if (prefs.getBoolean(PREF_CAPS, true)) {
      out = Regex("([.!?\u2026]\\s+)(\\p{Ll})").replace(out) { it.groupValues[1] + it.groupValues[2].uppercase() }
    }
    return out.trim()
  }
}
