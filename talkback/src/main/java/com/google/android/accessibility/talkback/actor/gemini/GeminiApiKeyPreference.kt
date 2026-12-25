/*
 * Copyright 2026 Backtalk contributors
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

package com.google.android.accessibility.talkback.actor.gemini

import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.accessibility.talkback.BuildConfig
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.utils.SharedPreferencesUtils

/** The "Gemini API key" preference in Automatic descriptions settings. */
object GeminiApiKeyPreference {

  /** Sets up the preference, if the [fragment] has it. */
  @JvmStatic
  fun setUp(fragment: PreferenceFragmentCompat) {
    val preference = fragment.findPreference<Preference>(GeminiApiKey.PREF_KEY) ?: return
    updateSummary(preference)
    preference.setOnPreferenceClickListener {
      // Nika 843: the keys are in one place, "AI keys".
      com.google.android.accessibility.talkback.preference.base.NikaAiKeysFragment.open(fragment.requireContext(), "gemini")
      true
    }
  }

  /** Shows whether the key is used, after the other AI service is set up or cleared. */
  fun refresh(fragment: PreferenceFragmentCompat) {
    fragment.findPreference<Preference>(GeminiApiKey.PREF_KEY)?.let(::updateSummary)
  }

  private fun updateSummary(preference: Preference) {
    val prefs = SharedPreferencesUtils.getSharedPreferences(preference.context)
    preference.setSummary(
      when {
        AiService.isSetUp(prefs) -> R.string.summary_pref_gemini_api_key_other_service
        GeminiApiKey.userKey(prefs).isNotEmpty() -> R.string.summary_pref_gemini_api_key_set
        BuildConfig.GEMINI_API_KEY.isNotBlank() -> R.string.summary_pref_gemini_api_key_built_in
        else -> R.string.summary_pref_gemini_api_key_not_set
      }
    )
  }
}
