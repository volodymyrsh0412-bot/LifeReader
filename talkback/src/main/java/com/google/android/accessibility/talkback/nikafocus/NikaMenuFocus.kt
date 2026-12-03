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
  fun opened(decor: View?) {
    if (decor == null) return
    for (d in delays) {
      handler.postDelayed({ ensure(decor) }, d)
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
