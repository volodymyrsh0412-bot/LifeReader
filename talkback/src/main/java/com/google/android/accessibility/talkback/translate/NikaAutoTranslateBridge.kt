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

package com.google.android.accessibility.talkback.translate

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.preference.PreferenceManager
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils

/** Nika: the link between the speech and the translator (the automatic translation), and the switch of it. */
object NikaAutoTranslateBridge {
  private const val PREF_MODE = "nika_tr_auto"
  private const val PREF_LAST = "nika_tr_auto_last"
  /** A text that begins with this invisible sign is never translated (the messages of the translation itself). */
  private const val MARK = "​"

  @Volatile private var lastReport = 0L

  /** Called by the speech by its name; it waits for the translation, so it must not run on the main thread. */
  @JvmStatic
  fun translateBlocking(text: String): String? {
    val service = TalkBackService.getInstance() ?: return null
    return try {
      val prefs = SharedPreferencesUtils.getSharedPreferences(service)
      val code = prefs.getString("nika_tr_lang", null) ?: PreferenceManager.getDefaultSharedPreferences(service).getString("nika_tr_lang", "uk") ?: "uk"
      NikaTranslator.get(service).translate(text, code)
    } catch (e: Exception) {
      report(service, e)
      null
    }
  }

  /** The reason of a failure is written to the diary and said (not more often than every 30 seconds). */
  private fun report(service: TalkBackService, e: Exception) {
    val message = (e.message ?: e.javaClass.simpleName).take(120)
    NikaDiag.log("autotr", "the translation failed: " + e.javaClass.simpleName + ": " + message)
    val now = SystemClock.uptimeMillis()
    if (now - lastReport < 30000L) return
    lastReport = now
    Handler(Looper.getMainLooper()).post { say(service, service.getString(R.string.nika_tr_auto_error, message)) }
  }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        MARK + text,
        com.google.android.accessibility.utils.output.SpeechController.QUEUE_MODE_FLUSH_ALL,
        com.google.android.accessibility.utils.output.FeedbackItem.FLAG_NO_HISTORY or
          com.google.android.accessibility.utils.output.FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun labelOf(service: TalkBackService, values: Int, entries: Int, value: String): String {
    return try {
      val v = service.resources.getStringArray(values)
      val n = service.resources.getStringArray(entries)
      val i = v.indexOf(value)
      if (i in n.indices) n[i] else value
    } catch (e: RuntimeException) {
      value
    }
  }

  /** Switches the automatic translation off, or on with the mode that was used last (the translation only at first). */
  @JvmStatic
  fun toggle(service: TalkBackService) {
    val prefs = SharedPreferencesUtils.getSharedPreferences(service)
    val now = prefs.getString(PREF_MODE, "off") ?: "off"
    val next =
      if (now == "off") (prefs.getString(PREF_LAST, "only")?.takeIf { it != "off" } ?: "only") else "off"
    val edit = prefs.edit().putString(PREF_MODE, next)
    if (now != "off") edit.putString(PREF_LAST, now)
    edit.apply()
    val text =
      if (next == "off") {
        service.getString(R.string.nika_tr_auto_off)
      } else {
        val code = prefs.getString("nika_tr_lang", null) ?: PreferenceManager.getDefaultSharedPreferences(service).getString("nika_tr_lang", "uk") ?: "uk"
        service.getString(
          R.string.nika_tr_auto_state,
          labelOf(service, R.array.nika_tr_auto_values, R.array.nika_tr_auto_entries, next),
          labelOf(service, R.array.nika_tr_lang2_values, R.array.nika_tr_lang2_entries, code),
        )
      }
    say(service, text)
  }
}
