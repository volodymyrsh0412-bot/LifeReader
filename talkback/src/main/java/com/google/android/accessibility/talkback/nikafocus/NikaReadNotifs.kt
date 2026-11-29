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

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.notificationlist.NotificationList
import com.google.android.accessibility.talkback.notificationlist.NotificationListService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika: reads all notifications of the shade, from all apps, one after another. The person chooses
 * what is read (app name, time, text, links, ongoing notifications) and the apps that are skipped.
 * The access to notifications is optional: without it Nika opens the system screen to give it.
 */
object NikaReadNotifs {
  const val VALUE = "nika_read_notifs"
  const val PREF_APP = "nika_nr_app"
  const val PREF_TIME = "nika_nr_time"
  const val PREF_TEXT = "nika_nr_text"
  const val PREF_LINKS = "nika_nr_links"
  const val PREF_ONGOING = "nika_nr_ongoing"
  const val PREF_EXCLUDED = "nika_nr_excluded"
  private val URL = Regex("(https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
  private val handler = Handler(Looper.getMainLooper())

  @JvmStatic fun isAction(value: String?): Boolean = value == VALUE

  private fun prefs(context: Context) = SharedPreferencesUtils.getSharedPreferences(context)

  @JvmStatic
  fun flag(context: Context, key: String, default: Boolean): Boolean =
    try {
      prefs(context).getBoolean(key, default)
    } catch (e: RuntimeException) {
      default
    }

  @JvmStatic
  fun excluded(context: Context): MutableSet<String> =
    try {
      (prefs(context).getString(PREF_EXCLUDED, "") ?: "").split("\n").filter { it.isNotEmpty() }.toMutableSet()
    } catch (e: RuntimeException) {
      mutableSetOf()
    }

  @JvmStatic
  fun saveExcluded(context: Context, set: Set<String>) {
    try {
      prefs(context).edit().putString(PREF_EXCLUDED, set.joinToString("\n")).apply()
    } catch (e: RuntimeException) {
      // skip
    }
  }

  /** Gives the system screen where the person allows notification access. */
  @JvmStatic
  fun openAccessScreen(context: Context) {
    try {
      context.startActivity(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      )
    } catch (e: RuntimeException) {
      NikaDiag.log("readnotifs", "no access screen: $e")
    }
  }

  @JvmStatic
  fun perform(service: TalkBackService): Boolean {
    try {
      if (!NotificationList.isAccessGranted(service)) {
        say(service, service.getString(R.string.nika_nr_noaccess), true)
        openAccessScreen(service)
        return true
      }
      // The list is current only while the listener is connected.
      if (!NotificationList.isEnabled(service)) {
        SharedPreferencesUtils.getSharedPreferences(service)
          .edit()
          .putBoolean(service.getString(R.string.pref_notification_list_key), true)
          .apply()
      }
      if (!NotificationList.isConnected) {
        NotificationListService.rebind(service)
        say(service, service.getString(R.string.nika_nr_wait), true)
        handler.postDelayed({ readNow(service) }, 2500L)
      } else {
        readNow(service)
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("readnotifs", "failed: $e")
    }
    return true
  }

  /** Reads the notifications; with [seenKeys] only the ones that are not in it yet, quietly. */
  @JvmStatic
  fun readNow(service: TalkBackService, seenKeys: MutableSet<String>? = null) {
    try {
      val skip = excluded(service)
      val withApp = flag(service, PREF_APP, true)
      val withTime = flag(service, PREF_TIME, false)
      val withText = flag(service, PREF_TEXT, true)
      val withLinks = flag(service, PREF_LINKS, false)
      val withOngoing = flag(service, PREF_ONGOING, false)
      val lines = ArrayList<String>()
      for (item in NotificationList.items(service)) {
        for (e in item.entries) {
          val n = e.notification
          if (seenKeys != null && !seenKeys.add(n.key + n.postTime)) continue
          if (skip.contains(n.packageName)) continue
          if (!withOngoing && (n.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) continue
          val parts = ArrayList<String>()
          if (withApp) parts.add(e.appName.toString())
          if (withTime) parts.add(e.time.toString())
          e.title?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
          if (withText) e.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
          var line = parts.joinToString(". ")
          if (!withLinks) line = URL.replace(line, service.getString(R.string.nika_nr_word_link))
          line = com.google.android.accessibility.talkback.notifications.NikaNotifFilters.clean(service, line, null)
          if (line.isNotBlank()) lines.add(line)
        }
      }
      if (lines.isEmpty()) {
        if (seenKeys == null) say(service, service.getString(R.string.nika_nr_none), true)
        return
      }
      if (seenKeys == null) say(service, service.getString(R.string.nika_nr_count, lines.size), true)
      for (l in lines) say(service, l, false)
    } catch (e: RuntimeException) {
      NikaDiag.log("readnotifs", "read failed: $e")
    }
  }

  private fun say(service: TalkBackService, text: String, flush: Boolean) {
    if (com.google.android.accessibility.talkback.macros.NikaSideVoice.speak(service, com.google.android.accessibility.talkback.macros.NikaSideVoice.NOTIF, text, flush)) return
    service.speechController.speak(
      text,
      if (flush) SpeechController.QUEUE_MODE_FLUSH_ALL else SpeechController.QUEUE_MODE_QUEUE,
      FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
      null,
      Performance.EVENT_ID_UNTRACKED,
    )
  }
}
