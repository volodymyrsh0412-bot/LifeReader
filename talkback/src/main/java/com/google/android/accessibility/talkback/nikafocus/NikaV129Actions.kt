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

import android.os.Handler
import android.os.Looper
import android.accessibilityservice.AccessibilityService
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/** Nika: go to the last used app, and reset the settings of the speech. */
object NikaV129Actions {
  const val LAST_APP = "nika_last_app"
  const val RESET_SPEECH = "nika_reset_speech"

  private val handler = Handler(Looper.getMainLooper())

  @JvmStatic fun isAction(value: String?): Boolean = value == LAST_APP || value == RESET_SPEECH

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    try {
      when (value) {
        LAST_APP -> lastApp(service)
        RESET_SPEECH -> resetSpeech(service)
        else -> return false
      }
    } catch (e: RuntimeException) {
      // skip
    }
    return true
  }

  /** Two quick calls of "Recent apps" bring the previous app to the front. */
  private fun lastApp(service: TalkBackService) {
    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
    handler.postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) }, 400L)
  }

  /** The speed, the pitch and the volume of the speech go back to the standard values. */
  private fun resetSpeech(service: TalkBackService) {
    val prefs = SharedPreferencesUtils.getSharedPreferences(service)
    val editor = prefs.edit()
    for (name in arrayOf("pref_speech_rate_key", "pref_speech_pitch_key", "pref_speech_volume_key", "pref_voice_profile_key")) {
      val id = service.resources.getIdentifier(name, "string", service.packageName)
      if (id != 0) editor.remove(service.getString(id))
    }
    editor.apply()
    service.speechController.speak(
      service.getString(R.string.nika_speech_reset_done),
      SpeechController.QUEUE_MODE_FLUSH_ALL,
      FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
      null,
      Performance.EVENT_ID_UNTRACKED,
    )
  }
}
