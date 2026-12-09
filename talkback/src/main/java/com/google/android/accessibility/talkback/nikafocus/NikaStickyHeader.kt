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

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika (version 152): lists with a header that sticks to the top (a date in Telegram, a letter in the contacts, the
 * lists of Compose). Going back, the next item is often under that header: the screen reader puts the focus on it, but
 * it cannot be seen or pressed. Then the item is brought out from under the header (the list moves a little back).
 */
object NikaStickyHeader {
  private val main = Handler(Looper.getMainLooper())
  private var lastNode: AccessibilityNodeInfo? = null
  private var lastTime = 0L

  @JvmStatic
  fun onEvent(event: AccessibilityEvent?) {
    if (event == null || event.eventType != AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) return
    try {
      val n = event.source ?: return
      val now = SystemClock.uptimeMillis()
      if (n == lastNode && now - lastTime < 1500L) return
      val covered = coverage(n) ?: return
      lastNode = n
      lastTime = now
      NikaDiag.log("sticky", "the focused item is " + covered.second + "% under the header of the list: bringing it out")
      val shown =
        try {
          n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        } catch (e: RuntimeException) {
          false
        }
      main.postDelayed(
        {
          try {
            n.refresh()
            if (coverage(n) != null) {
              // Still under the header: the list goes back one step.
              val ok = covered.first.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
              NikaDiag.log("sticky", "still under the header (show on screen " + shown + "); the list back: " + ok)
            }
          } catch (e: RuntimeException) {
            // skip
          }
        },
        250L,
      )
    } catch (e: Throwable) {
      // the focus stays as it is
    }
  }

  /** (the list, how many percent) when [n] is more than half under a header at the top of its list, else null. */
  private fun coverage(n: AccessibilityNodeInfo): Pair<AccessibilityNodeInfo, Int>? {
    val r = Rect()
    n.getBoundsInScreen(r)
    if (r.isEmpty || r.height() < 8) return null
    var list = n.parent
    var depth = 0
    val path = ArrayList<AccessibilityNodeInfo>()
    path.add(n)
    while (list != null && depth < 12) {
      val cls = list.className?.toString() ?: ""
      if (list.isScrollable && !cls.contains("Horizontal") && !cls.contains("ViewPager")) break
      path.add(list)
      list = list.parent
      depth++
    }
    if (list == null || depth >= 12) return null
    val lr = Rect()
    list.getBoundsInScreen(lr)
    if (r.top > lr.top + r.height()) return null // far from the top: no header can cover it
    val cr = Rect()
    for (i in 0 until list.childCount) {
      val ch = list.getChild(i) ?: continue
      if (path.contains(ch)) continue
      ch.getBoundsInScreen(cr)
      if (cr.isEmpty || cr.top > lr.top + 4 || cr.height() > lr.height() / 3) continue
      val inter = Rect()
      if (!inter.setIntersect(cr, r)) continue
      val pct = inter.height() * 100 / r.height()
      if (pct >= 50) return list to pct
    }
    return null
  }
}
