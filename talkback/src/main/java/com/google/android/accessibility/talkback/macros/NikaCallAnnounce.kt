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
package com.google.android.accessibility.talkback.macros

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.accessibility.AccessibilityEvent
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import java.util.Locale

/**
 * Nika: says who is calling when a call of a messenger (WhatsApp, Telegram, Viber and others) shows up in a notification.
 * The settings: on/off, what to say (the name, the number or both), how many times, the volume and the language of the voice.
 */
object NikaCallAnnounce {
  private const val PREF_ON = "nika_ca_enabled"
  private const val PREF_WHAT = "nika_ca_what"
  private const val PREF_REPEAT = "nika_ca_repeat"
  private const val PREF_VOLUME = "nika_ca_volume"
  private const val PREF_LANG = "nika_ca_lang"
  private const val PREF_DUCK = "nika_ca_duck"
  private const val GAP_MS = 3500L
  private var savedVolumes: MutableMap<Int, Int>? = null

  private val handler = Handler(Looper.getMainLooper())
  private var tts: TextToSpeech? = null
  private var ready = false
  private var pendingLang = ""
  private var lastText = ""
  private var lastAt = 0L
  private var left = 0
  private var phrase = ""

  private val APP_WORDS = listOf("whatsapp", "telegram", "viber", "messenger", "skype", "signal")
  private val CALL_WORDS =
    listOf(
      "входящий", "вхідний", "incoming", "przychodzą", "уваходны", "звонок", "дзвінок", "вызов", "виклик", "call", "połączenie",
      "дзвоніть", "звонит", "calling", "dzwoni", "voice", "video", "відео", "видео", "голосов", "голосовой",
    )
  private val NUMBER = Regex("^[+()\\d\\s-]{5,}$")
  private val TIMER = Regex("\\d{1,2}:\\d\\d")

  /** Called for every notification event of a call (from NikaCallActions.onEvent). */
  @JvmStatic
  fun onCallNotification(event: AccessibilityEvent, outgoing: Boolean) {
    try {
      val service = TalkBackService.getInstance() ?: return
      val prefs = SharedPreferencesUtils.getSharedPreferences(service)
      if (!prefs.getBoolean(PREF_ON, false) || outgoing) return
      val items = event.text.map { it.toString().trim() }.filter { it.isNotEmpty() }
      val joined = items.joinToString(" ")
      if (TIMER.containsMatchIn(joined)) return // a call in progress, not a ringing one
      val candidates =
        items.filter { item ->
          val low = item.lowercase()
          APP_WORDS.none { low.contains(it) } && CALL_WORDS.none { low.contains(it) }
        }
      val number = candidates.firstOrNull { NUMBER.matches(it) }
      val name = candidates.firstOrNull { !NUMBER.matches(it) }
      val what = prefs.getString(PREF_WHAT, "both") ?: "both"
      val who =
        when (what) {
          "name" -> name ?: number
          "number" -> number ?: name
          else -> if (name != null && number != null) "$name, $number" else name ?: number
        } ?: return
      val now = SystemClock.uptimeMillis()
      if (who == lastText && now - lastAt < 30_000L) return
      lastText = who
      lastAt = now
      val repeat = (prefs.getString(PREF_REPEAT, "3") ?: "3").toIntOrNull() ?: 3
      NikaDiag.log("call", "announce: " + (if (name != null) "name" else "") + (if (number != null) " number" else "") + " x" + repeat)
      start(service, service.getString(R.string.nika_ca_from, who), repeat)
    } catch (e: Throwable) {
      NikaDiag.log("call", "announce failed: $e")
    }
  }

  /** While the name is said, the ringtone of the messenger is made quieter (the volume keys do not work while it rings). */
  private fun duck(context: Context) {
    if (savedVolumes != null) return
    val percent = (SharedPreferencesUtils.getSharedPreferences(context).getString(PREF_DUCK, "30") ?: "30").toIntOrNull() ?: 30
    if (percent <= 0 || percent >= 100) return
    val saved = HashMap<Int, Int>()
    try {
      val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      for (stream in intArrayOf(AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION)) {
        try {
          val now = audio.getStreamVolume(stream)
          val target = maxOf(1, now * percent / 100)
          if (target < now) {
            audio.setStreamVolume(stream, target, 0)
            saved[stream] = now
          }
        } catch (e: RuntimeException) {
          NikaDiag.log("call", "the volume of the stream $stream was not lowered: $e")
        }
      }
    } catch (e: RuntimeException) {
      // skip
    }
    savedVolumes = saved
    NikaDiag.log("call", "ringtone volume lowered to $percent %: $saved")
  }

  private fun restore(context: Context) {
    val saved = savedVolumes ?: return
    savedVolumes = null
    try {
      val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      for ((stream, volume) in saved) {
        try {
          audio.setStreamVolume(stream, volume, 0)
        } catch (e: RuntimeException) {
          // skip
        }
      }
      NikaDiag.log("call", "ringtone volume is back")
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun start(context: Context, text: String, repeat: Int) {
    handler.removeCallbacksAndMessages(null)
    duck(context)
    phrase = text
    left = repeat.coerceIn(1, 20)
    val prefs = SharedPreferencesUtils.getSharedPreferences(context)
    val lang = prefs.getString(PREF_LANG, "auto") ?: "auto"
    if (tts == null || pendingLang != lang) {
      try {
        tts?.shutdown()
      } catch (e: RuntimeException) {
        // skip
      }
      ready = false
      pendingLang = lang
      tts =
        TextToSpeech(context.applicationContext) { status ->
          if (status == TextToSpeech.SUCCESS) {
            ready = true
            val engine = tts
            engine?.setAudioAttributes(
              AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            )
            if (lang != "auto") engine?.language = Locale(lang)
            engine?.setOnUtteranceProgressListener(
              object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onError(utteranceId: String?) {
                  handler.post { restore(context) }
                }
                override fun onDone(utteranceId: String?) {
                  left -= 1
                  // Version 175: the call was answered, the name is not said into the ear again.
                  if (left > 0 && !com.google.android.accessibility.utils.NikaCallMute.active(context)) handler.postDelayed({ speakNow(context) }, GAP_MS)
                  else handler.postDelayed({ restore(context) }, 1200L)
                }
              }
            )
            handler.post { speakNow(context) }
          } else {
            NikaDiag.log("call", "announce: the speech engine did not start")
            handler.post { restore(context) }
          }
        }
    } else if (ready) {
      speakNow(context)
    }
  }

  private fun speakNow(context: Context) {
    val engine = tts ?: return
    val prefs = SharedPreferencesUtils.getSharedPreferences(context)
    val volume = ((prefs.getString(PREF_VOLUME, "100") ?: "100").toIntOrNull() ?: 100).coerceIn(10, 100) / 100f
    val params = Bundle()
    params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
    engine.speak(phrase, TextToSpeech.QUEUE_FLUSH, params, "nika_call")
  }
}
