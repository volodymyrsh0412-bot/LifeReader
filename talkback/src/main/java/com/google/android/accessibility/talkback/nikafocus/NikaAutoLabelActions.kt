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

import android.app.AlertDialog
import android.view.ContextThemeWrapper
import android.view.WindowManager
import android.widget.EditText
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaAutoLabel
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/** Nika: the gesture "Name the element" gives the focused element a name that Nika remembers. */
object NikaAutoLabelActions {
  const val RENAME = "nika_autolabel_rename"

  @JvmStatic fun isAction(value: String?): Boolean = value == RENAME

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    if (value != RENAME) return false
    try {
      val raw = service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      if (raw == null) {
        say(service, service.getString(R.string.nika_autolabel_nofocus))
        return true
      }
      val node = AccessibilityNodeInfoCompat.wrap(raw)
      val key = NikaAutoLabel.keyOf(node)
      val input = EditText(service)
      input.setText(NikaAutoLabel.saved(service, key))
      val ctx = ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)
      val d =
        AlertDialog.Builder(ctx)
          .setTitle(service.getString(R.string.nika_autolabel_title))
          .setView(input)
          .setPositiveButton(service.getString(R.string.nika_autolabel_save)) { _, _ ->
            NikaAutoLabel.remember(service, key, input.text.toString())
            say(service, service.getString(if (input.text.isNullOrBlank()) R.string.nika_autolabel_cleared else R.string.nika_autolabel_saved))
          }
          .setNegativeButton(service.getString(R.string.nika_autolabel_cancel), null)
          .create()
      d.window?.let { com.google.android.accessibility.utils.widget.DialogUtils.setWindowTypeToDialog(it) }
      com.google.android.accessibility.utils.widget.DialogUtils.nikaHide(d.window) // Nika 843
      d.show()
    } catch (e: RuntimeException) {
      say(service, service.getString(R.string.nika_autolabel_nofocus))
    }
    return true
  }
}
