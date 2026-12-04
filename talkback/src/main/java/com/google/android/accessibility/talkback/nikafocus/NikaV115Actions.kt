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

import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaUnlabeled
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/** Nika: the gesture or key that turns the focus on elements without a label on and off. */
object NikaV115Actions {
  const val UNL_TOGGLE = "nika_unl_toggle"

  @JvmStatic fun isAction(value: String?): Boolean = value == UNL_TOGGLE

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    if (value != UNL_TOGGLE) return false
    try {
      val prefs = SharedPreferencesUtils.getSharedPreferences(service)
      val now = !prefs.getBoolean(NikaUnlabeled.PREF_ON, false)
      prefs.edit().putBoolean(NikaUnlabeled.PREF_ON, now).apply()
      service.speechController.speak(
        service.getString(if (now) R.string.nika_unl_now_on else R.string.nika_unl_now_off),
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
    return true
  }
}
