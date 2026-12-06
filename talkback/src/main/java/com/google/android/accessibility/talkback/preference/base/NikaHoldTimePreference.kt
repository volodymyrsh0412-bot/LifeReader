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

package com.google.android.accessibility.talkback.preference.base

import android.app.AlertDialog
import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.core.view.ViewCompat
import androidx.preference.Preference
import com.google.android.accessibility.talkback.R

/** Nika: after how long the held touch is lifted by itself (from 1 minute to 5 hours). One item; the slider opens in a window. */
class NikaHoldTimePreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
  private val steps = intArrayOf(1, 2, 3, 4, 5, 7, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240, 300)

  init {
    isPersistent = true
  }

  private fun minutes(): Int = getPersistedInt(3).coerceIn(1, 300)

  private fun indexOf(m: Int): Int {
    var best = 0
    for (i in steps.indices) if (steps[i] <= m) best = i
    return best
  }

  private fun text(m: Int): String =
    when {
      m < 60 -> context.getString(R.string.nika_hold_min, m)
      m % 60 == 0 -> context.getString(R.string.nika_hold_hours, m / 60)
      else -> context.getString(R.string.nika_hold_hm, m / 60, m % 60)
    }

  override fun getSummary(): CharSequence = text(minutes())

  override fun onClick() {
    val bar = SeekBar(context)
    bar.max = steps.size - 1
    bar.progress = indexOf(minutes())
    bar.contentDescription = context.getString(R.string.nika_hold_time_title)
    ViewCompat.setStateDescription(bar, text(minutes()))
    bar.setOnSeekBarChangeListener(
      object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
          val m = steps[progress.coerceIn(0, steps.size - 1)]
          ViewCompat.setStateDescription(bar, text(m))
          if (fromUser) {
            persistInt(m)
            notifyChanged()
          }
        }

        override fun onStartTrackingTouch(seekBar: SeekBar?) {}

        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
      }
    )
    val box = LinearLayout(context)
    val pad = (16 * context.resources.displayMetrics.density).toInt()
    box.setPadding(pad, pad, pad, pad)
    box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    AlertDialog.Builder(context)
      .setTitle(R.string.nika_hold_time_title)
      .setView(box)
      .setPositiveButton(android.R.string.ok, null)
      .show()
  }
}
