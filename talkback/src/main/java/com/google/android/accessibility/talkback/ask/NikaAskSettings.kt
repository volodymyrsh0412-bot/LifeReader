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
import android.content.SharedPreferences
import com.google.android.accessibility.talkback.actor.gemini.GeminiApiKey
import com.google.android.accessibility.talkback.actor.gemini.GeminiModel
import com.google.android.accessibility.utils.SharedPreferencesUtils

/** Nika: the settings of the AI helper "Ask Nika". The Gemini key is the same one the other AI features use. */
object NikaAskSettings {
  const val P_VOICE = "nika_ask_voice"
  const val P_MODE = "nika_ask_mode"
  const val P_EXTRA = "nika_ask_extra"
  const val P_START_VIDEO = "nika_ask_start_video"
  const val P_TORCH = "nika_ask_torch"
  const val P_LOC = "nika_ask_loc"
  const val P_VAUDIO = "nika_ask_vaudio"
  const val P_LIMIT = "nika_ask_limit"
  const val P_SEARCH = "nika_ask_search"
  const val P_LIVE_MODEL = "nika_ask_live_model"
  const val P_BARGE = "nika_ask_barge"
  const val P_WATCH_SEC = "nika_ask_watch_sec"
  const val P_NAME = "nika_ask_name"
  const val P_ADDRESS = "nika_ask_address"

  const val DEFAULT_LIVE_MODEL = "gemini-3.8-live"
  const val DEFAULT_TEXT_MODEL = "gemini-flash-latest"

  /** The place where Nika keeps its settings. */
  fun prefs(context: Context): SharedPreferences = SharedPreferencesUtils.getSharedPreferences(context)

  /** The Gemini keys of the person as written (several can be separated by commas), or an empty string. */
  fun apiKeyRaw(context: Context): String {
    var key = GeminiApiKey.userKeyRaw(prefs(context))
    if (key.isEmpty()) {
      try {
        key = GeminiApiKey.userKeyRaw(android.preference.PreferenceManager.getDefaultSharedPreferences(context))
      } catch (e: RuntimeException) {
        // the second place is optional
      }
    }
    return key
  }

  /** The Gemini key of the person to use now (the same as for the other AI features), or an empty string. */
  fun apiKey(context: Context): String = NikaKeys.pick(apiKeyRaw(context))

  fun voice(context: Context): String = prefs(context).getString(P_VOICE, null)?.takeIf { it.isNotBlank() } ?: "Kore"

  /** general, screen, camera, docs or road. */
  fun mode(context: Context): String = "general"

  fun extra(context: Context): String = prefs(context).getString(P_EXTRA, null)?.trim().orEmpty()

  /** What the main gesture switches on at the start: camera, screen or none. */
  fun startVideo(context: Context): String = "camera"

  fun autoTorch(context: Context): Boolean = prefs(context).getBoolean(P_TORCH, true)

  /** never, ask or always. */
  fun location(context: Context): String = prefs(context).getString(P_LOC, null)?.takeIf { it.isNotBlank() } ?: "never"

  /** auto, always or never. */
  fun videoAudio(context: Context): String = prefs(context).getString(P_VAUDIO, null)?.takeIf { it.isNotBlank() } ?: "auto"

  /** Minutes of one conversation, 0 = no limit. */
  fun limitMinutes(context: Context): Int = prefs(context).getString(P_LIMIT, null)?.toIntOrNull() ?: 10

  fun webSearch(context: Context): Boolean = prefs(context).getBoolean(P_SEARCH, true)

  fun liveModel(context: Context): String {
    val m = prefs(context).getString(P_LIVE_MODEL, null)?.trim()?.removePrefix("models/").orEmpty()
    return m.ifEmpty { DEFAULT_LIVE_MODEL }
  }

  /** The model for short answers (the model of the other AI features, if the person chose one). */
  fun textModel(context: Context): String {
    val m = GeminiModel.userModel(prefs(context))
    return m.ifEmpty { DEFAULT_TEXT_MODEL }
  }

  /** auto, on or off: may the person interrupt the helper by voice. */
  fun barge(context: Context): String = prefs(context).getString(P_BARGE, null)?.takeIf { it.isNotBlank() } ?: "auto"

  fun watchSeconds(context: Context): Int = prefs(context).getString(P_WATCH_SEC, null)?.toIntOrNull() ?: 4

  /** How the person wants to be called; empty when not known yet. */
  @JvmStatic
  fun personName(context: Context): String = prefs(context).getString(P_NAME, null)?.trim().orEmpty()

  /** auto (by the name), male, female or neutral. */
  @JvmStatic
  fun addressSetting(context: Context): String = prefs(context).getString(P_ADDRESS, null)?.takeIf { it.isNotBlank() } ?: "auto"
}
