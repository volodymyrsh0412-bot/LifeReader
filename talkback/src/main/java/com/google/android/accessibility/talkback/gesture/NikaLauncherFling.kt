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

package com.google.android.accessibility.talkback.gesture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.os.SystemClock
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika: on the home screen, "Scroll left" and "Scroll right" turn the page with a quick swipe, as a
 * finger does. Many launchers do not turn pages with the accessibility scroll action, or turn them
 * without the animation.
 */
object NikaLauncherFling {
  const val PREF = "nika_launcher_fling"

  @Volatile private var homeCache: String? = null
  @Volatile private var homeAt = 0L

  private fun homePackage(service: AccessibilityService): String? {
    val now = SystemClock.uptimeMillis()
    if (homeCache != null && now - homeAt < 60_000) return homeCache
    val info =
      try {
        service.packageManager.resolveActivity(
          Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
          PackageManager.MATCH_DEFAULT_ONLY,
        )
      } catch (e: RuntimeException) {
        null
      }
    homeCache = info?.activityInfo?.packageName
    homeAt = now
    return homeCache
  }

  /**
   * Turns the home screen page if the launcher is open and the setting is on. [right] is true for
   * "Scroll right" (show the page on the right, so the finger moves to the left). Returns false if
   * nothing was done, so the usual scroll runs.
   */
  @JvmStatic
  fun tryFling(service: AccessibilityService, right: Boolean): Boolean {
    try {
      if (!SharedPreferencesUtils.getSharedPreferences(service).getBoolean(PREF, true)) return false
      val home = homePackage(service) ?: return false
      if (home == "android") return false
      val open = NikaAppGestures.currentPackage(service) ?: return false
      if (open != home) return false
      val m = service.resources.displayMetrics
      val w = m.widthPixels.toFloat()
      val y = m.heightPixels * 0.5f
      val from = if (right) w * 0.85f else w * 0.15f
      val to = if (right) w * 0.15f else w * 0.85f
      val path = Path().apply {
        moveTo(from, y)
        lineTo(to, y)
      }
      val gesture =
        GestureDescription.Builder()
          .addStroke(GestureDescription.StrokeDescription(path, 0, 120))
          .build()
      return service.dispatchGesture(gesture, null, null)
    } catch (e: RuntimeException) {
      return false
    }
  }
}
