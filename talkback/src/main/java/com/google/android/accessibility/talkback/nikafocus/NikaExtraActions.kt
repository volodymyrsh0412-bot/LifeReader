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

/** Nika: the actions that are listed in the gesture category "Additional" and not in "Focus". */
object NikaExtraActions {
  private val VALUES =
    setOf(
      "nika_gem_visual",
      "nika_gem_visual_start",
      "nika_gem_visual_end",
      "nika_dictate",
      "nika_read_notifs",
      "nika_link_actions",
      "nika_repeat_notif",
      // Nika 843
      NikaOcr.PICTURE,
      NikaOcr.DESCRIBE,
      NikaBeMyEyes.ITEM,
      NikaBeMyEyes.SCREEN,
      NikaBeMyEyes.CALL,
      NikaTouchGuard.ACTION,
    )

  @JvmStatic fun isExtra(value: String?): Boolean = value != null && (VALUES.contains(value) || NikaQuickActions.isAction(value))
}
