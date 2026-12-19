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
package com.google.android.accessibility.talkback.ask

import android.content.Context

/**
 * Nika: the second helper of "Ask Nika", OpenAI GPT-Live. It hears the person and sees a real video stream of the camera
 * (WebRTC), not single frames. It is paid by the minute with the person's own OpenAI key.
 */
object NikaGptSettings {
  const val P_PROVIDER = "nika_ask_provider" // gemini or gpt
  const val P_KEYS = "nika_gpt_keys"
  const val P_VOICE = "nika_gpt_voice"
  const val P_CAMERA = "nika_gpt_camera" // back, front or off
  const val P_VIDEO = "nika_gpt_video" // 640x480, 1280x720 or 1920x1080
  const val P_FPS = "nika_gpt_fps"
  const val P_EAGER = "nika_gpt_eager" // low, medium or high
  const val P_MODEL = "nika_gpt_model"

  const val DEFAULT_MODEL = "gpt-live-1.2"
  const val API_URL = "https://api.openai.com/v1/live/sessions"
  const val KEY_PAGE = "https://platform.openai.com/api-keys"
  const val BILLING_PAGE = "https://platform.openai.com/settings/organization/billing/overview"

  /** Voices of GPT-Live (API names). An empty value is the voice OpenAI chooses itself. */
  @JvmField
  val VOICES: List<String> =
    listOf(
      "marin", "quartz", "pearl", "ripple", "halo", "vesper", "willow", "stone", "gleam", "meridian",
      "beacon", "delta", "cinder", "tempo", "bossa", "juni", "nuri", "lino", "senda", "nira",
    )

  private fun prefs(context: Context) = NikaAskSettings.prefs(context)

  @JvmStatic fun gpt(context: Context): Boolean = prefs(context).getString(P_PROVIDER, null) == "gpt"

  @JvmStatic fun keysRaw(context: Context): String = prefs(context).getString(P_KEYS, null)?.trim().orEmpty()

  @JvmStatic fun hasKey(context: Context): Boolean = NikaKeys.count(keysRaw(context)) > 0

  fun voice(context: Context): String = prefs(context).getString(P_VOICE, null)?.trim().orEmpty()

  fun camera(context: Context): String = prefs(context).getString(P_CAMERA, null)?.takeIf { it.isNotBlank() } ?: "back"

  fun video(context: Context): String = prefs(context).getString(P_VIDEO, null)?.takeIf { it.matches(Regex("\\d+x\\d+")) } ?: "1280x720"

  fun fps(context: Context): Int = prefs(context).getString(P_FPS, null)?.toIntOrNull()?.takeIf { it in 1..30 } ?: 10

  fun eagerness(context: Context): String = prefs(context).getString(P_EAGER, null)?.takeIf { it == "low" || it == "high" } ?: "medium"

  fun model(context: Context): String = prefs(context).getString(P_MODEL, null)?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_MODEL
}
