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

package com.google.android.accessibility.talkback.gesture

import android.content.SharedPreferences
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika: actions when headphones or a Bluetooth speaker or headset are connected or disconnected.
 * Android reports the devices that are already there when the callback is registered; those are
 * remembered and not treated as a new connection.
 */
class NikaAudioDevices private constructor(private val service: TalkBackService) {

  private val handler = Handler(Looper.getMainLooper())
  private val audio = service.getSystemService(AudioManager::class.java)
  private var started = false
  private var registered = false
  private var ignoreUntil = 0L
  private val lastFired = HashMap<String, Long>()

  private val prefListener =
    SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
      if (key != null && key.startsWith("nika_audio_")) handler.post { update() }
    }

  private val callback =
    object : AudioDeviceCallback() {
      override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) {
        if (SystemClock.elapsedRealtime() < ignoreUntil) return
        val dev = added?.firstOrNull { isListening(it) } ?: return
        fire(CONNECTED, dev, connected = true)
      }

      override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) {
        val dev = removed?.firstOrNull { isListening(it) } ?: return
        fire(DISCONNECTED, dev, connected = false)
      }
    }

  private fun prefs(): SharedPreferences = SharedPreferencesUtils.getSharedPreferences(service)

  /** Only output devices a person listens with: headphones, headsets and Bluetooth audio. */
  private fun isListening(d: AudioDeviceInfo): Boolean {
    if (!d.isSink) return false
    return when (d.type) {
      AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
      AudioDeviceInfo.TYPE_WIRED_HEADSET,
      AudioDeviceInfo.TYPE_USB_HEADSET,
      AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
      AudioDeviceInfo.TYPE_HEARING_AID,
      TYPE_BLE_HEADSET,
      TYPE_BLE_SPEAKER -> true
      else -> false
    }
  }

  private fun action(key: String): String? {
    NikaAppGestures.appValue(service, key)?.let { return it }
    val value = prefs().getString(key, null)
    if (value.isNullOrEmpty() || value == service.getString(R.string.shortcut_value_unassigned)) {
      return null
    }
    return value
  }

  private fun needed(): Boolean =
    prefs().getBoolean(ANNOUNCE, false) || action(CONNECTED) != null || action(DISCONNECTED) != null

  fun start() {
    if (started) return
    started = true
    prefs().registerOnSharedPreferenceChangeListener(prefListener)
    update()
  }

  fun stop() {
    if (!started) return
    started = false
    prefs().unregisterOnSharedPreferenceChangeListener(prefListener)
    unregister()
  }

  private fun update() {
    if (started && needed()) register() else unregister()
  }

  private fun register() {
    if (registered || audio == null) return
    // The callback first lists the devices that are already connected: not a new connection.
    ignoreUntil = SystemClock.elapsedRealtime() + 1500
    try {
      audio.registerAudioDeviceCallback(callback, handler)
      registered = true
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun unregister() {
    if (!registered || audio == null) return
    try {
      audio.unregisterAudioDeviceCallback(callback)
    } catch (e: RuntimeException) {
      // skip
    }
    registered = false
  }

  private fun fire(key: String, dev: AudioDeviceInfo, connected: Boolean) {
    // One Bluetooth device often appears as several outputs at once: act only once.
    val now = SystemClock.elapsedRealtime()
    if (now - (lastFired[key] ?: 0L) < 3000) return
    lastFired[key] = now
    val name = dev.productName?.toString()?.trim().orEmpty()
    if (prefs().getBoolean(ANNOUNCE, false)) {
      val text =
        service.getString(
          if (connected) R.string.nika_v186_audio_said_on else R.string.nika_v186_audio_said_off,
          name.ifEmpty { service.getString(R.string.nika_v186_audio_unnamed) },
        )
      say(text)
    }
    val value = action(key) ?: return
    // Let Android finish moving the sound to the new device first.
    handler.postDelayed(
      {
        try {
          service.performNikaKeyAction(value)
        } catch (e: RuntimeException) {
          // skip
        }
      },
      1200,
    )
  }

  private fun say(text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_QUEUE,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  companion object {
    const val CONNECTED = "nika_audio_connected"
    const val DISCONNECTED = "nika_audio_disconnected"
    const val ANNOUNCE = "nika_audio_announce"

    // AudioDeviceInfo.TYPE_BLE_HEADSET and TYPE_BLE_SPEAKER (Android 12), written out so that the
    // check also compiles against older constants.
    private const val TYPE_BLE_HEADSET = 26
    private const val TYPE_BLE_SPEAKER = 27

    @Volatile private var instance: NikaAudioDevices? = null

    @JvmStatic
    @Synchronized
    fun get(service: TalkBackService): NikaAudioDevices {
      val current = instance
      if (current != null && current.service === service) return current
      current?.stop()
      val created = NikaAudioDevices(service)
      instance = created
      return created
    }
  }
}
