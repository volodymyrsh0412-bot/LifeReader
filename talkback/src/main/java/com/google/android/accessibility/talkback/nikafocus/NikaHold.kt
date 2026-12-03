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
import android.view.accessibility.AccessibilityEvent
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.NikaSilence

/**
 * Nika: a finger that is held on the screen after a double tap (the record button of a voice message in Telegram) is
 * not exploring: it does not touch elements one after another. For the time of such a hold the screen reader stops
 * speaking, so that the reading of a message that gets the focus is not recorded into the voice message.
 */
object NikaHold {
  private const val DELAY_MS = 700L
  private val handler = Handler(Looper.getMainLooper())
  private var touching = false
  private var moved = false
  private var service: TalkBackService? = null

  private val check = Runnable {
    if (touching && !moved && !NikaSilence.hold) {
      NikaSilence.hold = true
      NikaDiag.log("hold", "the finger is held: the speech and the moving of the focus are off until it is lifted")
      handler.removeCallbacks(force)
      handler.postDelayed(force, 180000L)
      try {
        service?.speechController?.interrupt(false)
      } catch (e: RuntimeException) {
        // skip
      }
    }
  }

  // A safety: the silence never stays on for ever, even when the end of the touch was not seen.
  private val force = Runnable {
    if (NikaSilence.hold) {
      NikaSilence.hold = false
      NikaDiag.log("hold", "the silence is ended by the time limit")
    }
  }

  private val release = Runnable {
    if (!touching && NikaSilence.hold) {
      NikaSilence.hold = false
      handler.removeCallbacks(force)
      NikaDiag.log("hold", "the finger is lifted: the speech is on")
    }
  }

  /** A gesture of the screen reader (a swipe, a tap with fingers) is done: this touch is not a held finger. */
  @JvmStatic
  fun gesture() {
    NikaExtras.userMoved()
    if (!NikaSilence.hold) {
      moved = true
      handler.removeCallbacks(check)
    }
  }

  @JvmStatic
  fun onEvent(s: TalkBackService, e: AccessibilityEvent?) {
    if (e == null) return
    service = s
    try {
      NikaExtras.onEvent(s, e)
    } catch (x: RuntimeException) {
      NikaDiag.log("extra", "event: " + x)
    }
    when (e.eventType) {
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_START -> {
        touching = true
        moved = false
        handler.removeCallbacks(release)
        handler.removeCallbacks(check)
        handler.postDelayed(check, DELAY_MS)
      }
      AccessibilityEvent.TYPE_VIEW_HOVER_ENTER,
      AccessibilityEvent.TYPE_VIEW_HOVER_EXIT,
      AccessibilityEvent.TYPE_GESTURE_DETECTION_START -> {
        if (!NikaSilence.hold) {
          moved = true
          handler.removeCallbacks(check)
        }
      }
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_END -> {
        touching = false
        handler.removeCallbacks(check)
        if (NikaSilence.hold) {
          handler.removeCallbacks(release)
          handler.postDelayed(release, 700L)
        }
      }
    }
  }
}
