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
  private const val DELAY_MS = 500L
  // The second touch of a double tap comes quickly after the first short one; a swipe, a slow exploring or a touch
  // after a pause is never a held record button.
  private const val TAP_GAP_MS = 600L
  private const val TAP_MAX_MS = 450L
  // Version 140: on new Android (17) a double tap and hold comes as one touch from the first tap to the lift, with no
  // short tap before it. Such a touch never starts the touch exploration; a usual finger starts it in about 0.15 s.
  // So a touch that lies still this long without any exploration or gesture is a held double tap too.
  private const val NO_EXPLORE_MS = 700L
  private val handler = Handler(Looper.getMainLooper())
  private var touching = false
  private var moved = false
  private var eligible = false
  private var startAt = 0L
  private var lastEndAt = 0L
  private var lastWasTap = false
  private var service: TalkBackService? = null

  private val check = Runnable {
    val long = android.os.SystemClock.uptimeMillis() - startAt >= NO_EXPLORE_MS - 20L
    if (touching && !moved && (eligible || long) && !NikaSilence.hold) {
      NikaSilence.hold = true
      NikaDiag.log(
        "hold",
        (if (eligible) "the finger is held after a tap" else "the touch lies still without exploration (a held double tap)") +
          ": the speech and the moving of the focus are off until it is lifted",
      )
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

  private fun releaseNow(why: String) {
    handler.removeCallbacks(check)
    handler.removeCallbacks(release)
    if (NikaSilence.hold && !NikaSilence.nikaFinger) {
      NikaSilence.hold = false
      handler.removeCallbacks(force)
      NikaDiag.log("hold", "the speech is on: " + why)
    }
  }

  /** Nika 843: the end of the touch was lost, so the silence of a held finger must not go on. */
  @JvmStatic
  fun touchLost() {
    touching = false
    releaseNow("the touch was lost")
  }

  private val release = Runnable {
    if (!touching) releaseNow("the finger is lifted")
  }

  /** A gesture of the screen reader (a swipe, a tap with fingers) is done: this touch is not a held finger. */
  @JvmStatic
  fun gesture() {
    NikaExtras.userMoved()
    moved = true
    lastWasTap = false
    releaseNow("a gesture")
  }

  @JvmStatic
  fun onEvent(s: TalkBackService, e: AccessibilityEvent?) {
    if (e == null) return
    service = s
    com.google.android.accessibility.talkback.macros.NikaHoldFocus.onEvent(e)
    try {
      NikaExtras.onEvent(s, e)
    } catch (x: RuntimeException) {
      NikaDiag.log("extra", "event: " + x)
    }
    // Version 147: hints for the voice «Голос Ніки».
    try {
      NikaHolosHint.onEvent(s, e)
    } catch (x: RuntimeException) {
      NikaDiag.log("extra", "holos: " + x)
    }
    val now = android.os.SystemClock.uptimeMillis()
    when (e.eventType) {
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_START -> {
        // A new touch: the finger of the old one was lifted, so the old silence is over.
        releaseNow("a new touch")
        touching = true
        moved = false
        startAt = now
        eligible = lastWasTap && now - lastEndAt <= TAP_GAP_MS
        handler.postDelayed(check, DELAY_MS)
        handler.postDelayed(check, NO_EXPLORE_MS)
      }
      AccessibilityEvent.TYPE_VIEW_HOVER_ENTER,
      AccessibilityEvent.TYPE_VIEW_HOVER_EXIT,
      AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_START,
      AccessibilityEvent.TYPE_GESTURE_DETECTION_START -> {
        if (!NikaSilence.hold) {
          moved = true
          handler.removeCallbacks(check)
        }
      }
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_END -> {
        touching = false
        handler.removeCallbacks(check)
        lastEndAt = now
        lastWasTap = !moved && now - startAt <= TAP_MAX_MS
        if (NikaSilence.hold) {
          handler.removeCallbacks(release)
          handler.postDelayed(release, 250L)
        }
      }
    }
  }
}
