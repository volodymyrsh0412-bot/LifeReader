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
package com.google.android.accessibility.talkback.nikatr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika 820: while the screen is off and some app plays sound (a book reader such as Paperback, a player, an audio
 * book), Nika keeps the phone awake, so the system does not freeze the app that reads. When the sound stops, Nika lets
 * the phone sleep a minute later, so the battery is not spent for nothing. While the screen is off, the diary gets a
 * line every minute: who plays sound, whether the phone is in deep sleep, whether Nika keeps it awake.
 * Switch: Settings, Sound and vibration, "Do not let the phone sleep while sound plays" (on by default).
 */
object NikaPlaybackKeeper {
  const val PREF = "nika_keep_awake_audio"
  private const val TICK_MS = 20_000L
  private const val GRACE_MS = 60_000L

  private val main = Handler(Looper.getMainLooper())
  private var started = false
  private var screenOff = false
  private var lastPlay = 0L
  private var ticks = 0
  private var lock: PowerManager.WakeLock? = null
  private lateinit var app: Context

  @JvmStatic
  fun start(context: Context) {
    if (started) return
    started = true
    app = context.applicationContext
    val f = IntentFilter().apply {
      addAction(Intent.ACTION_SCREEN_OFF)
      addAction(Intent.ACTION_SCREEN_ON)
    }
    val r = object : BroadcastReceiver() {
      override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_SCREEN_OFF) {
          screenOff = true
          ticks = 0
          main.removeCallbacks(tick)
          tick.run()
        } else {
          screenOff = false
          main.removeCallbacks(tick)
          release("the screen is on")
        }
      }
    }
    try {
      if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED)
      else app.registerReceiver(r, f)
    } catch (e: Exception) {
      NikaDiag.log("keepaudio", "could not listen to the screen: " + e)
    }
  }

  private fun enabled(): Boolean =
    try {
      SharedPreferencesUtils.getSharedPreferences(app).getBoolean(PREF, true)
    } catch (e: Exception) {
      true
    }

  private val tick: Runnable = object : Runnable {
    override fun run() {
      if (!screenOff) return
      val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      val players = others(am)
      val playing = am.isMusicActive || players.isNotEmpty()
      val now = System.currentTimeMillis()
      if (playing) lastPlay = now
      if (enabled() && playing) hold()
      else if (lock?.isHeld == true && now - lastPlay > GRACE_MS) release("no sound for a minute")
      if (ticks++ % 3 == 0) {
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val idle = if (Build.VERSION.SDK_INT >= 23) pm.isDeviceIdleMode else false
        NikaDiag.log(
          "keepaudio",
          "screen off: sound " + (if (playing) "plays" else "does not play") +
            " (music active " + am.isMusicActive + ", players: " + (if (players.isEmpty()) "none" else players.joinToString()) +
            "), deep sleep " + idle + ", Nika keeps the phone awake " + (lock?.isHeld == true) +
            // Nika 822: without the battery without limits the deep sleep does not listen to Nika.
            ", battery without limits " + pm.isIgnoringBatteryOptimizations(app.packageName) +
            (if (!enabled()) " (switch off)" else ""),
        )
      }
      main.postDelayed(this, TICK_MS)
    }
  }

  /** Sounds of other apps (not the speech of Nika itself): their kind of use. */
  private fun others(am: AudioManager): List<String> {
    val out = ArrayList<String>()
    try {
      for (p in am.activePlaybackConfigurations) {
        val u = p.audioAttributes.usage
        if (u == AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY || u == AudioAttributes.USAGE_ASSISTANCE_SONIFICATION) continue
        out.add(
          when (u) {
            AudioAttributes.USAGE_MEDIA -> "media"
            AudioAttributes.USAGE_ASSISTANT -> "assistant"
            AudioAttributes.USAGE_GAME -> "game"
            AudioAttributes.USAGE_VOICE_COMMUNICATION -> "call"
            AudioAttributes.USAGE_NOTIFICATION -> "notification"
            else -> "usage $u"
          }
        )
      }
    } catch (e: Exception) { }
    return out
  }

  private fun hold() {
    try {
      var l = lock
      if (l == null) {
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        l = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Nika:KeepSoundPlaying")
        l.setReferenceCounted(false)
        lock = l
      }
      val was = l!!.isHeld
      l.acquire(5 * 60_000L)          // renewed every 20 s while sound plays; ends by itself if Nika stops
      if (!was) NikaDiag.log("keepaudio", "sound plays with the screen off: Nika keeps the phone awake")
    } catch (e: Exception) {
      NikaDiag.log("keepaudio", "could not keep the phone awake: " + e)
    }
  }

  private fun release(why: String) {
    try {
      val l = lock
      if (l != null && l.isHeld) {
        l.release()
        NikaDiag.log("keepaudio", "Nika lets the phone sleep: " + why)
      }
    } catch (e: Exception) { }
  }
}
