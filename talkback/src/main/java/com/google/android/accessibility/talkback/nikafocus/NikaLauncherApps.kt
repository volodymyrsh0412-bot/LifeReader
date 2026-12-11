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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.google.android.accessibility.utils.NikaDiag

/**
 * Version 169: the action "All apps" opens the list of all apps of Nika Launcher when it is the home app of the phone
 * (Android gives this action only to the launcher built into the phone).
 */
object NikaLauncherApps {
  private const val LAUNCHER = "ua.nika.launcher"

  @JvmStatic
  fun homePackage(context: Context): String? =
    try {
      context.packageManager
        .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo
        ?.packageName
    } catch (e: RuntimeException) {
      null
    }

  /** True when "All apps" of Nika Launcher was opened. */
  @JvmStatic
  fun open(context: Context): Boolean {
    if (homePackage(context) != LAUNCHER) return false
    return try {
      context.startActivity(
        Intent(Intent.ACTION_MAIN)
          .setComponent(ComponentName(LAUNCHER, "$LAUNCHER.AllAppsShortcut"))
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      )
      NikaDiag.log("gesture", "all apps: Nika Launcher")
      true
    } catch (e: RuntimeException) {
      NikaDiag.log("gesture", "all apps: Nika Launcher did not open: $e")
      false
    }
  }
}
