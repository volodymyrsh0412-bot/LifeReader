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
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.PI
import kotlin.math.sin

/**
 * Nika: what is heard while an update downloads and installs: the voice "please wait", the percents, a rising sound,
 * or the sound with the percents. The percents are said every N percents (the setting).
 */
object NikaUpdateFeedback {
  const val PREF_MODE = "nika_up_mode"
  const val PREF_STEP = "nika_up_step"

  @Volatile private var done = 0L
  @Volatile private var total = 0L
  @Volatile private var finished = false
  private val handler = Handler(Looper.getMainLooper())

  /** Copies the downloaded bytes and counts them. */
  @JvmStatic
  fun copy(input: InputStream, output: OutputStream, length: Long): Long {
    total = length
    done = 0L
    finished = false
    val buffer = ByteArray(65536)
    while (true) {
      val n = input.read(buffer)
      if (n < 0) break
      output.write(buffer, 0, n)
      done += n
    }
    finished = true
    return done
  }

  private fun percent(): Int {
    val t = total
    return if (t > 0) (done * 100 / t).toInt().coerceIn(0, 100) else -1
  }

  @JvmStatic
  fun start(context: Context, active: () -> Boolean) {
    val prefs = SharedPreferencesUtils.getSharedPreferences(context)
    val mode = prefs.getString(PREF_MODE, "voice") ?: "voice"
    val step = (prefs.getString(PREF_STEP, "10")?.toIntOrNull() ?: 10).coerceIn(1, 100)
    done = 0L
    total = 0L
    finished = false
    val wantPercent = mode == "percent" || mode == "sound_percent"
    val wantSound = mode == "sound" || mode == "sound_percent"
    var nextAt = step
    var installSaid = false
    var lastVoice = 0L
    val task =
      object : Runnable {
        override fun run() {
          if (!active()) return
          try {
            val now = SystemClock.uptimeMillis()
            val p = percent()
            val voice = mode == "voice" || (wantPercent && p < 0)
            if (voice && now - lastVoice >= 5000L) {
              lastVoice = now
              val name = context.applicationInfo.loadLabel(context.packageManager).toString()
              say(context.getString(R.string.nika_update_wait, name))
            }
            if (wantPercent && p >= nextAt) {
              val said = (p / step * step).coerceAtMost(100)
              say(context.getString(R.string.nika_up_percent_said, said))
              nextAt = said + step
            }
            if (wantSound) beep(context, if (p >= 0) p else 50)
            if (finished && !installSaid) {
              installSaid = true
              say(context.getString(R.string.nika_up_installing))
            }
          } catch (e: RuntimeException) {
            // skip
          }
          handler.postDelayed(this, if (wantSound) 700L else 1000L)
        }
      }
    handler.postDelayed(task, 1500L)
  }

  private fun say(text: String) {
    TalkBackService.getInstance()
      ?.speechController
      ?.speak(
        text,
        SpeechController.QUEUE_MODE_QUEUE,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
      )
  }

  /** A short tone: the higher the percent, the higher the tone. */
  private fun beep(context: Context, percent: Int) {
    try {
      val rate = 22050
      val hz = 400 + percent.coerceIn(0, 100) * 10
      val count = rate * 150 / 1000
      val data = ShortArray(count)
      for (i in 0 until count) {
        val fade = minOf(1f, i / 200f, (count - i) / 200f)
        data[i] = (sin(2.0 * PI * hz * i / rate) * fade * 12000).toInt().toShort()
      }
      val level =
        SharedPreferencesUtils.getSharedPreferences(context).getInt("nika_soundback_vol", 50).coerceIn(0, 100) / 100f
      val track =
        AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
              .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
              .build()
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(rate)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build()
          )
          .setBufferSizeInBytes(data.size * 2)
          .setTransferMode(AudioTrack.MODE_STATIC)
          .build()
      track.write(data, 0, data.size)
      track.setVolume(level)
      track.play()
      handler.postDelayed(
        {
          try {
            track.release()
          } catch (e: Throwable) {
            // skip
          }
        },
        450L,
      )
    } catch (e: Throwable) {
      // skip
    }
  }
}
