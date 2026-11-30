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
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.SwitchPreferenceCompat
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.nikafocus.NikaDictWords
import com.google.android.accessibility.utils.SharedPreferencesUtils

/** Nika: the words of the voice typing that become signs (comma, period, question mark), and the own list. */
class DictWordsFragment : TalkbackBaseFragment(R.xml.dictation_words_preferences) {
  override fun getTitle(): CharSequence = getText(R.string.nika_dw_title)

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
    val silence = androidx.preference.ListPreference(ctx)
    silence.key = "nika_dict_silence"
    silence.title = getString(R.string.nika_dict_silence_title)
    silence.entries = resources.getStringArray(R.array.nika_dict_silence_entries)
    silence.entryValues = resources.getStringArray(R.array.nika_dict_silence_values)
    silence.isPersistent = false
    silence.value = SharedPreferencesUtils.getSharedPreferences(ctx).getString("nika_dict_silence", "0")
    silence.summary = "%s"
    silence.setOnPreferenceChangeListener { _, value ->
      SharedPreferencesUtils.getSharedPreferences(ctx).edit().putString("nika_dict_silence", value as String).apply()
      true
    }
    group.addPreference(silence)
    switch(group, NikaDictWords.PREF_BUILTIN, true, R.string.nika_dw_builtin)
    switch(group, NikaDictWords.PREF_CAPS, true, R.string.nika_dw_caps)
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)
    val words = Preference(ctx)
    words.setTitle(R.string.nika_dw_words)
    words.isPersistent = false
    val now = prefs.getString(NikaDictWords.PREF_WORDS, "") ?: ""
    words.summary = if (now.isBlank()) getString(R.string.nika_dw_empty) else now.replace("\n", "; ")
    words.setOnPreferenceClickListener {
      val act = activity
      if (act != null) {
        val edit = android.widget.EditText(act)
        edit.setText(prefs.getString(NikaDictWords.PREF_WORDS, "") ?: "")
        edit.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        edit.minLines = 3
        AlertDialog.Builder(act)
          .setTitle(R.string.nika_dw_words)
          .setMessage(R.string.nika_dw_help)
          .setView(edit)
          .setPositiveButton(android.R.string.ok) { _, _ ->
            prefs.edit().putString(NikaDictWords.PREF_WORDS, edit.text.toString()).apply()
            rebuild()
          }
          .setNegativeButton(android.R.string.cancel, null)
          .show()
      }
      true
    }
    group.addPreference(words)
    val list = Preference(ctx)
    list.setTitle(R.string.nika_dw_list)
    list.isPersistent = false
    list.setOnPreferenceClickListener {
      val act = activity
      if (act != null) {
        AlertDialog.Builder(act)
          .setTitle(R.string.nika_dw_list)
          .setMessage(NikaDictWords.builtinText())
          .setPositiveButton(android.R.string.ok, null)
          .show()
      }
      true
    }
    group.addPreference(list)
  }

  private fun switch(group: PreferenceGroup, key: String, default: Boolean, title: Int) {
    val p = SwitchPreferenceCompat(group.context)
    p.key = key
    p.setTitle(title)
    p.setDefaultValue(default)
    p.isIconSpaceReserved = false
    group.addPreference(p)
    p.isChecked = SharedPreferencesUtils.getSharedPreferences(group.context).getBoolean(key, default)
  }
}
