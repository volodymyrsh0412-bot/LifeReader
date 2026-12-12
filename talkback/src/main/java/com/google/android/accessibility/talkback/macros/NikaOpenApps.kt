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
import android.content.Intent
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/** Version 170: an action for a gesture or a key that opens one app (any app with an icon). */
object NikaOpenApps {
  private const val PREFIX = "nika_open_app:"

  class App(val label: String, val pkg: String)

  @JvmStatic fun isAction(value: String?): Boolean = value != null && value.startsWith(PREFIX)

  @JvmStatic fun valueOf(pkg: String): String = PREFIX + pkg

  /** The apps with an icon, by name. */
  @JvmStatic
  fun apps(context: Context): List<App> {
    val out = ArrayList<App>()
    try {
      val pm = context.packageManager
      val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
      val seen = HashSet<String>()
      for (ri in pm.queryIntentActivities(intent, 0)) {
        val pkg = ri.activityInfo?.packageName ?: continue
        if (pkg == context.packageName || !seen.add(pkg)) continue
        val label = (ri.loadLabel(pm)?.toString() ?: pkg).trim()
        out.add(App(label.ifEmpty { pkg }, pkg))
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("openapp", "the list of apps cannot be read: " + e)
    }
    out.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    return out
  }

  @JvmStatic
  fun label(context: Context, value: String?): String? {
    if (!isAction(value)) return null
    val pkg = value!!.removePrefix(PREFIX)
    val name =
      try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
      } catch (e: Exception) {
        pkg
      }
    return context.getString(R.string.nika_v170_open, name)
  }

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    val pkg = value.removePrefix(PREFIX)
    try {
      val intent = service.packageManager.getLaunchIntentForPackage(pkg)
      if (intent == null) {
        NikaDiag.log("openapp", "no app: " + pkg)
        say(service, service.getString(R.string.nika_v170_no_app))
        return true
      }
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
      service.startActivity(intent)
      NikaDiag.log("openapp", "opened " + pkg)
    } catch (e: RuntimeException) {
      NikaDiag.log("openapp", "cannot open " + pkg + ": " + e)
      say(service, service.getString(R.string.nika_v170_no_app))
    }
    return true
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
