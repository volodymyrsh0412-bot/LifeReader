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
import com.google.android.accessibility.talkback.nikafocus.NikaExtras

/** Nika: for how long the quiet that is turned on by a gesture lasts, from 1 second to 3 minutes. */
class NikaQuietPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {

  init {
    isPersistent = true
  }

  private fun seconds(): Int = getPersistedInt(NikaExtras.QUIET_DEFAULT).coerceIn(1, 180)

  override fun getSummary(): CharSequence = NikaExtras.formatSeconds(context, seconds())

  override fun onClick() {
    val steps = NikaExtras.QUIET_STEPS
    var index = steps.indexOfFirst { it >= seconds() }
    if (index < 0) index = steps.size - 1
    val bar = SeekBar(context)
    bar.max = steps.size - 1
    bar.progress = index
    bar.contentDescription = context.getString(R.string.nika_quiet_title)
    bar.setOnSeekBarChangeListener(
      object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
          if (fromUser) {
            persistInt(steps[progress.coerceIn(0, steps.size - 1)])
            notifyChanged()
            ViewCompat.setStateDescription(bar, NikaExtras.formatSeconds(context, seconds()))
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
    ViewCompat.setStateDescription(bar, NikaExtras.formatSeconds(context, seconds()))
    AlertDialog.Builder(context)
      .setTitle(R.string.nika_quiet_title)
      .setView(box)
      .setPositiveButton(android.R.string.ok, null)
      .show()
  }
}
