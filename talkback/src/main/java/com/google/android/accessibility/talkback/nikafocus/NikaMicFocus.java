/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.nikafocus;

import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import com.google.android.accessibility.talkback.TalkBackService;
import com.google.android.accessibility.utils.NikaDiag;
import com.google.android.accessibility.utils.output.LowLatencyAudio;
import java.util.regex.Pattern;

/**
 * Nika 835: the voice input of a keyboard started twice while the fast sound of Nika ("Low latency") was working. While
 * the focus is on the microphone key of the keyboard, the speech and the sounds go the usual way, through the speech
 * engine, as in TalkBack, and the fast sound is quiet. It needs no switch.
 */
public final class NikaMicFocus {
  private static final Pattern VOICE =
      Pattern.compile("(?iu)(голос|мікрофон|микрофон|мікрафон|диктув|диктов|voice|microphone|mikrofon|dictat)");

  private NikaMicFocus() {}

  /** Called before the event is spoken. */
  public static void onEvent(TalkBackService service, AccessibilityEvent event) {
    if (event == null || event.getEventType() != AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) {
      return;
    }
    try {
      boolean onKey = isVoiceKey(service, event);
      if (onKey != LowLatencyAudio.isVoiceKeyFocused()) {
        LowLatencyAudio.setVoiceKeyFocused(onKey);
        NikaDiag.log("focus", "nika835 microphone key: the fast sound is " + (onKey ? "off" : "as before"));
      }
    } catch (RuntimeException e) {
      NikaDiag.log("focus", "nika835 microphone key: " + e);
    }
  }

  /** The microphone is turned on or off. Nothing to do any more. */
  public static void mic(TalkBackService service, boolean on) {}

  private static boolean isVoiceKey(TalkBackService service, AccessibilityEvent event) {
    CharSequence app = event.getPackageName();
    if (app == null) {
      return false;
    }
    CharSequence name = event.getContentDescription();
    if (name == null && !event.getText().isEmpty()) {
      name = event.getText().get(0);
    }
    if (name == null || !VOICE.matcher(name).find()) {
      return false;
    }
    String keyboard =
        Settings.Secure.getString(service.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
    return keyboard != null && keyboard.startsWith(app + "/");
  }
}
