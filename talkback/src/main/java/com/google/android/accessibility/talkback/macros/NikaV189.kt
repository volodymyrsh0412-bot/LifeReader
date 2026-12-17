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

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.google.android.accessibility.utils.output.ThemeSounds

/** Nika version 189: drops an identical window announcement that repeats at once (web dialogs); frees decoded sounds when the phone lacks memory. */
object NikaV189 {
  private var registered = false
  private var lastKey = ""
  private var lastAt = 0L

  @JvmStatic
  fun register(context: Context) {
    if (registered) return
    registered = true
    try {
      context.applicationContext.registerComponentCallbacks(
        object : ComponentCallbacks2 {
          override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
              try { ThemeSounds.trim() } catch (e: RuntimeException) { /* skip */ }
            }
          }
          override fun onConfigurationChanged(newConfig: Configuration) {}
          override fun onLowMemory() {
            try { ThemeSounds.trim() } catch (e: RuntimeException) { /* skip */ }
          }
        }
      )
    } catch (e: RuntimeException) {
      registered = false
    }
  }

  /** True when this window event repeats the previous one (same window, class and text) within 700 ms. */
  @JvmStatic
  fun isRepeatedWindowEvent(event: AccessibilityEvent): Boolean {
    if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return false
    return try {
      val key = event.windowId.toString() + "|" + event.packageName + "|" + event.className + "|" + event.text.joinToString(",") + "|" + event.contentDescription
      val now = SystemClock.uptimeMillis()
      val same = key == lastKey && now - lastAt < 700L
      lastKey = key
      lastAt = now
      same
    } catch (e: RuntimeException) {
      false
    }
  }
}
