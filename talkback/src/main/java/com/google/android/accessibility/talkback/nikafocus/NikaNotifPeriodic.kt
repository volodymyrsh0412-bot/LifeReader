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
package com.google.android.accessibility.talkback.nikafocus

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.notificationlist.NotificationList
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import java.util.Calendar

/**
 * Nika: reads the new notifications of the shade from time to time, except in the quiet hours.
 * The check runs once a minute while the screen reader is on.
 */
object NikaNotifPeriodic {
  const val PREF_ON = "nika_np_on"
  const val PREF_MIN = "nika_np_min"
  const val PREF_TIMES = "nika_np_hours"
  const val PREF_QUIET_ON = "nika_np_quiet_on"
  const val PREF_QUIET_FROM = "nika_np_quiet_from"
  const val PREF_QUIET_TO = "nika_np_quiet_to"
  private val handler = Handler(Looper.getMainLooper())
  private val seen = HashSet<String>()
  private var running = false
  private var lastRun = System.currentTimeMillis()
  private var primed = false
  private val fired = HashSet<String>()

  @JvmStatic
  fun start(context: Context) {
    if (running) return
    running = true
    lastRun = System.currentTimeMillis()
    handler.postDelayed({ tick() }, 60_000L)
  }

  private fun tick() {
    val service = TalkBackService.getInstance()
    if (service == null) {
      running = false
      return
    }
    try {
      check(service)
    } catch (e: RuntimeException) {
      NikaDiag.log("periodic", "failed: $e")
    }
    handler.postDelayed({ tick() }, 60_000L)
  }

  private fun check(service: TalkBackService) {
    val prefs = SharedPreferencesUtils.getSharedPreferences(service)
    checkTimes(service, prefs.getString(PREF_TIMES, "") ?: "")
    if (!prefs.getBoolean(PREF_ON, false)) {
      primed = false
      return
    }
    if (!NotificationList.isAccessGranted(service) || !NotificationList.isConnected) return
    if (!primed) {
      // What is in the shade now was not "new": it is not read at the first check.
      primed = true
      for (item in NotificationList.items(service)) for (e in item.entries) seen.add(e.notification.key + e.notification.postTime)
      lastRun = System.currentTimeMillis()
      return
    }
    val minutes = ((prefs.getString(PREF_MIN, "10") ?: "10").trim().toIntOrNull() ?: 10).coerceIn(1, 1440)
    val now = System.currentTimeMillis()
    if (now - lastRun < minutes * 60_000L) return
    lastRun = now
    if (prefs.getBoolean(PREF_QUIET_ON, false) && inQuiet(prefs.getString(PREF_QUIET_FROM, "22:00"), prefs.getString(PREF_QUIET_TO, "07:00"))) {
      // Not read in the quiet hours, and not read later either.
      for (item in NotificationList.items(service)) for (e in item.entries) seen.add(e.notification.key + e.notification.postTime)
      return
    }
    val pm = service.getSystemService(Context.POWER_SERVICE) as? PowerManager
    if (pm != null && !pm.isInteractive) return
    NikaReadNotifs.readNow(service, seen)
  }

  /** At the hours the person chose (for example 06:00, 12:00, 18:00) everything not read yet is read. */
  private fun checkTimes(service: TalkBackService, raw: String) {
    // The hours are numbers from 0 to 23 separated by commas; a notification is read at the start of each.
    val times = raw.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..23 }.map { it * 60 }.distinct()
    if (times.isEmpty()) return
    if (!NotificationList.isAccessGranted(service) || !NotificationList.isConnected) return
    val c = Calendar.getInstance()
    val day = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
    val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    fired.removeAll { !it.startsWith("$day:") }
    for (t in times) {
      // A tick can be a little late, so the next minutes count too.
      if (now >= t && now < t + 3 && fired.add("$day:$t")) {
        NikaReadNotifs.readNow(service, timedSeen)
        return
      }
    }
  }

  private val timedSeen = HashSet<String>()

  private fun minutesOf(s: String?): Int? {
    val p = (s ?: "").trim().split(":", ".")
    if (p.size != 2) return null
    val h = p[0].trim().toIntOrNull() ?: return null
    val m = p[1].trim().toIntOrNull() ?: return null
    return if (h in 0..23 && m in 0..59) h * 60 + m else null
  }

  private fun inQuiet(from: String?, to: String?): Boolean {
    val a = minutesOf(from) ?: return false
    val b = minutesOf(to) ?: return false
    val c = Calendar.getInstance()
    val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    return if (a <= b) now in a until b else now >= a || now < b
  }
}
