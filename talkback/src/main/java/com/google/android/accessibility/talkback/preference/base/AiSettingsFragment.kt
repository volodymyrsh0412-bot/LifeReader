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
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.nikafocus.NikaCurtain
import com.google.android.accessibility.talkback.nikafocus.NikaDescribe
import com.google.android.accessibility.talkback.watch.NikaWatch

/** Nika: the "Artificial intelligence" section: the AI agent and macros. */
class AiSettingsFragment : NikaKeysBaseFragment(R.xml.ai_preferences) {
  override val collapseSections: Boolean = false

  override fun getTitle(): CharSequence = getText(R.string.nika_ai_title)

  override fun onResume() {
    super.onResume()
    describe()
    curtain()
  }

  /** Nika 844: how the pictures and the screen are described. */
  private fun describe() {
    val row = findPreference<androidx.preference.Preference>("pref_nika_describe_how") ?: return
    val ctx = context ?: return
    // On a watch there is only the fast way.
    row.isVisible = !NikaWatch.isWatch()
    row.summary = NikaDescribe.currentName(ctx)
    row.setOnPreferenceClickListener {
      choose()
      true
    }
  }

  /** Nika 846: whether the hidden screen may be opened for a picture. */
  private fun curtain() {
    val row = findPreference<androidx.preference.Preference>("pref_nika_shot_open") ?: return
    val ctx = context ?: return
    row.isVisible = !NikaWatch.isWatch()
    row.summary = NikaCurtain.nameOf(ctx, NikaCurtain.how(ctx))
    row.setOnPreferenceClickListener {
      val act = activity
      if (act != null) {
        val list = NikaCurtain.CHOICES
        AlertDialog.Builder(act)
          .setTitle(R.string.nika_co_title)
          .setSingleChoiceItems(list.map { NikaCurtain.nameOf(act, it) }.toTypedArray(), list.indexOf(NikaCurtain.how(act))) { d, which ->
            NikaCurtain.setHow(act, list[which])
            d.dismiss()
            curtain()
          }
          .setNegativeButton(android.R.string.cancel, null)
          .show()
      }
      true
    }
  }

  private fun choose() {
    val act = activity ?: return
    val list = NikaDescribe.choices(act)
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_dh_title)
      .setSingleChoiceItems(list.map { NikaDescribe.nameOf(act, it) }.toTypedArray(), maxOf(0, list.indexOf(NikaDescribe.how(act)))) { d, which ->
        NikaDescribe.setHow(act, list[which])
        d.dismiss()
        describe()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }
}
