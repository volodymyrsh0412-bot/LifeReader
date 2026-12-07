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
      view?.post { rebuild() }
      true
    }
    group.addPreference(service)

    // Version 142: every service has its own API key; the item is for the chosen service.
    val chosen = prefs.getString(NikaSmartVoice.PREF_PROVIDER, "auto") ?: "auto"
    val old = prefs.getString(NikaSmartVoice.PREF_KEY, "")?.trim().orEmpty()
    if (old.isNotEmpty() && chosen != "auto" && chosen != "none" &&
      prefs.getString(NikaSmartVoice.keyPref(chosen), "").isNullOrBlank()
    ) {
      prefs.edit().putString(NikaSmartVoice.keyPref(chosen), old).remove(NikaSmartVoice.PREF_KEY).apply()
    }
    val names = resources.getStringArray(R.array.nika_smv_provider_entries)
    val idx = NikaSmartVoice.PROVIDERS.indexOf(chosen)
    val name = if (idx >= 0 && idx < names.size) names[idx] else chosen
    if (chosen == "auto" || chosen == "none") {
      val hint = Preference(ctx)
      hint.title = getString(R.string.nika_smv_key_title, "…")
      hint.setSummary(R.string.nika_smv_key_choose)
      hint.isPersistent = false
      hint.isIconSpaceReserved = false
      group.addPreference(hint)
    } else {
      if (chosen == "server") {
        textItem(group, NikaSmartVoice.PREF_SERVER, getString(R.string.nika_smv_server), R.string.nika_smv_server_help, "", false)
      }
      textItem(
        group,
        NikaSmartVoice.keyPref(chosen),
        getString(if (chosen == "server") R.string.nika_smv_token_title else R.string.nika_smv_key_title, name),
        R.string.nika_smv_key_help,
        "",
        true,
      )
    }
    if (chosen != "server") {
      textItem(group, NikaSmartVoice.PREF_MODEL, getString(R.string.nika_smv_model), R.string.nika_smv_model_help, "", false)
    }
    textItem(group, NikaSmartVoice.PREF_FILTER, getString(R.string.nika_smv_filter), R.string.nika_smv_filter_help, "", false)
    textItem(group, NikaSmartVoice.PREF_SEND, getString(R.string.nika_smv_send), R.string.nika_smv_send_help, NikaSmartVoice.DEFAULT_SEND, false)

    // Version 139: check the connection with the chosen service.
    val check = Preference(ctx)
    check.setTitle(R.string.nika_smv_test)
    check.setSummary(R.string.nika_smv_test_summary)
    check.isPersistent = false
    check.isIconSpaceReserved = false
    check.setOnPreferenceClickListener {
      check.setSummary(R.string.nika_smv_test_wait)
      NikaSmartVoice.check(ctx) { r ->
        if (!isAdded) return@check
        check.setSummary(R.string.nika_smv_test_summary)
        val act = activity ?: return@check
        val names = resources.getStringArray(R.array.nika_smv_provider_entries)
        val idx = NikaSmartVoice.PROVIDERS.indexOf(r.provider)
        val name = if (idx >= 0 && idx < names.size) names[idx] else r.provider
        val from =
          when (r.keyFrom) {
            "own" -> getString(R.string.nika_smv_test_key_own)
            "translator" -> getString(R.string.nika_smv_test_key_tr)
            else -> ""
          }
        val msg =
          when {
            r.provider.isEmpty() -> getString(R.string.nika_smv_test_noservice)
            r.keyFrom.isEmpty() -> getString(R.string.nika_smv_test_nokey, name)
            r.ok -> getString(R.string.nika_smv_test_ok, name, r.model, from, r.text)
            else -> getString(R.string.nika_smv_test_fail, name, r.model, from, r.text)
          }
        AlertDialog.Builder(act)
          .setTitle(R.string.nika_smv_test)
          .setMessage(msg)
          .setPositiveButton(android.R.string.ok, null)
          .show()
      }
      true
    }
    group.addPreference(check)
  }

  private fun textItem(group: PreferenceGroup, key: String, title: CharSequence, help: Int, default: String, secret: Boolean) {
    val ctx = group.context
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)
    val p = Preference(ctx)
    p.title = title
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
