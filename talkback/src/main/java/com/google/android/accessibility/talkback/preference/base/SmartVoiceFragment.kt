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
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.nikafocus.NikaSmartVoice
import com.google.android.accessibility.utils.SharedPreferencesUtils

/** Nika (version 137): the settings of the smart voice typing: the AI service, the own token, the model, the words. */
class SmartVoiceFragment : TalkbackBaseFragment(R.xml.smart_voice_preferences) {
  override fun getTitle(): CharSequence = getText(R.string.nika_smv_title)

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    rebuild()
  }

  override fun onResume() {
    super.onResume()
    rebuild()
  }

  private fun rebuild() {
    val ctx = context ?: return
    val group: PreferenceGroup = preferenceScreen ?: return
    group.removeAll()
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)

    val service = ListPreference(ctx)
    service.key = NikaSmartVoice.PREF_PROVIDER
    service.title = getString(R.string.nika_smv_provider)
    service.entries = resources.getStringArray(R.array.nika_smv_provider_entries)
    service.entryValues = NikaSmartVoice.PROVIDERS.toTypedArray()
    service.isPersistent = false
    service.isIconSpaceReserved = false
    service.value = prefs.getString(NikaSmartVoice.PREF_PROVIDER, "auto") ?: "auto"
    service.summary = "%s"
    service.setOnPreferenceChangeListener { _, value ->
      prefs.edit().putString(NikaSmartVoice.PREF_PROVIDER, value as String).apply()
      true
    }
    group.addPreference(service)

    textItem(group, NikaSmartVoice.PREF_KEY, R.string.nika_smv_key, R.string.nika_smv_key_help, "", true)
    textItem(group, NikaSmartVoice.PREF_MODEL, R.string.nika_smv_model, R.string.nika_smv_model_help, "", false)
    textItem(group, NikaSmartVoice.PREF_FILTER, R.string.nika_smv_filter, R.string.nika_smv_filter_help, "", false)
    textItem(group, NikaSmartVoice.PREF_SEND, R.string.nika_smv_send, R.string.nika_smv_send_help, NikaSmartVoice.DEFAULT_SEND, false)
  }

  private fun textItem(group: PreferenceGroup, key: String, title: Int, help: Int, default: String, secret: Boolean) {
    val ctx = group.context
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)
    val p = Preference(ctx)
    p.setTitle(title)
    p.isPersistent = false
    p.isIconSpaceReserved = false
    val now = prefs.getString(key, default) ?: default
    p.summary =
      when {
        now.isBlank() -> getString(R.string.nika_smv_empty)
        secret -> getString(R.string.nika_smv_key_set)
        else -> now.replace("\n", "; ")
      }
    p.setOnPreferenceClickListener {
      val act = activity
      if (act != null) {
        val edit = EditText(act)
        edit.setText(prefs.getString(key, default) ?: default)
        edit.inputType =
          if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
          else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        if (!secret) edit.minLines = 2
        AlertDialog.Builder(act)
          .setTitle(title)
          .setMessage(help)
          .setView(edit)
          .setPositiveButton(android.R.string.ok) { _, _ ->
            prefs.edit().putString(key, edit.text.toString().trim()).apply()
            rebuild()
          }
          .setNegativeButton(android.R.string.cancel, null)
          .show()
      }
      true
    }
    group.addPreference(p)
  }
}
