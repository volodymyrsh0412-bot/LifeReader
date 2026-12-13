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
import com.google.android.accessibility.talkback.nikafocus.NikaNotifPeriodic
import com.google.android.accessibility.talkback.nikafocus.NikaReadNotifs
import com.google.android.accessibility.talkback.notifications.NikaNotifFilters
import com.google.android.accessibility.talkback.notificationlist.NotificationList
import com.google.android.accessibility.utils.SharedPreferencesUtils

/** Nika: settings of the action "read the notifications". */
class ReadNotifsFragment : TalkbackBaseFragment(R.xml.read_notifs_preferences) {
  override fun getTitle(): CharSequence = getText(R.string.nika_nr_title)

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
    // Version 164: all about notifications in one place: the speech of new notifications (also with the screen off)
    // is here too, not only in «Деталізація».
    header(group, R.string.nika_v164_new_head)
    switch(group, getString(R.string.pref_speak_notifications_key), resources.getBoolean(R.bool.pref_speak_notifications_default),
      R.string.title_pref_speak_notifications)
    whenRow(group)
    // Version 174: no other voice while the screen is off.
    switch(group, com.google.android.accessibility.talkback.notifications.NikaNotifWhen.PREF_NO_CALLS, false, R.string.nika_v173_no_calls_title)
    switch(group, com.google.android.accessibility.utils.NikaTtsWatch.PREF_NO_OTHER, false, R.string.nika_v174_no_other)
    val how = Preference(ctx)
    how.title = getString(R.string.nika_v164_new_how)
    how.summary = getString(R.string.nika_v164_new_how_summary)
    how.isPersistent = false
    how.fragment = NotificationAnnounceFragment::class.java.name
    group.addPreference(how)
    header(group, R.string.nika_v164_all_head)
    val access = Preference(ctx)
    access.title = getString(R.string.nika_nr_access)
    access.summary =
      getString(if (NotificationList.isAccessGranted(ctx)) R.string.nika_nr_access_on else R.string.nika_nr_access_off)
    access.isPersistent = false
    access.setOnPreferenceClickListener {
      NikaReadNotifs.openAccessScreen(ctx)
      true
    }
    group.addPreference(access)
    switch(group, NikaReadNotifs.PREF_APP, true, R.string.nika_nr_app)
    switch(group, NikaReadNotifs.PREF_TIME, false, R.string.nika_nr_time)
    switch(group, NikaReadNotifs.PREF_TEXT, true, R.string.nika_nr_text)
    switch(group, NikaReadNotifs.PREF_LINKS, false, R.string.nika_nr_links)
    switch(group, NikaReadNotifs.PREF_ONGOING, false, R.string.nika_nr_ongoing)
    val skip = NikaReadNotifs.excluded(ctx)
    val apps = Preference(ctx)
    apps.title = getString(R.string.nika_nr_apps)
    apps.summary = getString(R.string.nika_nr_apps_count, skip.size)
    apps.isPersistent = false
    apps.setOnPreferenceClickListener {
      chooseApps()
      true
    }
    group.addPreference(apps)
    header(group, R.string.nika_nf_head)
    textRow(group, NikaNotifFilters.PREF_DICT, "", R.string.nika_nf_dict, true)
    textRow(group, NikaNotifFilters.PREF_BLOCK, "", R.string.nika_nf_block, true)
    textRow(group, NikaNotifFilters.PREF_ALLOW, "", R.string.nika_nf_allow, true)
    switch(group, NikaNotifFilters.PREF_NO_LINKS, false, R.string.nika_nf_nolinks)
    switch(group, NikaNotifFilters.PREF_NO_REPEAT, false, R.string.nika_nf_norepeat)
    header(group, R.string.nika_np_head)
    hoursRow(group)
    switch(group, NikaNotifPeriodic.PREF_ON, false, R.string.nika_np_on)
    textRow(group, NikaNotifPeriodic.PREF_MIN, "10", R.string.nika_np_min, false)
    switch(group, NikaNotifPeriodic.PREF_QUIET_ON, false, R.string.nika_np_quiet_on)
    textRow(group, NikaNotifPeriodic.PREF_QUIET_FROM, "22:00", R.string.nika_np_quiet_from, false)
    textRow(group, NikaNotifPeriodic.PREF_QUIET_TO, "07:00", R.string.nika_np_quiet_to, false)
  }

  /** The hours of the day (0-23) at which everything not read yet is read. */
  private fun hoursRow(group: PreferenceGroup) {
    val ctx = group.context
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)
    val chosen = (prefs.getString(NikaNotifPeriodic.PREF_TIMES, "") ?: "").split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..23 }.toSortedSet()
    val p = Preference(ctx)
    p.setTitle(R.string.nika_np_times)
    p.isPersistent = false
    p.summary = if (chosen.isEmpty()) getString(R.string.nika_nf_empty) else chosen.joinToString(", ") { "%02d:00".format(it) }
    p.setOnPreferenceClickListener {
      val act = activity
      if (act != null) {
        val labels = Array(24) { "%02d:00".format(it) }
        val checked = BooleanArray(24) { chosen.contains(it) }
        AlertDialog.Builder(act)
          .setTitle(R.string.nika_np_times)
          .setMultiChoiceItems(labels, checked) { _, which, on -> checked[which] = on }
          .setPositiveButton(android.R.string.ok) { _, _ ->
            val result = (0..23).filter { checked[it] }.joinToString(",")
            prefs.edit().putString(NikaNotifPeriodic.PREF_TIMES, result).apply()
            rebuild()
          }
          .setNegativeButton(android.R.string.cancel, null)
          .show()
      }
      true
    }
    group.addPreference(p)
  }

  private fun header(group: PreferenceGroup, title: Int) {
    val h = NikaHeadingPreference(group.context)
    h.setTitle(title)
    h.isSelectable = false
    h.isPersistent = false
    group.addPreference(h)
  }

  /** A row with a text; a click opens a window to change it. */
  private fun textRow(group: PreferenceGroup, key: String, default: String, title: Int, multiline: Boolean) {
    val ctx = group.context
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)
    val p = Preference(ctx)
    p.setTitle(title)
    p.isPersistent = false
    val now = prefs.getString(key, default) ?: default
    p.summary = if (now.isBlank()) getString(R.string.nika_nf_empty) else now.replace("\n", "; ")
    p.setOnPreferenceClickListener {
      val act = activity
      if (act != null) {
        val edit = android.widget.EditText(act)
        edit.setText(prefs.getString(key, default) ?: default)
        if (multiline) {
          edit.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
          edit.minLines = 3
        }
        AlertDialog.Builder(act)
          .setTitle(title)
          .setView(edit)
          .setPositiveButton(android.R.string.ok) { _, _ ->
            prefs.edit().putString(key, edit.text.toString()).apply()
            rebuild()
          }
          .setNegativeButton(android.R.string.cancel, null)
          .show()
      }
      true
    }
    group.addPreference(p)
  }

  /** Version 167: when to read notifications (always / screen on / screen off / never). */
  private fun whenRow(group: PreferenceGroup) {
    val ctx = group.context
    val prefs = SharedPreferencesUtils.getSharedPreferences(ctx)
    val names = resources.getStringArray(R.array.nika_v167_when_entries)
    val values = resources.getStringArray(R.array.nika_v167_when_values)
    val p = Preference(ctx)
    p.setTitle(R.string.nika_v167_when_title)
    p.isPersistent = false
    p.isIconSpaceReserved = false
    val now = values.indexOf(com.google.android.accessibility.talkback.notifications.NikaNotifWhen.mode(prefs))
    p.summary = if (now >= 0) names[now] else ""
    p.setOnPreferenceClickListener {
      val act = activity
      if (act != null) {
        AlertDialog.Builder(act)
          .setTitle(R.string.nika_v167_when_title)
          .setSingleChoiceItems(names, now) { d, w ->
            prefs.edit().putString(com.google.android.accessibility.talkback.notifications.NikaNotifWhen.PREF, values[w]).apply()
            d.dismiss()
            rebuild()
          }
          .setNegativeButton(android.R.string.cancel, null)
          .show()
      }
      true
    }
    group.addPreference(p)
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

  /** The apps that have notifications now, to be switched off or on. */
  private fun chooseApps() {
    val act = activity ?: return
    val ctx = context ?: return
    val skip = NikaReadNotifs.excluded(ctx)
    val seen = LinkedHashMap<String, String>()
    for (item in NotificationList.items(ctx)) {
      for (e in item.entries) seen[e.notification.packageName] = e.appName.toString()
    }
    for (p in skip) if (!seen.containsKey(p)) seen[p] = p
    if (seen.isEmpty()) {
      android.widget.Toast.makeText(ctx, R.string.nika_nr_none, android.widget.Toast.LENGTH_SHORT).show()
      return
    }
    val pkgs = seen.keys.toList()
    val names = pkgs.map { seen[it] ?: it }.toTypedArray()
    val checked = BooleanArray(pkgs.size) { skip.contains(pkgs[it]) }
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_nr_apps)
      .setMultiChoiceItems(names, checked) { _, which, on -> checked[which] = on }
      .setPositiveButton(android.R.string.ok) { _, _ ->
        val result = HashSet<String>()
        for (i in pkgs.indices) if (checked[i]) result.add(pkgs[i])
        NikaReadNotifs.saveExcluded(ctx, result)
        rebuild()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }
}
