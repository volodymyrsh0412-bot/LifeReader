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
import android.content.Context
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika: gestures that work only in one application. For the application that is open, an action
 * saved here replaces the normal action of the gesture. "Not assigned" means the normal action.
 */
object NikaAppGestures {
  /** Settings placeholder name of every gesture and its system gesture id. */
  @JvmField
  val GESTURES: Map<String, Int> =
    linkedMapOf(
      "nika_appg_1_up" to AccessibilityService.GESTURE_SWIPE_UP,
      "nika_appg_1_down" to AccessibilityService.GESTURE_SWIPE_DOWN,
      "nika_appg_1_left" to AccessibilityService.GESTURE_SWIPE_LEFT,
      "nika_appg_1_right" to AccessibilityService.GESTURE_SWIPE_RIGHT,
      "nika_appg_up_and_down" to AccessibilityService.GESTURE_SWIPE_UP_AND_DOWN,
      "nika_appg_down_and_up" to AccessibilityService.GESTURE_SWIPE_DOWN_AND_UP,
      "nika_appg_left_and_right" to AccessibilityService.GESTURE_SWIPE_LEFT_AND_RIGHT,
      "nika_appg_right_and_left" to AccessibilityService.GESTURE_SWIPE_RIGHT_AND_LEFT,
      "nika_appg_up_and_left" to AccessibilityService.GESTURE_SWIPE_UP_AND_LEFT,
      "nika_appg_up_and_right" to AccessibilityService.GESTURE_SWIPE_UP_AND_RIGHT,
      "nika_appg_down_and_left" to AccessibilityService.GESTURE_SWIPE_DOWN_AND_LEFT,
      "nika_appg_down_and_right" to AccessibilityService.GESTURE_SWIPE_DOWN_AND_RIGHT,
      "nika_appg_right_and_down" to AccessibilityService.GESTURE_SWIPE_RIGHT_AND_DOWN,
      "nika_appg_right_and_up" to AccessibilityService.GESTURE_SWIPE_RIGHT_AND_UP,
      "nika_appg_left_and_down" to AccessibilityService.GESTURE_SWIPE_LEFT_AND_DOWN,
      "nika_appg_left_and_up" to AccessibilityService.GESTURE_SWIPE_LEFT_AND_UP,
      "nika_appg_up_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_UP_THEN_HOLD,
      "nika_appg_down_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_DOWN_THEN_HOLD,
      "nika_appg_left_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_LEFT_THEN_HOLD,
      "nika_appg_right_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_RIGHT_THEN_HOLD,
      "nika_appg_up_and_down_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_UP_AND_DOWN_THEN_HOLD,
      "nika_appg_down_and_up_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_DOWN_AND_UP_THEN_HOLD,
      "nika_appg_left_and_right_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_LEFT_AND_RIGHT_THEN_HOLD,
      "nika_appg_right_and_left_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_RIGHT_AND_LEFT_THEN_HOLD,
      "nika_appg_up_and_left_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_UP_AND_LEFT_THEN_HOLD,
      "nika_appg_up_and_right_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_UP_AND_RIGHT_THEN_HOLD,
      "nika_appg_down_and_left_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_DOWN_AND_LEFT_THEN_HOLD,
      "nika_appg_down_and_right_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_DOWN_AND_RIGHT_THEN_HOLD,
      "nika_appg_left_and_up_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_LEFT_AND_UP_THEN_HOLD,
      "nika_appg_left_and_down_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_LEFT_AND_DOWN_THEN_HOLD,
      "nika_appg_right_and_up_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_RIGHT_AND_UP_THEN_HOLD,
      "nika_appg_right_and_down_then_hold" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_SWIPE_RIGHT_AND_DOWN_THEN_HOLD,
      "nika_appg_2finger_1tap" to AccessibilityService.GESTURE_2_FINGER_SINGLE_TAP,
      "nika_appg_2_dtap" to AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP,
      "nika_appg_2finger_3tap" to AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP,
      "nika_appg_3_tap" to AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP,
      "nika_appg_3_dtap" to AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP,
      "nika_appg_3finger_3tap" to AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP,
      "nika_appg_3finger_4tap" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_3_FINGER_QUADRUPLE_TAP,
      "nika_appg_3finger_3tap_hold" to AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP_AND_HOLD,
      "nika_appg_4finger_1tap" to AccessibilityService.GESTURE_4_FINGER_SINGLE_TAP,
      "nika_appg_4finger_2tap" to AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP,
      "nika_appg_4finger_3tap" to AccessibilityService.GESTURE_4_FINGER_TRIPLE_TAP,
      "nika_appg_2_up" to AccessibilityService.GESTURE_2_FINGER_SWIPE_UP,
      "nika_appg_2_down" to AccessibilityService.GESTURE_2_FINGER_SWIPE_DOWN,
      "nika_appg_2_left" to AccessibilityService.GESTURE_2_FINGER_SWIPE_LEFT,
      "nika_appg_2_right" to AccessibilityService.GESTURE_2_FINGER_SWIPE_RIGHT,
      "nika_appg_3_up" to AccessibilityService.GESTURE_3_FINGER_SWIPE_UP,
      "nika_appg_3_down" to AccessibilityService.GESTURE_3_FINGER_SWIPE_DOWN,
      "nika_appg_3_left" to AccessibilityService.GESTURE_3_FINGER_SWIPE_LEFT,
      "nika_appg_3_right" to AccessibilityService.GESTURE_3_FINGER_SWIPE_RIGHT,
      "nika_appg_4finger_swipe_up" to AccessibilityService.GESTURE_4_FINGER_SWIPE_UP,
      "nika_appg_4finger_swipe_down" to AccessibilityService.GESTURE_4_FINGER_SWIPE_DOWN,
      "nika_appg_4finger_swipe_left" to AccessibilityService.GESTURE_4_FINGER_SWIPE_LEFT,
      "nika_appg_4finger_swipe_right" to AccessibilityService.GESTURE_4_FINGER_SWIPE_RIGHT,
      "nika_appg_2finger_2tap_hold" to AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP_AND_HOLD,
      "nika_appg_3finger_1tap_hold" to AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP_AND_HOLD,
      "nika_appg_3finger_2tap_hold" to AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP_AND_HOLD,
      "nika_appg_4finger_2tap_hold" to AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP_AND_HOLD,
      "nika_appg_2finger_3tap_hold" to AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP_AND_HOLD,
      "nika_appg_2finger_rotate_clockwise" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_2_FINGER_ROTATE_CLOCKWISE,
      "nika_appg_2finger_rotate_counterclockwise" to com.google.android.accessibility.utils.gestures.GestureManifold.GESTURE_2_FINGER_ROTATE_COUNTERCLOCKWISE,
    )

