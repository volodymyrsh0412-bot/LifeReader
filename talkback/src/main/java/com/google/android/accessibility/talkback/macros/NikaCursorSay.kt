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
package com.google.android.accessibility.talkback.macros

import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/** Nika version 189: says the place of the cursor in a text field ("position 5 of 120") after the cursor stops moving. */
object NikaCursorSay {
  private const val PREF_ON = "nika_v189_cursor_say"
  private const val DELAY_MS = 450L
  private val handler = Handler(Looper.getMainLooper())
  private var pending: Runnable? = null

  @JvmStatic
  fun onHardwareKey(event: android.view.KeyEvent): Boolean = NikaRemote.onHardwareKey(event)

  @JvmStatic
  fun onEvent(service: TalkBackService, event: AccessibilityEvent) {
    try { NikaV189.register(service) } catch (e: Throwable) { /* skip */ }
    try { NikaRemote.onEvent(service) } catch (e: Throwable) { /* skip */ }
    if (event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return
    try {
      val prefs = SharedPreferencesUtils.getSharedPreferences(service)
      if (!prefs.getBoolean(PREF_ON, false)) return
      val from = event.fromIndex
      val to = event.toIndex
      val total = event.itemCount
      if (from < 0 || from != to || total < 0) return
      pending?.let { handler.removeCallbacks(it) }
      val r = Runnable {
        try {
          val text = service.getString(R.string.nika_v189_cursor_text, from + 1, total + 1)
          service.speechController.speak(
            text,
            SpeechController.QUEUE_MODE_QUEUE,
            FeedbackItem.FLAG_NO_HISTORY,
            null,
            Performance.EVENT_ID_UNTRACKED,
          )
        } catch (e: RuntimeException) {
          // skip
        }
      }
      pending = r
      handler.postDelayed(r, DELAY_MS)
    } catch (e: Throwable) {
      // skip
    }
  }
}
