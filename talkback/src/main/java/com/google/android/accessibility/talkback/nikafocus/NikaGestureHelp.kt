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

import android.os.Handler
import android.os.Looper
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.gesture.GestureShortcutMapping
import com.google.android.accessibility.talkback.macros.NikaMacroActions
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Gesture help: the speech reads every gesture that has an action, twice, with a pause, until the end or until the
 * user switches it off in the Nika menu. The gestures do nothing while it is read.
 */
object NikaGestureHelp {
  @JvmField @Volatile var running = false

  private const val PAUSE_MS = 3000L
  private const val MS_PER_CHAR = 70L
  private val handler = Handler(Looper.getMainLooper())
  private var token = 0

  @JvmStatic
  fun toggle(service: TalkBackService) {
    if (running) stop(service) else start(service)
  }

  private fun start(service: TalkBackService) {
    val lines = lines(service)
    token++
    val my = token
    if (lines.isEmpty()) {
      say(service, service.getString(R.string.nika_gh_none))
      return
    }
    running = true
    val playlist = ArrayList<String>()
    for (l in lines) {
      playlist.add(l)
      playlist.add(l)
    }
    val intro = service.getString(R.string.nika_gh_start)
    say(service, intro)
    handler.postDelayed({ step(service, playlist, 0, my) }, PAUSE_MS + intro.length * MS_PER_CHAR)
  }

  private fun step(service: TalkBackService, playlist: List<String>, index: Int, my: Int) {
    if (my != token || !running) return
    if (index >= playlist.size) {
      running = false
      say(service, service.getString(R.string.nika_gh_end))
      return
    }
    val text = playlist[index]
    say(service, text)
    var delay = PAUSE_MS + text.length * MS_PER_CHAR
    if (index % 2 == 1) delay += 1000L
    handler.postDelayed({ step(service, playlist, index + 1, my) }, delay)
  }

  private fun stop(service: TalkBackService) {
    running = false
    token++
    say(service, service.getString(R.string.nika_gh_off))
  }

  /** "Gesture. Action" for every gesture of the current set that has an action. */
  private fun lines(service: TalkBackService): List<String> {
    val out = ArrayList<String>()
    try {
      val mapping = service.gestureShortcutMapping ?: return out
      val unassigned = service.getString(R.string.shortcut_value_unassigned)
      val unsupported = service.getString(R.string.shortcut_value_unsupported)
      val map = mapping.gestureActions
      for (id in map.keys.sorted()) {
        val action = map[id]
        if (action.isNullOrEmpty() || action == unassigned || action == unsupported) continue
        val gesture = GestureShortcutMapping.getGestureString(service, id)
        if (gesture.isNullOrEmpty()) continue
        out.add(gesture + ". " + label(service, action))
      }
    } catch (e: RuntimeException) {
      // skip
    }
    return out
  }

  private fun label(service: TalkBackService, value: String): String =
    NikaMacroActions.label(service, value)
      ?: try {
        GestureShortcutMapping.getActionString(service, value)
      } catch (e: RuntimeException) {
        value
      }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }
}
