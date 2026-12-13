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
package com.google.android.accessibility.utils

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.google.android.accessibility.utils.monitor.RecentUserInput

/**
 * Nika, version 175: the screen reader is silent while a call of a messenger (WhatsApp, Viber, Telegram...) is going on,
 * so that it does not speak into the ear. It does not depend on the proximity sensor: the call is known by the audio mode
 * of the phone. What the person does (a touch, a gesture, a key) is still answered.
 * Two switches: [PREF_MUTE] and [PREF_EAR_ONLY] (silent only while the sound goes to the earpiece).
 */
object NikaCallMute {
  const val PREF_MUTE = "nika_v175_call_mute"
  const val PREF_EAR_ONLY = "nika_v175_call_ear_only"

  @Volatile private var appContext: Context? = null
  @Volatile private var touching = false
  @Volatile private var touchEndAt = 0L
  private var cachedAt = 0L
  private var cachedActive = false
  private var lastLogged = false

  // Outputs other than the earpiece: a headset, headphones, Bluetooth, USB, a hearing aid.
  private val OTHER_OUTPUTS =
    setOf(
      AudioDeviceInfo.TYPE_WIRED_HEADSET,
      AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
      AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
      AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
      AudioDeviceInfo.TYPE_USB_HEADSET,
      AudioDeviceInfo.TYPE_HEARING_AID,
    )

  /** Called for every accessibility event (TalkBackService): remembers the context and whether a finger is on the screen. */
  @JvmStatic
  fun onEvent(context: Context, event: AccessibilityEvent) {
    if (appContext == null) appContext = context.applicationContext
    when (event.eventType) {
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_START -> touching = true
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_END -> {
        touching = false
        touchEndAt = SystemClock.uptimeMillis()
      }
    }
  }

  private fun inCall(audio: AudioManager): Boolean {
    val m = audio.mode
    return m == AudioManager.MODE_IN_COMMUNICATION || m == AudioManager.MODE_IN_CALL
  }

  private fun earpiece(audio: AudioManager): Boolean {
    try {
      if (audio.isSpeakerphoneOn) return false
      for (d in audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
        if (OTHER_OUTPUTS.contains(d.type)) return false
      }
    } catch (e: RuntimeException) {
      return true
    }
    return true
  }

  /** The switch is on and the call is going on (and, if asked, the sound goes to the earpiece). */
  @JvmStatic
  fun active(context: Context): Boolean {
    try {
      val prefs = SharedPreferencesUtils.getSharedPreferences(context)
      if (!prefs.getBoolean(PREF_MUTE, false)) return false
      val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
      if (!inCall(audio)) return false
      return !prefs.getBoolean(PREF_EAR_ONLY, false) || earpiece(audio)
    } catch (e: RuntimeException) {
      return false
    }
  }

  /** The speech is held back now: [active] and nothing was done by the person just now. */
  @JvmStatic
  fun isOn(): Boolean {
    val context = appContext ?: return false
    val now = SystemClock.uptimeMillis()
    if (now - cachedAt > 700L) {
      cachedAt = now
      cachedActive = active(context)
      if (cachedActive != lastLogged) {
        lastLogged = cachedActive
        NikaDiag.log("call", if (cachedActive) "a call is going on: the speech is held back" else "the call is over or not in the earpiece: the speech is back")
      }
    }
    if (!cachedActive) return false
    if (touching || now - touchEndAt < 2000L || RecentUserInput.isRecent()) return false
    return true
  }
}
