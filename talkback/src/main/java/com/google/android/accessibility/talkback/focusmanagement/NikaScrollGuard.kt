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
package com.google.android.accessibility.talkback.focusmanagement

import android.graphics.Rect
import android.os.SystemClock
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika: some lists (the chats of Telegram at the top) say that they can still scroll, but do not
 * move. A swipe at the first item then scrolled again and again and the focus stayed. When the
 * same item at the same place is the start of two swipes in a row, the second does not scroll, and
 * the focus goes on to the next item outside the list.
 */
object NikaScrollGuard {
  private const val WINDOW_MS = 4000L

  private var lastKey = ""
  private var lastTime = 0L

  /** True when the swipe from [pivot] must not scroll, because the last scroll from here did not move anything. */
  @JvmStatic
  fun blocked(pivot: AccessibilityNodeInfoCompat, direction: Int): Boolean {
    return try {
      val bounds = Rect()
      pivot.getBoundsInScreen(bounds)
      val key =
        pivot.getWindowId().toString() +
          "|" + direction +
          "|" + bounds.flattenToString() +
          "|" + (pivot.getViewIdResourceName() ?: "") +
          "|" + (pivot.getText()?.toString() ?: "").hashCode()
      val now = SystemClock.uptimeMillis()
      val same = key == lastKey && now - lastTime < WINDOW_MS
      lastKey = key
      lastTime = now
      if (same) {
        NikaDiag.log("nav", "the list does not move, the focus goes on past it")
        lastKey = ""
      }
      same
    } catch (e: Exception) {
      false
    }
  }
}