  /** Nika: settings placeholder of shake, back tap and volume key actions -> the setting name used per application. */
  @JvmField
  val EXTRA: Map<String, String> =
    linkedMapOf(
      "nika_appx_nika_motion_shake1" to "nika_motion_shake1",
      "nika_appx_nika_motion_shake2" to "nika_motion_shake2",
      "nika_appx_nika_motion_shakel" to "nika_motion_shakel",
      "nika_appx_nika_motion_back2" to "nika_motion_back2",
      "nika_appx_nika_motion_back3" to "nika_motion_back3",
      "nika_appx_nika_key_vol_up_tap1" to "nika_key_vol_up_tap1",
      "nika_appx_nika_key_vol_up_hold" to "nika_key_vol_up_hold",
      "nika_appx_nika_key_vol_up_tap2" to "nika_key_vol_up_tap2",
      "nika_appx_nika_key_vol_up_tap3" to "nika_key_vol_up_tap3",
      "nika_appx_nika_key_vol_down_tap1" to "nika_key_vol_down_tap1",
      "nika_appx_nika_key_vol_down_hold" to "nika_key_vol_down_hold",
      "nika_appx_nika_key_vol_down_tap2" to "nika_key_vol_down_tap2",
      "nika_appx_nika_key_vol_down_tap3" to "nika_key_vol_down_tap3",
    )

  const val SELECTED_KEY = "nika_app_selected"

  @JvmStatic
  fun prefKey(pkg: String, gestureId: Int): String = "nika_app:$pkg:$gestureId"

  @Volatile private var cachedPkg: String? = null
  @Volatile private var cachedAt = 0L

  /** The application that is open now (cached for a moment: keys and motion ask often). */
  @JvmStatic
  fun currentPackage(service: AccessibilityService): String? {
    val now = android.os.SystemClock.uptimeMillis()
    if (now - cachedAt < 300) return cachedPkg
    val pkg = openPackage(service)
    cachedPkg = pkg
    cachedAt = now
    return pkg
  }

  /** The action of a shake, back tap or volume key set for the open application, or null. */
  @JvmStatic
  fun appValue(service: AccessibilityService, name: String): String? {
    try {
      val pkg = currentPackage(service) ?: return null
      val value =
        SharedPreferencesUtils.getSharedPreferences(service).getString("nika_app:$pkg:$name", null)
      if (value.isNullOrEmpty() || value == service.getString(R.string.shortcut_value_unassigned)) {
        return null
      }
      return value
    } catch (e: RuntimeException) {
      return null
    }
  }

  /** True if any application has an action for this setting (so that the sensor is needed). */
  @JvmStatic
  fun anyApp(service: AccessibilityService, names: Collection<String>): Boolean {
    try {
      val unassigned = service.getString(R.string.shortcut_value_unassigned)
      for ((k, v) in SharedPreferencesUtils.getSharedPreferences(service).all) {
        if (!k.startsWith("nika_app:")) continue
        if (names.none { k.endsWith(":$it") }) continue
        val s = v as? String ?: continue
        if (s.isNotEmpty() && s != unassigned) return true
      }
    } catch (e: RuntimeException) {
      // skip
    }
    return false
  }

  private fun openPackage(service: AccessibilityService): String? {
    service.rootInActiveWindow?.packageName?.toString()?.let { return it }
    for (w in service.windows) {
      if (w.isActive || w.isFocused) {
        w.root?.packageName?.toString()?.let { return it }
      }
    }
    return null
  }

  /** Returns the action for this gesture in the open application, or [action] if none is set. */
  @JvmStatic
  fun override(service: AccessibilityService, gestureId: Int, action: String): String {
    try {
      val pkg = openPackage(service) ?: return action
      val value =
        SharedPreferencesUtils.getSharedPreferences(service)
          .getString(prefKey(pkg, gestureId), null) ?: return action
      if (value.isEmpty() || value == service.getString(R.string.shortcut_value_unassigned)) {
        return action
      }
      return value
    } catch (e: RuntimeException) {
      return action
    }
  }
}
