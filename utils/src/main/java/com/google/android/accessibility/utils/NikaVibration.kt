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
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/** Nika: the strength of the vibration of the feedback, 0..200 percent (0 is no vibration, 100 is the strength of the theme, more is stronger). */
object NikaVibration {
  const val PREF = "nika_vib_strength"

  @JvmStatic
  fun percent(context: Context): Int =
    try {
      SharedPreferencesUtils.getSharedPreferences(context).getInt(PREF, 100).coerceIn(0, 200)
    } catch (e: RuntimeException) {
      100
    }

  private fun amplitude(value: Int, percent: Int): Int =
    if (value <= 0) 0 else (value * percent / 100).coerceIn(1, 255)

  /**
   * Returns the effect that has the chosen strength, or null when the person turned the vibration off. [pattern] is
   * the pattern of the theme: the times of the fallback, or pairs of a time and an amplitude after -9998. The
   * composed effects of the device are changed to a simple one, because only it has an amplitude that can be set.
   */
  @JvmStatic
  fun scale(context: Context, vibrator: Vibrator, pattern: IntArray, effect: VibrationEffect): VibrationEffect? {
    val p = percent(context)
    if (p == 100) return effect
    if (p <= 0) return null
    if (Build.VERSION.SDK_INT < 26) return effect
    if (p > 100) return stronger(vibrator, pattern, effect, p)
    if (!vibrator.hasAmplitudeControl()) return effect
    try {
      var end = pattern.size
      val composition = pattern.indexOf(-9999)
      if (composition >= 0) end = composition
      val amp = pattern.indexOf(-9998)
      if (amp in 0 until end) {
        val start = amp + 1
        val count = (end - start) / 2
        if (count <= 0) return effect
        val times = LongArray(count) { pattern[start + 2 * it].toLong() }
        val amps = IntArray(count) { amplitude(pattern[start + 2 * it + 1], p) }
        return VibrationEffect.createWaveform(times, amps, -1)
      }
      if (end <= 0) return effect
      val times = LongArray(end) { pattern[it].toLong() }
      // The fallback pattern is: a pause, a vibration, a pause, a vibration...
      val amps = IntArray(end) { if (it % 2 == 0) 0 else amplitude(255, p) }
      return VibrationEffect.createWaveform(times, amps, -1)
    } catch (e: RuntimeException) {
      return effect
    }
  }

  /**
   * More than 100 percent: the amplitude goes up to the maximum, and the vibrations last longer by the same factor,
   * because many motors cannot go stronger than their maximum amplitude.
   */
  private fun stronger(vibrator: Vibrator, pattern: IntArray, effect: VibrationEffect, p: Int): VibrationEffect {
    try {
      var end = pattern.size
      val composition = pattern.indexOf(-9999)
      if (composition >= 0) end = composition
      val amp = pattern.indexOf(-9998)
      val control = vibrator.hasAmplitudeControl()
      if (amp in 0 until end) {
        val start = amp + 1
        val count = (end - start) / 2
        if (count <= 0) return effect
        val times = LongArray(count) { longer(pattern[start + 2 * it], pattern[start + 2 * it + 1], p) }
        val amps = IntArray(count) { if (pattern[start + 2 * it + 1] <= 0) 0 else (pattern[start + 2 * it + 1] * p / 100).coerceIn(1, 255) }
        return if (control) VibrationEffect.createWaveform(times, amps, -1) else VibrationEffect.createWaveform(times, -1)
      }
      if (end <= 0) return effect
      val times = LongArray(end) { longer(pattern[it], if (it % 2 == 0) 0 else 255, p) }
      val amps = IntArray(end) { if (it % 2 == 0) 0 else 255 }
      return if (control) VibrationEffect.createWaveform(times, amps, -1) else VibrationEffect.createWaveform(times, -1)
    } catch (e: RuntimeException) {
      return effect
    }
  }

  private fun longer(time: Int, amplitude: Int, p: Int): Long =
    if (amplitude <= 0) time.toLong() else (time * p / 100L).coerceAtLeast(1L)
}
