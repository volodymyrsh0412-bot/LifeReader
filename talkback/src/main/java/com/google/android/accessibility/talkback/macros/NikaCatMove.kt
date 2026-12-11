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

import com.google.android.accessibility.talkback.nikafocus.NikaScreenTargets
import com.google.android.accessibility.talkback.nikafocus.NikaSmartEdit
import com.google.android.accessibility.talkback.nikafocus.NikaSmartVoice

/**
 * Version 168: in the list of actions only the macros stay in "Macros"; the other actions of the list FIXED go to
 * their own categories: the vertical navigation, the text editing, the voice and the AI.
 */
object NikaCatMove {
  const val NONE = 0
  const val NAV = 1
  const val EDIT = 2
  const val VOICE = 3

  @JvmStatic
  fun kind(value: String?): Int =
    when (value) {
      NikaScreenTargets.VERT_DOWN, NikaScreenTargets.VERT_UP, NikaScreenTargets.VERT_TOGGLE -> NAV
      NikaSmartEdit.ACTION, NikaSmartEdit.CLIP_PASTE, NikaSmartEdit.CLEAR_FIELD -> EDIT
      NikaSmartVoice.ACTION, NikaSmartVoice.EDIT_ACTION, NikaScreenTargets.GRID, NikaScreenTargets.OCR,
      NikaScreenTargets.SET_VALUE -> VOICE
      else -> NONE
    }

  @JvmStatic fun isMoved(value: String?): Boolean = kind(value) != NONE
}
