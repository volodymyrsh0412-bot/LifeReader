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
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.translate.NikaMlTranslate
import com.google.android.accessibility.utils.SharedPreferencesUtils
import java.util.Locale

/** Nika (version 144): the language packs of the fast translation without the internet. */
class NikaMlPacksFragment : TalkbackBaseFragment(R.xml.nika_ml_packs_preferences) {
  private val main = Handler(Looper.getMainLooper())
  private var have: Set<String> = emptySet()

  override fun getTitle(): CharSequence = getText(R.string.nika_ml_title)

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    refresh()
  }

  override fun onResume() {
    super.onResume()
    refresh()
  }

  private fun target(): String {
    val ctx = context ?: return "uk"
    for (p in listOf(PreferenceManager.getDefaultSharedPreferences(ctx), SharedPreferencesUtils.getSharedPreferences(ctx))) {
      val v = try { p.getString("nika_tr_lang", null) } catch (e: ClassCastException) { null }
      if (!v.isNullOrBlank()) return v
    }
    return "uk"
  }

  private fun name(code: String): String {
    val n = Locale(code).getDisplayLanguage(Locale.getDefault())
    return (if (n.isNullOrEmpty()) code else n.replaceFirstChar { it.titlecase(Locale.getDefault()) }) + " (" + code + ")"
  }

  private fun refresh() {
    Thread {
      val got = NikaMlTranslate.downloaded()
      main.post {
        have = got
        rebuild()
      }
    }.start()
  }

  private fun say(text: String) {
    val ctx = context ?: return
    Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
  }

  private fun item(group: PreferenceGroup, title: String, summary: String?, click: () -> Unit) {
    val p = Preference(group.context)
    p.title = title
    if (summary != null) p.summary = summary
    p.isPersistent = false
    p.isIconSpaceReserved = false
    p.setOnPreferenceClickListener {
      click()
      true
    }
    group.addPreference(p)
  }

  private fun download(code: String) {
    say(getString(R.string.nika_ml_downloading, name(code)))
    NikaMlTranslate.download(code) { ok, err ->
      if (!isAdded) return@download
      say(if (ok) getString(R.string.nika_ml_done, name(code)) else getString(R.string.nika_ml_fail, name(code), err ?: ""))
      refresh()
    }
  }

  private fun rebuild() {
    val ctx = context ?: return
    val group: PreferenceGroup = preferenceScreen ?: return
    group.removeAll()
    item(group, getString(R.string.nika_ml_about), null) {}
    val t = NikaMlTranslate.code(target()) ?: target()
    val tState = if (t in have) getString(R.string.nika_ml_have) else getString(R.string.nika_ml_missing)
    item(group, getString(R.string.nika_ml_target, name(t)), tState) { if (t !in have) download(t) }
    item(group, getString(R.string.nika_ml_common), getString(R.string.nika_ml_common_summary)) {
      for (c in linkedSetOf("en", "ru", "uk", t)) if (c !in have && NikaMlTranslate.code(c) != null) download(c)
    }
    item(group, getString(R.string.nika_ml_more), null) {
      val all = NikaMlTranslate.all().filter { it !in have }
      AlertDialog.Builder(ctx)
        .setTitle(R.string.nika_ml_more)
        .setItems(all.map { name(it) }.toTypedArray()) { _, w -> download(all[w]) }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
    }
    val list = have.sorted()
    item(
      group,
      getString(R.string.nika_ml_delete),
      if (list.isEmpty()) getString(R.string.nika_ml_none) else list.joinToString(", ") { name(it) },
    ) {
      if (list.isEmpty()) return@item
      AlertDialog.Builder(ctx)
        .setTitle(R.string.nika_ml_delete)
        .setItems(list.map { name(it) }.toTypedArray()) { _, w ->
          NikaMlTranslate.delete(list[w]) { ok ->
            if (isAdded) {
              say(getString(if (ok) R.string.nika_ml_deleted else R.string.nika_ml_delete_fail, name(list[w])))
              refresh()
            }
          }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
    }
  }
}
