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

import android.content.ClipboardManager
import android.content.Context
import android.os.BatteryManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Nika: variables in the text of the macro steps. {date}, {time}, {weekday}, {clipboard}, {battery}, {app} are replaced when the step runs.
 */
object NikaMacroVars {
  @JvmStatic
  fun expand(context: Context, text: String): String {
    if (!text.contains('{')) return text
    var r = text
    try {
      val now = Date()
      r = r.replace("{date}", SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(now))
      r = r.replace("{time}", SimpleDateFormat("HH:mm", Locale.getDefault()).format(now))
      r = r.replace("{weekday}", SimpleDateFormat("EEEE", Locale.getDefault()).format(now))
      if (r.contains("{clipboard}")) {
        val clip =
          try {
            context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
              ?.getItemAt(0)?.coerceToText(context)?.toString() ?: ""
          } catch (e: RuntimeException) {
            ""
          }
        r = r.replace("{clipboard}", clip)
      }
      if (r.contains("{battery}")) {
        val level =
          try {
            context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
          } catch (e: RuntimeException) {
            -1
          }
        r = r.replace("{battery}", if (level >= 0) level.toString() else "")
      }
      if (r.contains("{app}")) {
        val pkg = com.google.android.accessibility.talkback.nikafocus.NikaV129Actions.currentApp()
        r = r.replace("{app}", pkg)
      }
    } catch (e: RuntimeException) {
      // the text is used as it was written
    }
    return r
  }
}
