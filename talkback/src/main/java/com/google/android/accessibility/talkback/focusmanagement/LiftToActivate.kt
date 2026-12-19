/*
 * Copyright 2026 Backtalk contributors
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

package com.google.android.accessibility.talkback.focusmanagement

/** Where lifting a finger after touch exploring activates the item under it. */
enum class LiftToActivateMode(val prefValue: String) {
  DISABLED("0"),
  NAVIGATION_BAR("1"),
  ENTIRE_SCREEN("2");

  /** The mode after this one, wrapping around from the last to the first. */
  fun next(): LiftToActivateMode = entries[(ordinal + 1) % entries.size]

  /** The mode before this one, wrapping around from the first to the last. */
  fun previous(): LiftToActivateMode = entries[(ordinal + entries.size - 1) % entries.size]

  companion object {
    /** Returns the mode stored as [prefValue], or [DISABLED] if it is missing or unknown. */
    @JvmStatic
    fun fromPrefValue(prefValue: String?): LiftToActivateMode =
      entries.firstOrNull { it.prefValue == prefValue } ?: DISABLED
  }
}

/** Decides whether lifting the finger on a node should activate it. */
object LiftToActivate {
  private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

  // The buttons of the system navigation bar, as named by their view ids.
  private val NAVIGATION_BAR_BUTTON_IDS =
    setOf("back", "home", "recent_apps", "menu", "ime_switcher", "accessibility_button")

  /** Returns whether a lift on a node should activate it under [mode]. */
  @JvmStatic
  fun shouldActivate(mode: LiftToActivateMode, isNavigationBarButton: Boolean): Boolean =
    when (mode) {
      LiftToActivateMode.DISABLED -> false
      LiftToActivateMode.NAVIGATION_BAR -> isNavigationBarButton
      LiftToActivateMode.ENTIRE_SCREEN -> true
    }

  /** Returns whether a node of [packageName] with [viewId] is a system navigation bar button. */
  @JvmStatic
  fun isNavigationBarButton(packageName: CharSequence?, viewId: String?): Boolean {
    if (packageName?.toString() != SYSTEM_UI_PACKAGE || viewId == null) {
      return false
    }
    return viewId.substringAfter(":id/", missingDelimiterValue = "") in NAVIGATION_BAR_BUTTON_IDS
  }

  // Nika 818: words that the makers of phones (OnePlus, Samsung, Xiaomi) put into the ids of the navigation buttons.
  private val NAVIGATION_BAR_WORDS = listOf("back", "home", "recent", "overview", "menu_container")
  private val loggedIds = HashSet<String>()

  /**
   * Nika 818: a button of the navigation bar on any phone. The standard ids, the ids with the same words
   * ("back_button", "nav_home"), or a clickable element of the window of the navigation bar. An unknown button of the
   * system goes into the diary once, so it can be added.
   */
  @JvmStatic
  fun isNavigationBarNode(node: androidx.core.view.accessibility.AccessibilityNodeInfoCompat?): Boolean {
    if (node == null || node.packageName?.toString() != SYSTEM_UI_PACKAGE) return false
    val id = node.viewIdResourceName
    if (isNavigationBarButton(node.packageName, id)) return true
    val name = id?.substringAfter(":id/", missingDelimiterValue = "")?.lowercase().orEmpty()
    if (name.isNotEmpty() && node.isClickable && !name.contains("background") && NAVIGATION_BAR_WORDS.any { name.contains(it) }) return true
    val title =
      try {
        node.window?.title?.toString()?.lowercase().orEmpty()
      } catch (e: RuntimeException) {
        ""
      }
    if (title.contains("navigation") && node.isClickable) return true
    val key = name + "|" + title
    if (loggedIds.size < 50 && loggedIds.add(key)) {
      com.google.android.accessibility.utils.NikaDiag.log(
        "lift",
        "not a navigation button: id=" + (id ?: "none") + ", window=" + title + ", text=" + (node.contentDescription ?: node.text ?: ""),
      )
    }
    return false
  }
}
