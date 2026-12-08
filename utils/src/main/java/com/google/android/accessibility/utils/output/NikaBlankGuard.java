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

package com.google.android.accessibility.utils.output;

import android.os.Bundle;
import org.checkerframework.checker.nullness.qual.Nullable;
import com.google.android.accessibility.utils.NikaDiag;
import com.google.android.accessibility.utils.Performance.EventId;
import com.google.android.accessibility.utils.output.SpeechController.UtteranceCompleteRunnable;
import com.google.android.accessibility.utils.output.SpeechController.UtteranceRangeStartCallback;
import com.google.android.accessibility.utils.output.SpeechController.UtteranceStartRunnable;
import java.util.Set;

/**
 * Nika 149 / SmartKey 100: a text of only spaces and line breaks (for example an empty notification of an app of the
 * air alerts) is not given to the speech engine. Some engines (Nefonit) fail on such a text, and then the screen reader
 * goes over to another engine. The utterance still goes on as an empty one, so its sounds, vibration and the actions at
 * its end stay as they were.
 */
final class NikaBlankGuard {
  private NikaBlankGuard() {}

  static boolean blank(@Nullable CharSequence text) {
    if (text == null || text.length() == 0) {
      return false;
    }
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (Character.isWhitespace(ch) || Character.isSpaceChar(ch) || ch == '​' || ch == '‌'
          || ch == '‍' || ch == '﻿') {
        continue;
      }
      return false;
    }
    return true;
  }

  /** Returns true if the utterance is spoken again as an empty one. */
  static boolean intercept(
      SpeechControllerImpl c,
      @Nullable CharSequence text,
      @Nullable Set<Integer> earcons,
      @Nullable Set<Integer> haptics,
      int queueMode,
      int flags,
      int group,
      @Nullable Bundle speechParams,
      @Nullable Bundle nonSpeechParams,
      @Nullable UtteranceStartRunnable startAction,
      @Nullable UtteranceRangeStartCallback rangeStartCallback,
      @Nullable UtteranceCompleteRunnable completedAction,
      @Nullable EventId eventId) {
    if (!blank(text)) {
      return false;
    }
    NikaDiag.log("speak", "a text of only spaces is not given to the speech engine");
    c.speak("", earcons, haptics, queueMode, flags, group, speechParams, nonSpeechParams, startAction,
        rangeStartCallback, completedAction, eventId);
    return true;
  }
}
