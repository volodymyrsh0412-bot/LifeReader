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
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/**
 * Nika 821: the audio focus of the speech ("Audio ducking") no longer silences book readers.
 * A reader such as Paperback stops its own voice when Nika takes the focus and waits until Nika gives it back. With
 * the screen off Nika sometimes kept the focus (its speech did not finish properly), and the book stayed silent until
 * the phone was unlocked.
 * 1) With the screen off, while another app plays sound, Nika speaks over it without taking the focus.
 * 2) If Nika holds the focus but no speech of Nika plays for about 8 seconds, it gives the focus back.
 */
object NikaFocusGuard {
  private val main = Handler(Looper.getMainLooper())
  private var giveBack: Runnable? = null
  private var am: AudioManager? = null
  private var quiet = 0

  /**
   * Nika 834: says whether the speech must leave the sound to the voice input now (the switch "Free the sound during
   * voice input" is on and the keyboard is on the screen or the microphone works).
   */
  @JvmField @Volatile var forVoiceInput: java.util.function.BooleanSupplier? = null
  private var lastFree = false

  private fun voiceInputNow(): Boolean {
    val free =
      try {
        forVoiceInput?.asBoolean == true
      } catch (e: RuntimeException) {
        false
      }
    if (free != lastFree) {
      lastFree = free
      NikaDiag.log("focus", "nika834 the keyboard is on the screen, Nika speaks without taking the sound: " + free)
    }
    return free
  }

  /** Nika 834: gives the focus back if Nika still holds it when the keyboard appears. */
  @JvmStatic
  fun freeForVoiceInput() {
    val g = giveBack ?: return
    if (!voiceInputNow()) return
    released()
    NikaDiag.log("focus", "nika834 the sound is given back for the voice input")
    try {
      g.run()
    } catch (e: RuntimeException) {
      // nothing more to do
    }
  }

  /** True: speak without taking the focus (the screen is off and another app plays sound). */
  @JvmStatic
  fun skipFocus(context: Context, audioManager: AudioManager): Boolean {
    if (voiceInputNow()) return true
    try {
      val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
      if (pm.isInteractive) return false
      val other =
        audioManager.activePlaybackConfigurations.any {
          val u = it.audioAttributes.usage
          u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_GAME || u == AudioAttributes.USAGE_UNKNOWN ||
            u == AudioAttributes.USAGE_ASSISTANT
        }
      if (other) NikaDiag.log("focus", "the screen is off and another app plays sound: Nika speaks without taking the sound focus")
      return other
    } catch (e: Throwable) {
      return false
    }
  }

  /** Nika took the focus; [abandon] gives it back. */
  @JvmStatic
  fun taken(audioManager: AudioManager, abandon: Runnable) {
    am = audioManager
    giveBack = abandon
    quiet = 0
    main.removeCallbacks(tick)
    main.postDelayed(tick, 4000L)
  }

  /** Nika gave the focus back by itself. */
  @JvmStatic
  fun released() {
    giveBack = null
    main.removeCallbacks(tick)
  }

  private val tick: Runnable =
    object : Runnable {
      override fun run() {
        val g = giveBack ?: return
        val speaking =
          try {
            am?.activePlaybackConfigurations?.any {
              it.audioAttributes.usage == AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY
            } ?: false
          } catch (e: Throwable) {
            true
          }
        quiet = if (speaking) 0 else quiet + 1
        if (quiet >= 2) {
          giveBack = null
          NikaDiag.log("focus", "Nika held the sound focus without speaking: giving it back to the other app")
          try {
            g.run()
          } catch (e: Throwable) {
            // nothing more to do
          }
          return
        }
        main.postDelayed(this, 4000L)
      }
    }
}
