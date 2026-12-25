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

import com.google.android.accessibility.talkback.R

/** Nika: the submenu with the settings that are used rarely (they are not in the main menu). */
class NikaMoreFragment : NikaKeysBaseFragment(R.xml.nika_more_preferences) {
  override val collapseSections: Boolean = true

  override fun getTitle(): CharSequence = getText(R.string.nika_more_title)

  /** Nika 839: "Send the keys to the watch". On the watch itself it is not shown. */
  override fun onCreatePreferences(savedInstanceState: android.os.Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    val keys = findPreference<androidx.preference.Preference>("pref_nika_watch_keys") ?: return
    keys.isVisible = !com.google.android.accessibility.talkback.watch.NikaWatch.isWatch()
    keys.setOnPreferenceClickListener {
      val app = requireContext().applicationContext
      com.google.android.accessibility.talkback.watch.NikaLink.sendKeys(app) { text ->
        android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show()
      }
      true
    }
  }
}
