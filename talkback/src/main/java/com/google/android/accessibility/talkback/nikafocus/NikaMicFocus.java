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

import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import com.google.android.accessibility.talkback.R;
import com.google.android.accessibility.talkback.TalkBackService;
import com.google.android.accessibility.utils.NikaDiag;
import com.google.android.accessibility.utils.SharedPreferencesUtils;
import java.util.regex.Pattern;

/**
 * Nika 833: the switch "Free the sound during voice input". The speech of Nika about the microphone key of the
 * keyboard takes the sound from the voice input that starts right after it, and the voice input starts twice. So the
 * sound is free from the moment the key gets the focus until the focus leaves it and the microphone is off. At all
 * other times Nika makes the sound of other apps quieter as before.
 */
public final class NikaMicFocus {
  private static final Pattern VOICE =
      Pattern.compile("(?iu)(голос|мікрофон|микрофон|диктув|диктов|voice|microphone|dictat)");
  // The voice input may turn the microphone off and on again at its start.
  private static final long WAIT_AFTER_MIC_MS = 3000;
  private static final Handler handler = new Handler(Looper.getMainLooper());

  private static boolean onKey = false;
  private static boolean micOn = false;
  private static boolean waiting = false;
  private static boolean released = false;

  private NikaMicFocus() {}

  /** Called before the event is spoken. */
  public static void onEvent(TalkBackService service, AccessibilityEvent event) {
    if (event == null || event.getEventType() != AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) {
      return;
    }
    try {
      onKey = isVoiceKey(service, event);
      if (onKey || released) {
        update(service);
      }
    } catch (RuntimeException e) {
      NikaDiag.log("focus", "nika833 voice key: " + e);
    }
  }

  /** The microphone is turned on or off. */
  public static void mic(TalkBackService service, boolean on) {
    micOn = on;
    handler.removeCallbacksAndMessages(null);
    waiting = !on;
    if (!on) {
      handler.postDelayed(
          () -> {
            waiting = false;
            update(service);
          },
          WAIT_AFTER_MIC_MS);
    }
    update(service);
  }

  private static boolean isVoiceKey(TalkBackService service, AccessibilityEvent event) {
    CharSequence description = event.getContentDescription();
    CharSequence app = event.getPackageName();
    if (description == null || app == null || !VOICE.matcher(description).find()) {
      return false;
    }
    String keyboard =
        Settings.Secure.getString(service.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
    return keyboard != null && keyboard.startsWith(app + "/");
  }

  private static void update(TalkBackService service) {
    boolean free = (onKey || micOn || waiting) && isOn(service);
    if (free == released) {
      return;
    }
    released = free;
    service.nikaReleaseAudioFocusForMic(free);
    NikaDiag.log("focus", "nika833 voice input: the sound is " + (free ? "free" : "as before"));
  }

  private static boolean isOn(TalkBackService service) {
    return SharedPreferencesUtils.getBooleanPref(
        SharedPreferencesUtils.getSharedPreferences(service),
        service.getResources(),
        R.string.pref_nika_mic_release_focus_key,
        R.bool.pref_nika_mic_release_focus_default);
  }
}
