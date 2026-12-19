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
import androidx.annotation.StringRes
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import org.json.JSONObject

/** Nika: the actions of the helper "Ask Nika" that can be assigned to gestures, keys and menus. */
object NikaAskActions {

  /** [value] is saved in the gesture preference, so it must never change once released. */
  class Action(val value: String, @StringRes val labelRes: Int)

  @JvmField
  val ACTIONS: List<Action> =
    listOf(
      Action("nika_ask_live", R.string.nika_ask_act_live),
      Action("nika_ask_voice", R.string.nika_ask_act_voice),
      Action("nika_ask_screen_live", R.string.nika_ask_act_screen_live),
      Action("nika_ask_screen_once", R.string.nika_ask_act_screen_once),
      Action("nika_ask_camera_once", R.string.nika_ask_act_camera_once),
      Action("nika_ask_watch", R.string.nika_ask_act_watch),
      Action("nika_ask_photo", R.string.nika_ask_act_photo),
      Action("nika_ask_screenshot", R.string.nika_ask_act_screenshot),
      Action("nika_ask_video_toggle", R.string.nika_ask_act_video_toggle),
      Action("nika_ask_video_pause", R.string.nika_ask_act_video_pause),
      Action("nika_ask_torch", R.string.nika_ask_act_torch),
      Action("nika_ask_stop", R.string.nika_ask_act_stop),
      Action("nika_ask_gem_live", R.string.nika_ask_act_gem_live),
    )

  /** The few actions shown in the list of gestures. The others still work when they were assigned before, and are done by voice. */
  @JvmField
  val PICKER: List<Action> =
    listOf("nika_ask_live", "nika_ask_gem_live", "nika_ask_screen_live", "nika_ask_stop").mapNotNull { v -> ACTIONS.firstOrNull { it.value == v } }

  private fun find(value: String?): Action? = ACTIONS.firstOrNull { it.value == value }

  @JvmStatic fun isAction(value: String?): Boolean = find(value) != null

  @JvmStatic
  fun label(context: Context, value: String?): String? = find(value)?.let { context.getString(it.labelRes) }

  private var torchState = false

  /** Runs the action. Returns false when it is not one of these. */
  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    val app: Context = service.applicationContext ?: service
    NikaAskSession.attach(app)
    when (value) {
      // Nika 817: when GPT-Live is chosen in the settings, the conversation goes to it.
      "nika_ask_live" ->
        if (NikaGptActivity.endIfActive()) Unit
        else if (NikaAskSession.active) NikaAskSession.endLive()
        else if (NikaGptSettings.gpt(app)) NikaGptActivity.launch(app, "camera")
        else NikaAskActivity.launch(app, "live")
      "nika_ask_voice" ->
        if (NikaGptActivity.endIfActive()) Unit
        else if (NikaAskSession.active) NikaAskSession.endLive()
        else if (NikaGptSettings.gpt(app)) NikaGptActivity.launch(app, "voice")
        else NikaAskActivity.launch(app, "voice")
      "nika_ask_screen_live" -> if (NikaAskSession.active) NikaAskSession.endLive() else NikaAskActivity.launch(app, "screen_live")
      "nika_ask_screen_once" -> NikaAskOnce.runAsync { NikaAskOnce.screenOnce(app) }
      "nika_ask_camera_once" -> NikaAskActivity.launch(app, "camera_once")
      "nika_ask_watch" -> {
        val on = !NikaAskOnce.isWatching()
        if (on) NikaAskService.start(app, "watch") else NikaAskOnce.watchScreen(app, false)
        if (!on) NikaAskSpeak.say(app, R.string.nika_ask_watch_off)
      }
      "nika_ask_photo" -> NikaAskActivity.launch(app, "photo")
      "nika_ask_screenshot" ->
        NikaAskOnce.runAsync {
          val r = NikaAskSession.runTool("take_screenshot", JSONObject())
          NikaAskSpeak.say(if (r.has("error")) r.optString("error") else app.getString(R.string.nika_ask_screenshot_ok))
        }
      "nika_ask_video_toggle" ->
        if (NikaAskSession.recording()) {
          NikaAskOnce.runAsync {
            val r = NikaAskSession.videoNow(app, "stop")
            NikaAskSpeak.say(if (r.has("error")) r.optString("error") else app.getString(R.string.nika_ask_video_saved))
            NikaAskService.stopIfIdle(app)
          }
        } else {
          NikaAskActivity.launch(app, "video_start")
        }
      "nika_ask_video_pause" ->
        NikaAskOnce.runAsync {
          val r = NikaAskSession.videoNow(app, if (NikaAskSession.paused()) "resume" else "pause")
          NikaAskSpeak.say(if (r.has("error")) r.optString("error") else app.getString(if (NikaAskSession.paused()) R.string.nika_ask_video_paused else R.string.nika_ask_video_resumed))
        }
      "nika_ask_torch" ->
        NikaAskOnce.runAsync {
          torchState = !torchState
          val r = NikaAskSession.runTool("set_flashlight", JSONObject().put("on", torchState))
          if (r.has("error")) {
            torchState = !torchState
            NikaAskSpeak.say(r.optString("error"))
          } else {
            NikaAskSpeak.say(app, if (torchState) R.string.nika_ask_torch_on else R.string.nika_ask_torch_off)
          }
        }
      "nika_ask_gem_live" -> NikaAskFallback.openGemini(app, "none")
      "nika_ask_stop" -> {
        NikaGptActivity.endIfActive()
        NikaAskFallback.Phrases.stop()
        NikaAskOnce.watchScreen(app, false)
        NikaAskSession.stopAll()
        NikaAskSpeak.say(app, R.string.nika_ask_stopped)
      }
      else -> return false
    }
    return true
  }
}
