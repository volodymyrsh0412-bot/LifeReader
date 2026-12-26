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
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Version 185: the commands of the scripts in the standard list of actions for gestures and keys,
 * in the group "Scripts", as every other action. The scripts are in the phone part of the program,
 * so the list and the start are given by it through [lister] and [runner].
 */
object NikaScriptCmds {
  private const val PREFIX = "nika_script_cmd:"

  class Cmd(val scriptId: String, val commandId: String, val scriptName: String, val title: String)

  @Volatile @JvmField var lister: (() -> List<Cmd>)? = null
  @Volatile @JvmField var runner: ((String, String) -> Boolean)? = null

  @JvmStatic fun isAction(value: String?): Boolean = value != null && value.startsWith(PREFIX)

  @JvmStatic fun valueOf(scriptId: String, commandId: String): String = PREFIX + scriptId + "|" + commandId

  private const val AGENT = "ai-agent"

  /**
   * Nika 846: the commands of Nika AI that are not needed in the lists: the second start of a task stops it, the picture of the
   * screen is an action of Nika itself, and the creation is cancelled while it goes on. On a gesture they work as before.
   */
  private val SPARE = setOf("agentStop", "shareScreenshot", "cancelPlugin")

  @JvmStatic fun isSpare(value: String?): Boolean = SPARE.any { value == valueOf(AGENT, it) }

  /** The same for the menu; the item that cancels the creation is there while a plugin is being created. */
  @JvmStatic
  fun inMenu(scriptId: String, commandId: String): Boolean =
    scriptId != AGENT || commandId !in SPARE ||
      (commandId == "cancelPlugin" && com.google.android.accessibility.talkback.nikafocus.NikaPluginWork.active)

  /** The commands of the scripts that run now. */
  @JvmStatic
  fun commands(): List<Cmd> =
    try {
      lister?.invoke().orEmpty()
    } catch (e: RuntimeException) {
      emptyList()
    }

  @JvmStatic
  fun label(context: Context, value: String?): String? {
    if (!isAction(value)) return null
    val ids = value!!.removePrefix(PREFIX).split('|', limit = 2)
    if (ids.size < 2) return null
    val cmd = commands().firstOrNull { it.scriptId == ids[0] && it.commandId == ids[1] }
    return context.getString(R.string.nika_v185_item, cmd?.scriptName ?: ids[0], cmd?.title ?: ids[1])
  }

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    val ids = value.removePrefix(PREFIX).split('|', limit = 2)
    if (ids.size < 2) return true
    val ok =
      try {
        runner?.invoke(ids[0], ids[1]) == true
      } catch (e: RuntimeException) {
        NikaDiag.log("script", "the command of the script failed: " + e)
        false
      }
    if (!ok) {
      NikaDiag.log("script", "the command is not running: " + ids[0] + " / " + ids[1])
      try {
        service.speechController.speak(
          service.getString(R.string.nika_v185_not_running),
          SpeechController.QUEUE_MODE_FLUSH_ALL,
          FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
          null,
          Performance.EVENT_ID_UNTRACKED,
        )
      } catch (e: RuntimeException) {
        // skip
      }
    }
    return true
  }
}
