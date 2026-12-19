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
package com.google.android.accessibility.talkback.nikatr

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService

/**
 * Nika 816: the gestures for the separate app "Nika Translator" (ua.trhelp.translator). The group is shown in the list of
 * gestures only when that app is installed. The commands go to the Translator: its live translation opens or acts.
 */
object NikaTrAppActions {
  const val PKG = "ua.trhelp.translator"
  private const val LIVE = "ua.trhelp.LiveLauncher"
  private const val COMMAND = "ua.trhelp.action.COMMAND"

  /** [value] is saved in the gesture preference, so it must never change once released. */
  class Action(val value: String, @StringRes val labelRes: Int, val cmd: String)

  @JvmField
  val ACTIONS: List<Action> =
    listOf(
      Action("nika_trapp_screen", R.string.nika_trapp_screen, "screen"),
      Action("nika_trapp_live", R.string.nika_trapp_live, "open"),
      Action("nika_trapp_other", R.string.nika_trapp_other, "listen_other"),
      Action("nika_trapp_me", R.string.nika_trapp_me, "my_reply"),
      Action("nika_trapp_auto", R.string.nika_trapp_auto, "auto"),
      Action("nika_trapp_repeat", R.string.nika_trapp_repeat, "repeat"),
      Action("nika_trapp_close", R.string.nika_trapp_close, "close"),
    )

  private fun find(value: String?): Action? = ACTIONS.firstOrNull { it.value == value }

  @JvmStatic fun isAction(value: String?): Boolean = find(value) != null

  @JvmStatic fun label(context: Context, value: String?): String? = find(value)?.let { context.getString(it.labelRes) }

  @JvmStatic
  fun installed(context: Context): Boolean =
    try {
      context.packageManager.getPackageInfo(PKG, 0)
      true
    } catch (e: Exception) {
      false
    }

  /** Runs the action. Returns false when it is not one of these. */
  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    val action = find(value) ?: return false
    val app: Context = service.applicationContext ?: service
    if (!installed(app)) {
      Toast.makeText(app, R.string.nika_trapp_missing, Toast.LENGTH_LONG).show()
      return true
    }
    try {
      if (action.cmd == "screen") {
        app.sendBroadcast(Intent(COMMAND).setPackage(PKG).putExtra("cmd", "screen"))
      } else {
        val i =
          Intent()
            .setClassName(PKG, LIVE)
            .putExtra("cmd", action.cmd)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        service.startActivity(i)
      }
    } catch (e: Exception) {
      Toast.makeText(app, R.string.nika_trapp_old, Toast.LENGTH_LONG).show()
    }
    return true
  }
}
