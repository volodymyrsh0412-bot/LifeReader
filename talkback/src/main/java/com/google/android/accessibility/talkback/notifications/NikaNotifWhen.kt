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

package com.google.android.accessibility.talkback.notifications

import android.content.Context
import android.content.SharedPreferences
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Version 167: when the notifications are read: always, only when the screen is on, only when it is off, never.
 * Before, the switch "when the screen is off" was read from the verbosity preset (low and custom: never; high:
 * always), so the switch itself did nothing.
 */
object NikaNotifWhen {
  const val PREF = "nika_notif_when"
  const val ALWAYS = "always"
  const val SCREEN_ON = "on"
  const val SCREEN_OFF = "off"
  const val NEVER = "never"
  private const val OLD_PREF = "pref_screenoff"

  @JvmStatic
  fun mode(prefs: SharedPreferences): String {
    val v = prefs.getString(PREF, null)
    if (v == ALWAYS || v == SCREEN_ON || v == SCREEN_OFF || v == NEVER) return v
    // Before version 167 there was only the switch; it becomes the first choice.
    // Version 178: the notifications are read with the screen off too (as every other screen reader does) until the person chooses otherwise.
    return ALWAYS
  }

  @JvmStatic
  fun mode(context: Context): String = mode(SharedPreferencesUtils.getSharedPreferences(context))

  /** Whether the notifications may pass while the screen is off. */
  @JvmStatic
  fun speakWhenOff(prefs: SharedPreferences): Boolean {
    val m = mode(prefs)
    return m == ALWAYS || m == SCREEN_OFF
  }

  /** Why a notification is not read now (for the diary), or null when it is read. */
  /** Version 173: do not read the notifications during a call (a phone call or a call in a messenger). */
  const val PREF_NO_CALLS = "nika_notif_no_calls"

  private fun inCall(context: Context): Boolean =
    try {
      val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
      val m = am.mode
      m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION ||
        m == android.media.AudioManager.MODE_RINGTONE
    } catch (e: RuntimeException) {
      false
    }

  @JvmStatic
  fun dropReason(context: Context, screenOn: Boolean): String? {
    val m = mode(context)
    val noCalls = SharedPreferencesUtils.getSharedPreferences(context).getBoolean(PREF_NO_CALLS, false)
    return when {
      m == NEVER -> "the setting: never"
      noCalls && inCall(context) -> "a call is going on, the setting: not during calls"
      screenOn && m == SCREEN_OFF -> "the screen is on, the setting: only when the screen is off"
      !screenOn && m == SCREEN_ON -> "the screen is off, the setting: only when the screen is on"
      else -> null
    }
  }
}
