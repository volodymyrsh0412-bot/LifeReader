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
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika, version 157: the selected text in an edit field.
 * - When the selection stops changing for a moment, the whole selected text is said: "Selected: ...".
 * - When the selected text is deleted (or cut, or typed over), the whole deleted text is said, then "Selection canceled".
 * - When the selection just goes away (the cursor moved, the selection mode was turned off), "Selection canceled".
 * Deleting one letter at a time is not touched. Password fields are not read.
 */
object NikaSelectionSpeak {
  private const val SETTLE_MS = 900L
  private const val CLEARED_MS = 350L
  private val handler = Handler(Looper.getMainLooper())
  private var service: TalkBackService? = null
  private var sel = ""
  private var selFrom = -1
  private var selTo = -1
  // The last selection that was there, kept a little after it went away (the text change may come after it).
  private var lastSel = ""
  private var lastFrom = -1
  private var lastTo = -1
  private var lastAt = 0L
  private var spoken = ""

  private val sayAll = Runnable {
    val s = service ?: return@Runnable
    if (sel.isNotEmpty() && sel != spoken) {
      spoken = sel
      speak(s, s.getString(R.string.nika_sel_selected, sel))
    }
  }

  private val sayCleared = Runnable {
    val s = service ?: return@Runnable
    speak(s, s.getString(R.string.nika_sel_cleared))
  }

  @JvmStatic
  fun onEvent(s: TalkBackService, e: AccessibilityEvent?) {
    if (e == null) return
    try {
      service = s
      when (e.eventType) {
        AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> selection(e)
        AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> changed(e)
      }
    } catch (x: RuntimeException) {
      NikaDiag.log("selection", "error: " + x)
    }
  }

  private fun selection(e: AccessibilityEvent) {
    if (e.isPassword) return
    val text = e.text?.firstOrNull()?.toString() ?: return
    val a = minOf(e.fromIndex, e.toIndex)
    val b = maxOf(e.fromIndex, e.toIndex)
    if (a >= 0 && b > a && b <= text.length) {
      sel = text.substring(a, b)
      selFrom = a
      selTo = b
      handler.removeCallbacks(sayCleared)
      handler.removeCallbacks(sayAll)
      handler.postDelayed(sayAll, SETTLE_MS)
      return
    }
    if (sel.isNotEmpty()) {
      // The selection went away.
      lastSel = sel
      lastFrom = selFrom
      lastTo = selTo
      lastAt = SystemClock.uptimeMillis()
      handler.removeCallbacks(sayAll)
      handler.removeCallbacks(sayCleared)
      handler.postDelayed(sayCleared, CLEARED_MS)
      NikaDiag.log("selection", "the selection went away (" + lastSel.length + " characters)")
    }
    sel = ""
    spoken = ""
  }

  private fun changed(e: AccessibilityEvent) {
    if (e.isPassword) return
    val removed = e.removedCount
    if (removed < 2) return
    val before = e.beforeText?.toString() ?: return
    val from = e.fromIndex
    val now = SystemClock.uptimeMillis()
    val (f, t) =
      when {
        sel.isNotEmpty() -> Pair(selFrom, selTo)
        lastSel.isNotEmpty() && now - lastAt < 1500L -> Pair(lastFrom, lastTo)
        else -> return
      }
    if (from != f || removed != t - f || from + removed > before.length) return
    val gone = before.substring(from, from + removed)
    handler.removeCallbacks(sayAll)
    handler.removeCallbacks(sayCleared)
    sel = ""
    spoken = ""
    lastSel = ""
    NikaDiag.log("selection", "the selected text is deleted (" + gone.length + " characters)")
    val s = service ?: return
    val words = s.getString(R.string.nika_sel_deleted, gone) + ". " + s.getString(R.string.nika_sel_cleared)
    // A little later, so that it is not cut by the own speech of the field.
    handler.postDelayed({ speak(s, words) }, 150L)
  }

  private fun speak(s: TalkBackService, text: String) {
    try {
      s.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        Performance.EVENT_ID_UNTRACKED,
      )
    } catch (x: RuntimeException) {
      // skip
    }
  }
}
