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

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika: "Hold touch on the focused element". The first use puts a finger on the element in focus and keeps it there (for
 * example the record button of a voice message in Telegram). A touch of the screen anywhere (for example in the right
 * corner), or the same action once more, lifts the finger, and the message is sent.
 */
object NikaHoldFocus {
  const val ACTION = "nika_hold_focus"

  const val PREF_MINUTES = "nika_holdfocus_minutes"
  private const val DEFAULT_MINUTES = 3
  // The touch events of the held finger itself come right after the start: they must not end the hold.
  private const val IGNORE_MS = 1500L

  private val handler = Handler(Looper.getMainLooper())
  private var stroke: GestureDescription.StrokeDescription? = null
  private var x = 0f
  private var y = 0f
  private var startAt = 0L
  private var svc: TalkBackService? = null
  private val limit = Runnable { release("the time limit") }

  @JvmStatic
  fun toggle(service: TalkBackService) {
    if (stroke != null) release("the action was used again") else start(service)
  }

  private fun focused(service: TalkBackService): AccessibilityNodeInfo? {
    try {
      service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)?.let { return it }
    } catch (e: RuntimeException) {
      // look in the windows
    }
    for (w in service.windows) {
      val n = w.root?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      if (n != null) return n
    }
    return null
  }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  /** After how long a forgotten hold is lifted (the setting is from 1 minute to 5 hours). */
  private fun limitMs(service: TalkBackService): Long {
    val minutes =
      try {
        com.google.android.accessibility.utils.SharedPreferencesUtils.getSharedPreferences(service)
          .getInt(PREF_MINUTES, DEFAULT_MINUTES)
      } catch (e: RuntimeException) {
        DEFAULT_MINUTES
      }
    return minutes.coerceIn(1, 300) * 60_000L
  }

  private fun start(service: TalkBackService) {
    val node = focused(service)
    val r = Rect()
    node?.getBoundsInScreen(r)
    if (node == null || r.isEmpty) {
      say(service, service.getString(R.string.nika_hold_focus_none))
      return
    }
    x = r.exactCenterX()
    y = r.exactCenterY()
    val path = Path()
    path.moveTo(x, y)
    val s = GestureDescription.StrokeDescription(path, 0L, 400L, true)
    if (!service.dispatchGesture(GestureDescription.Builder().addStroke(s).build(), null, null)) {
      say(service, service.getString(R.string.nika_hold_focus_none))
      return
    }
    stroke = s
    svc = service
    startAt = SystemClock.uptimeMillis()
    handler.removeCallbacks(limit)
    handler.postDelayed(limit, limitMs(service))
    NikaDiag.log("holdfocus", "the finger is held on the focused element at " + x.toInt() + "," + y.toInt())
    // A short vibration instead of speech: the speech would be recorded into the voice message.
    try {
      val v = service.getSystemService(Vibrator::class.java)
      v?.vibrate(VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE))
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun release(why: String) {
    val prev = stroke ?: return
    stroke = null
    handler.removeCallbacks(limit)
    val service = svc ?: return
    val path = Path()
    path.moveTo(x, y)
    service.dispatchGesture(
      GestureDescription.Builder().addStroke(prev.continueStroke(path, 0L, 100L, false)).build(),
      null,
      null,
    )
    NikaDiag.log("holdfocus", "the finger is lifted: " + why)
    say(service, service.getString(R.string.nika_hold_focus_off))
  }

  /** A touch of the screen while the finger is held lifts it. */
  @JvmStatic
  fun onEvent(e: AccessibilityEvent?) {
    if (e == null || stroke == null) return
    if (SystemClock.uptimeMillis() - startAt < IGNORE_MS) return
    when (e.eventType) {
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
      AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_START,
      AccessibilityEvent.TYPE_GESTURE_DETECTION_START,
      AccessibilityEvent.TYPE_VIEW_HOVER_ENTER -> release("a touch of the screen")
    }
  }
}
