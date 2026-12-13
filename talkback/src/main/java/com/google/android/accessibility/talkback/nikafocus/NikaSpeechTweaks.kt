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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.speechcontrol.ExternalSpeech
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Version 171: the steps of the speech rate, the pitch and the volumes (chosen in the speech settings), the action
 * "Repeat the last phrase slower" and the action "Light level" (the light sensor of the phone, said at once).
 */
object NikaSpeechTweaks {
  const val REPEAT_SLOW = "nika_repeat_slow"
  const val LIGHT = "nika_light_level"

  const val PREF_RATE_STEP = "nika_step_rate"
  const val PREF_PITCH_STEP = "nika_step_pitch"
  const val PREF_VOL_SPEECH = "nika_step_vol_speech"
  const val PREF_VOL_MEDIA = "nika_step_vol_media"
  const val PREF_SLOWER = "nika_repeat_slower"

  @Volatile private var app: Context? = null

  /** Called when the speech and volume parts of the screen reader start: the steps are read from the settings. */
  @JvmStatic
  fun init(context: Context) {
    app = context.applicationContext
  }

  private fun pref(context: Context?, key: String, def: Int): Int {
    val c = context ?: app ?: return def
    return try {
      SharedPreferencesUtils.getSharedPreferences(c).getString(key, null)?.trim()?.toInt() ?: def
    } catch (e: RuntimeException) {
      def
    }
  }

  // ------------------------------------------------------------ steps

  /** The speech rate is multiplied or divided by this (10% gives 1.1, as before). */
  @JvmStatic
  fun rateStep(context: Context): Float = 1f + pref(context, PREF_RATE_STEP, 10).coerceIn(1, 100) / 100f

  /** The pitch goes up or down by this (10% gives 0.1, as before). */
  @JvmStatic
  fun pitchStep(context: Context): Float = pref(context, PREF_PITCH_STEP, 10).coerceIn(1, 100) / 100f

  /** True when the step of the media volume is chosen (not the step of the system). */
  @JvmStatic fun customMedia(): Boolean = pref(null, PREF_VOL_MEDIA, 0) > 0

  /**
   * The next level of a volume. With a chosen step in per cent the level moves by that part of the whole volume, but always
   * at least one level (the phone has only so many levels); without it, one level as the system does.
   */
  @JvmStatic
  fun nextVolume(stream: Int, current: Int, decrease: Boolean, min: Int, max: Int): Int {
    val one = if (decrease) current - 1 else current + 1
    val p = pref(null, if (stream == AudioManager.STREAM_MUSIC) PREF_VOL_MEDIA else PREF_VOL_SPEECH, 0)
    if (p <= 0 || max <= 0) return one.coerceIn(min, max)
    val now = current * 100f / max
    val target = Math.round((now + (if (decrease) -p else p)) * max / 100f)
    val next = if (decrease) minOf(target, current - 1) else maxOf(target, current + 1)
    return next.coerceIn(min, max)
  }

  // ------------------------------------------------------------ actions

  @JvmStatic fun isAction(value: String?): Boolean = value == REPEAT_SLOW || value == LIGHT

  @JvmStatic
  fun label(context: Context, value: String?): String? =
    when (value) {
      REPEAT_SLOW -> context.getString(R.string.nika_v171_act_repeat_slow)
      LIGHT -> context.getString(R.string.nika_v171_act_light)
      else -> null
    }

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    try {
      when (value) {
        REPEAT_SLOW -> repeatSlow(service)
        LIGHT -> light(service)
        else -> return false
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("tweaks", "the action failed: " + value + ": " + e)
    }
    return true
  }

  /** The last phrase once more, slower by the chosen per cent; it does not become the last phrase itself. */
  private fun repeatSlow(service: TalkBackService) {
    val sc = service.speechController
    val text = sc?.lastUtterance?.aggregateText
    if (text.isNullOrBlank()) {
      say(service, service.getString(R.string.nika_v171_repeat_none))
      return
    }
    val slower = pref(service, PREF_SLOWER, 15).coerceIn(5, 80)
    val factor = 1f - slower / 100f
    NikaDiag.log("tweaks", "the last phrase slower by " + slower + "%, length " + text.length)
    sc.speak(
      text,
      Performance.EVENT_ID_UNTRACKED,
      ExternalSpeech.options(
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        ExternalSpeech.params(factor, 1f),
        FeedbackItem.FLAG_NO_HISTORY,
      ),
    )
  }

  /** The light sensor of the phone (the one of the automatic brightness): the level in per cent and in words. */
  private fun light(service: TalkBackService) {
    val sm = service.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    val sensor = sm?.getDefaultSensor(Sensor.TYPE_LIGHT)
    if (sm == null || sensor == null) {
      say(service, service.getString(R.string.nika_v171_light_none))
      return
    }
    val h = Handler(Looper.getMainLooper())
    var done = false
    val listener =
      object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
          if (done) return
          done = true
          sm.unregisterListener(this)
          report(service, event.values.firstOrNull() ?: 0f)
        }

        override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
      }
    sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_FASTEST, h)
    h.postDelayed({
      if (!done) {
        done = true
        sm.unregisterListener(listener)
        say(service, service.getString(R.string.nika_v171_light_noanswer))
      }
    }, 2000L)
  }

  private fun report(service: TalkBackService, lux: Float) {
    val l = lux.coerceAtLeast(0f)
    // 0 lx is 0%, a room (about 100 lx) is about 50%, daylight outdoors (10,000 lx and more) is 100%.
    val percent = Math.round(Math.log10(l + 1.0) / 4.0 * 100.0).toInt().coerceIn(0, 100)
    val word =
      when {
        l < 1f -> R.string.nika_v171_light_dark
        l < 10f -> R.string.nika_v171_light_very_weak
        l < 50f -> R.string.nika_v171_light_weak
        l < 500f -> R.string.nika_v171_light_normal
        l < 5000f -> R.string.nika_v171_light_bright
        else -> R.string.nika_v171_light_very_bright
      }
    NikaDiag.log("tweaks", "light " + l + " lx, " + percent + "%")
    say(service, service.getString(R.string.nika_v171_light_now, percent, service.getString(word)))
  }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }
}
