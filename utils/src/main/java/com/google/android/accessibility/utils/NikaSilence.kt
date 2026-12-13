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

package com.google.android.accessibility.utils

import android.os.SystemClock
import com.google.android.accessibility.utils.monitor.RecentUserInput

/** Nika: while the person records a voice (a voice message, dictation) the screen reader says nothing new. */
object NikaSilence {
  /** The finger is held on the screen after a double tap (the record button of a messenger). */
  @Volatile @JvmField var hold = false

  /**
   * The finger of Nika itself holds or a voice message recording is locked (the action "Hold touch on the focused
   * element"): then [hold] stays on until that action ends it, the touches of the person do not end it.
   */
  @Volatile @JvmField var nikaFinger = false

  /** The voice input of Nika listens. */
  @Volatile @JvmField var dictating = false

  /** The quiet that the person asked for with a gesture: from [quietFrom] to [quietUntil] (uptime, ms). */
  @Volatile @JvmField var quietFrom = 0L
  @Volatile @JvmField var quietUntil = 0L

  /** The quiet is on or is just about to start (the answer of the gesture is being said). */
  @JvmStatic
  fun quietActive(): Boolean = SystemClock.uptimeMillis() < quietUntil

  private fun quietNow(): Boolean {
    val now = SystemClock.uptimeMillis()
    return now >= quietFrom && now < quietUntil
  }

  /** Quiet on request lets through only the answers to the gestures, keys and typing of the person. */
  @JvmStatic
  fun isOn(): Boolean = hold || dictating || (quietNow() && !RecentUserInput.isRecent()) || NikaCallMute.isOn()
}
