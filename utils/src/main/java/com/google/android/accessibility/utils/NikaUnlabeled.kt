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

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat

/**
 * Nika: elements without a label (an empty View that is focusable, has no text and maybe has
 * children) are skipped by the standard rules. When this is on, such elements get the accessibility
 * focus, are announced as a button, and are activated by the tap that the screen reader already
 * makes when the element has no click action.
 */
object NikaUnlabeled {
  const val PREF_ON = "nika_unl_enabled"
  const val PREF_MODE = "nika_unl_mode"
  const val PREF_SIZE = "nika_unl_size"
  const val PREF_BUTTON = "nika_unl_button"
  private const val MODE_ANY = "any"

  @Volatile private var enabled = false
  @Volatile private var anyMode = false
  @Volatile private var asButtonOn = true
  @Volatile private var minWidthPx = 0
  @Volatile private var minHeightPx = 0
  private var appContext: Context? = null
  private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

  @JvmStatic
  fun init(context: Context) {
    val ctx = context.applicationContext ?: context
    appContext = ctx
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)
    load(ctx, prefs)
    if (listener == null) {
      val l = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key != null && key.startsWith("nika_unl_")) {
          appContext?.let { load(it, p) }
        }
      }
      listener = l
      prefs.registerOnSharedPreferenceChangeListener(l)
    }
  }

  private fun load(ctx: Context, prefs: SharedPreferences) {
    try {
      enabled = prefs.getBoolean(PREF_ON, false)
      anyMode = MODE_ANY == prefs.getString(PREF_MODE, "focusable")
      asButtonOn = prefs.getBoolean(PREF_BUTTON, true)
      val mm = (prefs.getString(PREF_SIZE, "8") ?: "8").toIntOrNull() ?: 8
      val dm = ctx.resources.displayMetrics
      // Version 172: some phones (Samsung) report a wrong physical dpi; then the logical dpi is used.
      val logical = dm.densityDpi.toFloat()
      fun sane(v: Float) = if (v <= 0f || v > logical * 1.5f || v < logical / 1.5f) logical else v
      minWidthPx = (mm * sane(dm.xdpi) / 25.4f).toInt()
      minHeightPx = (mm * sane(dm.ydpi) / 25.4f).toInt()
    } catch (e: RuntimeException) {
      enabled = false
    }
  }

  private fun hasLabel(node: AccessibilityNodeInfoCompat): Boolean =
    !node.text.isNullOrEmpty() || !node.contentDescription.isNullOrEmpty()

  private fun bigEnough(node: AccessibilityNodeInfoCompat): Boolean {
    val r = Rect()
    node.getBoundsInScreen(r)
    return r.width() >= minWidthPx && r.height() >= minHeightPx
  }

  private fun focusableOrClickable(node: AccessibilityNodeInfoCompat): Boolean =
    node.isFocusable || node.isClickable || node.isLongClickable

  /** Children that are focusable or clickable take the focus themselves. */
  private fun hasActionableChild(node: AccessibilityNodeInfoCompat): Boolean {
    for (i in 0 until node.childCount) {
      val c = node.getChild(i) ?: continue
      if (focusableOrClickable(c)) return true
    }
    return false
  }

  /** True when a child (down to [depth] levels) has a text or a description. */
  private fun hasLabelledDescendant(node: AccessibilityNodeInfoCompat, depth: Int): Boolean {
    if (depth <= 0) return false
    for (i in 0 until node.childCount) {
      val c = node.getChild(i) ?: continue
      if (hasLabel(c) || hasLabelledDescendant(c, depth - 1)) return true
    }
    return false
  }

  /** A focusable element with nothing to speak (the standard rules refuse it). */
  @JvmStatic
  fun qualifies(node: AccessibilityNodeInfoCompat?): Boolean {
    if (!enabled || node == null) return false
    return try {
      node.isVisibleToUser &&
        !node.isScrollable &&
        !hasLabel(node) &&
        // Version 178: an element that can be pressed is a button whatever its size (Reserve+ has a small one).
        (bigEnough(node) || node.isClickable) &&
        !hasActionableChild(node)
    } catch (e: RuntimeException) {
      false
    }
  }

  /** Any visible leaf without text (only in the "any element" mode) that is not focusable. */
  @JvmStatic
  fun qualifiesAny(node: AccessibilityNodeInfoCompat?): Boolean {
    if (!enabled || !anyMode || node == null) return false
    return try {
      node.childCount == 0 &&
        node.isVisibleToUser &&
        !node.isScrollable &&
        !hasLabel(node) &&
        bigEnough(node)
    } catch (e: RuntimeException) {
      false
    }
  }

  private var lastLog = 0L

  /**
   * The role "button" for an element without a label that can be pressed or focused, or that Nika itself focuses.
   * Version 174: it does not depend on the switch "Focus on unlabeled elements" (the phone can focus such an element
   * itself and say "Unlabeled"); any class counts, but an element whose children have a text keeps the name made of
   * them; an empty element that the "any element" mode focuses is a button too. The decision goes to the diary.
   */
  @JvmStatic
  fun asButton(node: AccessibilityNodeInfoCompat?): Boolean {
    if (!asButtonOn || node == null) return false
    return try {
      val cn = node.className?.toString()
      val labelled = hasLabel(node)
      val pressable = node.isClickable || node.isLongClickable || node.isFocusable
      val result =
        !labelled &&
          !hasLabelledDescendant(node, 3) &&
          (pressable || qualifiesAny(node))
      if (!labelled && node.isVisibleToUser) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastLog > 300L) {
          lastLog = now
          NikaDiag.log(
            "unl",
            "button=" + result + " class=" + cn + " clickable=" + node.isClickable + " focusable=" + node.isFocusable +
              " focusSwitch=" + enabled + " any=" + anyMode,
          )
        }
      }
      result
    } catch (e: RuntimeException) {
      false
    }
  }
}
