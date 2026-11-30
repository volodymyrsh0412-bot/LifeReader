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

import androidx.preference.PreferenceManager
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.SharedPreferencesUtils

/** Nika: the link between the speech and the translator (the automatic translation), and the switch of it. */
object NikaAutoTranslateBridge {
  private const val PREF_MODE = "nika_tr_auto"
  private const val PREF_LAST = "nika_tr_auto_last"

  /** Called by the speech by its name; it waits for the translation, so it must not run on the main thread. */
  @JvmStatic
  fun translateBlocking(text: String): String? {
    val service = TalkBackService.getInstance() ?: return null
    return try {
      val prefs = SharedPreferencesUtils.getSharedPreferences(service)
      val code = prefs.getString("nika_tr_lang", null) ?: PreferenceManager.getDefaultSharedPreferences(service).getString("nika_tr_lang", "uk") ?: "uk"
      NikaTranslator.get(service).translate(text, code)
    } catch (e: Exception) {
      null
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
    val text = service.getString(if (next == "off") R.string.nika_tr_auto_off else R.string.nika_tr_auto_on)
    service.speechController.speak(
      text,
      com.google.android.accessibility.utils.output.SpeechController.QUEUE_MODE_FLUSH_ALL,
      com.google.android.accessibility.utils.output.FeedbackItem.FLAG_NO_HISTORY or
        com.google.android.accessibility.utils.output.FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
      null,
      com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
    )
  }
}
