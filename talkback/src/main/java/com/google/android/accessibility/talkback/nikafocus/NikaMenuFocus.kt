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
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika: when the menu of actions opens (a window above any application), the accessibility focus must move into it,
 * so that swipes walk along the items of the menu and not along the application under it. If after a short time
 * nothing in the menu has the accessibility focus, it is put on the first item.
 */
object NikaMenuFocus {
  private val handler = Handler(Looper.getMainLooper())
  private val delays = longArrayOf(350L, 900L)

  @JvmStatic
  fun opened(window: android.view.Window?) {
    val decor = window?.decorView ?: return
    keepDark(window, "after the show")
    handler.postDelayed({ keepDark(window, "later") }, 250L)
    for (d in delays) {
      handler.postDelayed({ ensure(decor) }, d)
    }
  }

  /** While the screen is hidden the window of the menu keeps the low brightness. */
  private fun keepDark(window: android.view.Window, when_: String) {
    try {
      val b = com.google.android.accessibility.utils.widget.DialogUtils.nikaDimBrightness
      val a = window.attributes
      NikaDiag.log("menufocus", "brightness of the hidden screen " + b + ", the window has " + a.screenBrightness + " (" + when_ + ")")
      if (b >= 0f && a.screenBrightness != b) {
        a.screenBrightness = b
        window.attributes = a
      }
      // While the screen is hidden the menu must not light it up: it is drawn almost transparent (not fully: a view with zero
      // alpha is not visible to the screen reader), the screen reader and the touch still work.
      if (b >= 0f) window.decorView.alpha = 0.02f
    } catch (e: RuntimeException) {
      NikaDiag.log("menufocus", "brightness failed: " + e)
    }
  }

  private fun ensure(decor: View) {
    try {
      if (!decor.isAttachedToWindow) return
      if (hasFocus(decor)) return
      val target = firstItem(decor)
      if (target == null) {
        NikaDiag.log("menufocus", "no item found in the menu")
        return
      }
      val ok = target.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
      NikaDiag.log("menufocus", "the focus was not in the menu, it is put on the first item: " + ok)
    } catch (e: Exception) {
      NikaDiag.log("menufocus", "failed: " + e)
    }
  }

  private fun hasFocus(v: View): Boolean {
    if (v.isAccessibilityFocused) return true
    if (v is ViewGroup) {
      for (i in 0 until v.childCount) {
        if (hasFocus(v.getChildAt(i))) return true
      }
    }
    return false
  }

  private fun firstItem(v: View): View? {
    if (v is ViewGroup) {
      for (i in 0 until v.childCount) {
        val c = v.getChildAt(i)
        if (c.visibility != View.VISIBLE) continue
        val r = firstItem(c)
        if (r != null) return r
      }
    }
    if (v !is ViewGroup && v.isShown && (v.isClickable || v.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO)) {
      return v
    }
    return null
  }
}
