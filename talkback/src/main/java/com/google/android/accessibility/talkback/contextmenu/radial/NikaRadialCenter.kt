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

package com.google.android.accessibility.talkback.contextmenu.radial

import android.accessibilityservice.AccessibilityGestureEvent
import android.content.Context
import android.graphics.PointF
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika (version 150): the circle menu opens where the finger ended the gesture, not in the middle of the screen (the
 * switch "Menu where the gesture ended" in the settings of the menu). The last place of the finger is kept from the
 * touches and from the gestures; if it is older than 3 seconds (the menu was opened with a key or a voice command),
 * the menu stays in the middle. Near the edges the circle is moved in, so that its items can still be reached.
 */
object NikaRadialCenter {
  const val PREF = "nika_radial_at_finger"
  private const val FRESH_MS = 3000L

  @Volatile private var x = 0f
  @Volatile private var y = 0f
  @Volatile private var time = 0L

  /** A touch of the screen (several fingers: their middle). */
  @JvmStatic
  fun onMotion(event: MotionEvent?) {
    if (event == null) return
    try {
      val n = event.pointerCount
      if (n <= 0) return
      var sx = 0f
      var sy = 0f
      for (i in 0 until n) {
        sx += event.getX(i)
        sy += event.getY(i)
      }
      // The touches come in the coordinates of the screen; rawX is the same for the first finger.
      x = sx / n
      y = sy / n
      time = SystemClock.uptimeMillis()
    } catch (e: Throwable) {
      // skip
    }
  }

  /** A gesture recognized by the system: its last point. */
  @JvmStatic
  fun onGesture(event: AccessibilityGestureEvent?) {
    if (event == null || Build.VERSION.SDK_INT < 30) return
    try {
      val list = event.motionEvents
      if (list.isNullOrEmpty()) return
      onMotion(list[list.size - 1])
    } catch (e: Throwable) {
      // skip
    }
  }

  /** Moves [center] (the middle of the screen of [w] x [h]) to the end of the gesture, if the setting is on. */
  @JvmStatic
  fun apply(context: Context, center: PointF, w: Float, h: Float, margin: Float) {
    try {
      val on = SharedPreferencesUtils.getSharedPreferences(context).getBoolean(PREF, false)
      if (!on) return
      val age = SystemClock.uptimeMillis() - time
      if (time == 0L || age > FRESH_MS) {
        NikaDiag.log("radial", "no fresh touch (" + age + " ms): the menu is in the middle")
        return
      }
      val m = margin.coerceAtMost(minOf(w, h) / 2f)
      val cx = x.coerceIn(m, w - m)
      val cy = y.coerceIn(m, h - m)
      center.set(cx, cy)
      NikaDiag.log("radial", "the menu opens at " + cx.toInt() + "," + cy.toInt() + " (the finger at " + x.toInt() + "," + y.toInt() + ")")
    } catch (e: Throwable) {
      // the middle of the screen
    }
  }
}
