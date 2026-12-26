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
import com.google.android.accessibility.talkback.ask.NikaAiKeys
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
    // Nika 843: the services with keys are in "AI keys"; here is only whether AI is used, and the own server.
    val all = resources.getStringArray(R.array.nika_smv_provider_entries)
    service.entries = arrayOf(getString(R.string.nika_ak_by_keys), all[NikaSmartVoice.PROVIDERS.indexOf("none")], all[NikaSmartVoice.PROVIDERS.indexOf("server")])
    service.entryValues = arrayOf("auto", "none", "server")
    service.isPersistent = false
    service.isIconSpaceReserved = false
    service.value = (prefs.getString(NikaSmartVoice.PREF_PROVIDER, "auto") ?: "auto").takeIf { it == "none" || it == "server" } ?: "auto"
    service.summary = "%s"
    service.setOnPreferenceChangeListener { _, value ->
      prefs.edit().putString(NikaSmartVoice.PREF_PROVIDER, value as String).apply()
      view?.post { rebuild() }
      true
    }
    group.addPreference(service)

    // Version 142: every service has its own API key; the item is for the chosen service.
    val first = NikaAiKeys.order(ctx, NikaAiKeys.SMART).firstOrNull()
    val chosen = service.value.let { if (it == "auto") first ?: "auto" else it }
    if (service.value == "server") {
      textItem(group, NikaSmartVoice.PREF_SERVER, getString(R.string.nika_smv_server), R.string.nika_smv_server_help, "", false)
      textItem(group, NikaSmartVoice.keyPref("server"), getString(R.string.nika_smv_token_title), R.string.nika_smv_server_help, "", true)
    } else {
      val keys = Preference(ctx)
      keys.title = getString(R.string.nika_ak_title)
      keys.summary = NikaAiKeysFragment.useSummary(ctx, NikaAiKeys.SMART)
      keys.isPersistent = false
      keys.isIconSpaceReserved = false
      keys.setOnPreferenceClickListener {
        NikaAiKeysFragment.open(ctx)
        true
      }
      group.addPreference(keys)
    }
    if (chosen != "server") {
      // Version 169: a list of models of the chosen service, and "Own name…".
      val models = MODEL_CHOICES[chosen]
      if (models != null) modelItem(group, models)
      else textItem(group, NikaSmartVoice.PREF_MODEL, getString(R.string.nika_smv_model), R.string.nika_smv_model_help, "", false)
    }
    textItem(group, NikaSmartVoice.PREF_FILTER, getString(R.string.nika_smv_filter), R.string.nika_smv_filter_help, "", false)
    textItem(group, NikaSmartVoice.PREF_SEND, getString(R.string.nika_smv_send), R.string.nika_smv_send_help, NikaSmartVoice.DEFAULT_SEND, false)

    // Version 838: with the action on holding a key, the listening lasts while the key is held.
    val hold = androidx.preference.SwitchPreferenceCompat(ctx)
    hold.key = NikaSmartVoice.PREF_HOLD
    hold.setTitle(R.string.nika_smv_hold_title)
    hold.setSummary(R.string.nika_smv_hold_summary)
    hold.isPersistent = false
    hold.isIconSpaceReserved = false
    hold.isChecked = prefs.getBoolean(NikaSmartVoice.PREF_HOLD, false)
    hold.setOnPreferenceChangeListener { _, value ->
      prefs.edit().putBoolean(NikaSmartVoice.PREF_HOLD, value as Boolean).apply()
      true
    }
    group.addPreference(hold)

    // Version 139: check the connection with the chosen service.
    val check = Preference(ctx)
    check.setTitle(R.string.nika_smv_test)
    check.setSummary(R.string.nika_smv_test_summary)
    check.isPersistent = false
    check.isIconSpaceReserved = false
    check.setOnPreferenceClickListener {
      check.setSummary(R.string.nika_smv_test_wait)
      NikaSmartVoice.check(ctx) { all ->
        if (!isAdded) return@check
        check.setSummary(R.string.nika_smv_test_summary)
        val act = activity ?: return@check
        val names = resources.getStringArray(R.array.nika_smv_provider_entries)
        // Nika 845: the services of "AI keys" one after another, each with its own answer.
        val msg =
          all.joinToString("\n\n") { r ->
            val idx = NikaSmartVoice.PROVIDERS.indexOf(r.provider)
            val name = if (idx >= 0 && idx < names.size) names[idx] else r.provider
            val from =
              when (r.keyFrom) {
                "own" -> getString(R.string.nika_ak_title)
                "translator" -> getString(R.string.nika_smv_test_key_tr)
                else -> ""
              }
            when {
              r.provider.isEmpty() -> getString(R.string.nika_ak_need)
              r.keyFrom.isEmpty() -> getString(R.string.nika_smv_test_nokey, name)
              r.ok -> getString(R.string.nika_smv_test_ok, name, r.model, from, r.text)
              else -> getString(R.string.nika_smv_test_fail, name, r.model, from, r.text)
            }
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

  /** Version 169: the model: the usual one of the service, one from the list, or an own name. */
  private fun modelItem(group: PreferenceGroup, models: List<String>) {
    val ctx = group.context
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)
    val cur = prefs.getString(NikaSmartVoice.PREF_MODEL, "")?.trim().orEmpty()
    val p = Preference(ctx)
    p.title = getString(R.string.nika_smv_model)
    p.summary = if (cur.isEmpty()) getString(R.string.nika_v169_model_default) else cur
    p.isPersistent = false
    p.isIconSpaceReserved = false
    p.setOnPreferenceClickListener {
      val act = activity
      if (act != null) {
        val names = ArrayList<String>()
        names.add(getString(R.string.nika_v169_model_default))
        names.addAll(models)
        names.add(getString(R.string.nika_v169_model_own))
        val checked =
          when {
            cur.isEmpty() -> 0
            models.contains(cur) -> models.indexOf(cur) + 1
            else -> names.size - 1
          }
        AlertDialog.Builder(act)
          .setTitle(R.string.nika_smv_model)
          .setSingleChoiceItems(names.toTypedArray(), checked) { d, w ->
            d.dismiss()
            when {
              w == 0 -> {
                prefs.edit().remove(NikaSmartVoice.PREF_MODEL).apply()
                rebuild()
              }
              w <= models.size -> {
                prefs.edit().putString(NikaSmartVoice.PREF_MODEL, models[w - 1]).apply()
                rebuild()
              }
              else -> {
                val edit = EditText(act)
                edit.setText(cur)
                edit.inputType = InputType.TYPE_CLASS_TEXT
                edit.hint = getString(R.string.nika_v169_model_hint, models.firstOrNull() ?: "")
                edit.contentDescription = edit.hint
                AlertDialog.Builder(act)
                  .setTitle(R.string.nika_v169_model_own)
                  .setView(edit)
                  .setPositiveButton(android.R.string.ok) { _, _ ->
                    val v = edit.text.toString().trim()
                    if (v.isEmpty()) prefs.edit().remove(NikaSmartVoice.PREF_MODEL).apply()
                    else prefs.edit().putString(NikaSmartVoice.PREF_MODEL, v).apply()
                    rebuild()
                  }
                  .setNegativeButton(android.R.string.cancel, null)
                  .show()
              }
            }
          }
          .setNegativeButton(android.R.string.cancel, null)
          .show()
      }
      true
    }
    group.addPreference(p)
  }

  private companion object {
    /** The models of the services (the usual model of the service is the first item of the list, "empty"). */
    val MODEL_CHOICES: Map<String, List<String>> =
      mapOf(
        "gemini" to listOf("gemini-3.8-flash", "gemini-3.7-flash", "gemini-3.6-flash", "gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-2.5-flash"),
        "openai" to listOf("gpt-6-luna", "gpt-6.1-terra", "gpt-5.6-luna", "gpt-5.4-mini"),
        "claude" to listOf("claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5"),
      )
  }
}
