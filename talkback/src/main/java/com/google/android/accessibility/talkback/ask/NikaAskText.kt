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
package com.google.android.accessibility.talkback.ask

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika: a double tap in a text field that already has the cursor (the keyboard is open) moves the cursor to the beginning of
 * the text, and the next double tap to its end, as on the iPhone. The first double tap in a field works as usual.
 */
object NikaAskText {
  const val P_EDGE = "nika_text_edge_dtap"

  @JvmStatic
  fun enabled(context: Context): Boolean = SharedPreferencesUtils.getSharedPreferences(context).getBoolean(P_EDGE, true)

  private fun keyboardShown(context: Context): Boolean {
    val service = context as? AccessibilityService ?: return false
    return try {
      service.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    } catch (e: RuntimeException) {
      false
    }
  }

  /** Returns true when the double tap was used to move the cursor. */
  @JvmStatic
  fun doubleTap(context: Context, node: AccessibilityNodeInfo?): Boolean {
    if (node == null || !enabled(context)) return false
    try {
      if (!node.isEditable || !node.isFocused) return false
      // Only while the keyboard is on the screen, so that the first double tap, which opens the field, works as usual.
      if (!keyboardShown(context)) return false
      val text = node.text?.toString().orEmpty()
      val atStart = node.textSelectionStart == 0 && node.textSelectionEnd == 0
      val target = if (atStart) text.length else 0
      val args = Bundle()
      args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, target)
      args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, target)
      if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)) return false
      NikaAskSpeak.say(context, if (target == 0) R.string.nika_tx_start else R.string.nika_tx_end)
      return true
    } catch (e: RuntimeException) {
      return false
    }
  }
}
