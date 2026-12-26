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

import android.accessibilityservice.AccessibilityService
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika: reading by characters, words, lines and paragraphs for the elements that do not support it themselves (for
 * example a message of a messenger). Without it the screen reader jumps to the next element at the first swipe.
 */
object NikaWords {
  /**
   * The unit of reading: when the swipe goes by a text unit, it is the unit of the selected reading control, because
   * an element that cannot walk by words keeps the old unit in the screen reader.
   */
  @JvmStatic
  fun unit(context: android.content.Context?, fallback: String): String {
    try {
      if (context != null && (fallback == "CHARACTER" || fallback == "WORD" || fallback == "LINE" || fallback == "PARAGRAPH")) {
        val g = com.google.android.accessibility.talkback.selector.SelectorController.selectionGranularityOf(
          com.google.android.accessibility.talkback.selector.SelectorController.getCurrentSetting(context)
        )
        if (g != null) return g.name
      }
    } catch (e: RuntimeException) {
      // skip
    }
    return fallback
  }

  private var key: String? = null
  private var segments: List<String> = emptyList()
  private var cursor = -1

  private fun split(text: String, unit: String): List<String> =
    when (unit) {
      "CHARACTER" -> text.map { it.toString() }.filter { it.isNotBlank() }
      "WORD" -> Regex("\\S+").findAll(text).map { it.value }.toList()
      "LINE" -> text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
      "PARAGRAPH" -> text.split(Regex("\n+")).map { it.trim() }.filter { it.isNotEmpty() }
      else -> emptyList()
    }

  /** Nika 845: with [phrase] it is a part of the text, so it is the last phrase that can be copied, repeated or translated. */
  private fun say(service: TalkBackService, text: String, phrase: Boolean = false) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        if (phrase) FeedbackItem.FLAG_FORCE_FEEDBACK_ALL else FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  /** Returns true when the step is done here, so the screen reader must not go to another element. */
  @JvmStatic
  fun step(owner: AccessibilityService?, node: AccessibilityNodeInfoCompat?, unit: String, forward: Boolean): Boolean {
    val service = owner as? TalkBackService
    if (service == null || node == null) return false
    try {
      if (!SharedPreferencesUtils.getSharedPreferences(service).getBoolean(NikaExtras.PREF_STAY, true)) return false
      val text = (node.text ?: node.contentDescription)?.toString() ?: return false
      if (text.isBlank()) return false
      val parts = split(text, unit)
      if (parts.isEmpty()) return false
      val id = node.windowId.toString() + "|" + node.viewIdResourceName + "|" + unit + "|" + text.hashCode()
      if (id != key) {
        key = id
        segments = parts
        cursor = if (forward) -1 else parts.size
        NikaDiag.log("words", unit + ": " + parts.size + " parts, node " + node.className + ", the text has " + text.length + " characters")
      }
      val next = cursor + (if (forward) 1 else -1)
      if (next < 0 || next >= segments.size) {
        NikaDiag.log("words", "the end of the text: " + (if (forward) "the end" else "the start"))
        say(service, service.getString(if (forward) R.string.nika_words_end else R.string.nika_words_start))
        return true
      }
      cursor = next
      say(service, segments[next], phrase = true)
      return true
    } catch (e: RuntimeException) {
      NikaDiag.log("words", "failed: " + e)
      return false
    }
  }
}
