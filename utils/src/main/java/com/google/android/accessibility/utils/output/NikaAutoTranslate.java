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

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.LocaleSpan;
import android.util.LruCache;
import androidx.preference.PreferenceManager;
import com.google.android.accessibility.utils.NikaDiag;
import com.google.android.accessibility.utils.SharedPreferencesUtils;
import com.google.android.accessibility.utils.output.SpeechController.UtteranceCompleteRunnable;
import com.google.android.accessibility.utils.output.SpeechController.UtteranceRangeStartCallback;
import com.google.android.accessibility.utils.output.SpeechController.UtteranceStartRunnable;
import com.google.android.accessibility.utils.Performance.EventId;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.checkerframework.checker.nullness.qual.Nullable;

/**
 * Nika: translates the text before it is spoken, when its script is not that of the language of the translation. The
 * mode is the setting nika_tr_auto: off, only (the translation), orig_first (the text, then the translation), trans_first
 * (the translation, then the text). The translation itself comes from the translator of Nika through its bridge.
 */
final class NikaAutoTranslate {
  static final String PARAM = "nika.autotr";
  static final String PREF_MODE = "nika_tr_auto";
  private static final String BRIDGE = "com.google.android.accessibility.talkback.translate.NikaAutoTranslateBridge";
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final ExecutorService WORKER =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "nika-autotr");
            t.setDaemon(true);
            return t;
          });
  private static final LruCache<String, String> CACHE = new LruCache<>(200);
  private static volatile int token = 0;
  private static Method method;
  private static boolean tried;

  private NikaAutoTranslate() {}

  private static String pref(Context context, String key, String def) {
    try {
      SharedPreferences a = SharedPreferencesUtils.getSharedPreferences(context);
      if (a != null && a.contains(key)) {
        return a.getString(key, def);
      }
    } catch (RuntimeException e) {
      // skip
    }
    try {
      SharedPreferences b = PreferenceManager.getDefaultSharedPreferences(context);
      if (b != null && b.contains(key)) {
        return b.getString(key, def);
      }
    } catch (RuntimeException e) {
      // skip
    }
    return def;
  }

  /** The languages with their own script: the text in Latin or Cyrillic letters is translated into them. */
  private static boolean otherScriptTarget(String lang) {
    return lang.equals("ar") || lang.equals("zh") || lang.equals("ja") || lang.equals("ko") || lang.equals("he")
        || lang.equals("hi") || lang.equals("fa") || lang.equals("th") || lang.equals("ka") || lang.equals("hy")
        || lang.equals("el");
  }

  private static boolean cyrillicTarget(String lang) {
    return lang.equals("uk") || lang.equals("ru") || lang.equals("be") || lang.equals("bg") || lang.equals("sr")
        || lang.equals("mk") || lang.equals("kk");
  }

  /** True if the text is mostly in the other script than the language of the translation. */
  private static boolean needs(String text, String lang) {
    int latin = 0;
    int cyr = 0;
    int other = 0;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= 0xC0 && c <= 0x24F && c != 0xD7 && c != 0xF7)) {
        latin++;
      } else if (c >= 0x400 && c <= 0x4FF) {
        cyr++;
      } else if (Character.isLetter(c)) {
        other++;
      }
    }
    int all = latin + cyr;
    if (all < 3) {
      return false;
    }
    if (otherScriptTarget(lang)) {
      return (all + other) > 0 && all * 10 > (all + other) * 6;
    }
    if (cyrillicTarget(lang)) {
      return latin >= 3 && latin * 10 > all * 6;
    }
    return cyr >= 3 && cyr * 10 > all * 6;
  }

  /** The translation with the language mark, so that the voice of that language reads it. */
  private static CharSequence withLocale(String translated, String lang) {
    try {
      SpannableString sp = new SpannableString(translated);
      sp.setSpan(new LocaleSpan(Locale.forLanguageTag(lang)), 0, sp.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
      return sp;
    } catch (RuntimeException e) {
      return translated;
    }
  }

  private static int skipLogs = 0;

  private static void log(String m) {
    try {
      NikaDiag.log("autotr", m);
    } catch (RuntimeException e) {
      // skip
    }
  }

  private static String translate(String text) {
    try {
      if (!tried) {
        tried = true;
        method = Class.forName(BRIDGE).getMethod("translateBlocking", String.class);
      }
      if (method == null) {
        return null;
      }
      Object r = method.invoke(null, text);
      return r instanceof String ? (String) r : null;
    } catch (Exception e) {
      return null;
    }
  }

  /** Returns true if the utterance is taken over; it is spoken later. */
  static boolean intercept(
      SpeechControllerImpl c,
      Context context,
      CharSequence text,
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
    try {
      if (speechParams != null && speechParams.containsKey(PARAM)) {
        return false;
      }
      final boolean flush =
          (queueMode & (SpeechController.QUEUE_MODE_BIT_INTERRUPT | SpeechController.QUEUE_MODE_BIT_FLUSH_ALL)) != 0;
      if (flush) {
        token++;
      }
      if (text != null && text.length() > 0 && text.charAt(0) == '\u200B') {
        return false; // a message of the translation itself
      }
      final String mode = pref(context, PREF_MODE, "off");
      if (mode.equals("off")) {
        return false;
      }
      if (text == null || text.length() < 3 || text.length() > 800) {
        return false;
      }
      final String lang = pref(context, "nika_tr_lang", "uk");
      final String original = text.toString();
      if (!needs(original, lang)) {
        if (skipLogs < 20) {
          skipLogs++;
          log("skipped, the script is not foreign: mode=" + mode + " lang=" + lang + " len=" + original.length());
        }
        return false;
      }
      log("start: mode=" + mode + " lang=" + lang + " len=" + original.length());
      final int my = token;
      final Bundle marked = speechParams == null ? new Bundle() : new Bundle(speechParams);
      marked.putBoolean(PARAM, true);
      final boolean origFirst = mode.equals("orig_first");
      final String cached = CACHE.get(original);
      if (cached != null && !origFirst) {
        log("from cache");
        deliver(c, mode, text, withLocale(cached, lang), earcons, haptics, queueMode, flags, group, marked, nonSpeechParams, startAction, rangeStartCallback, completedAction, eventId);
        return true;
      }
      WORKER.execute(
          () -> {
            final long t0 = System.currentTimeMillis();
            final String done = cached != null ? cached : translate(original);
            log("translated in " + (System.currentTimeMillis() - t0) + " ms, result " + (done == null ? "null" : "len=" + done.length()));
            if (done != null && cached == null) {
              CACHE.put(original, done);
            }
            MAIN.post(
                () -> {
                  if (flush && my != token) {
                    return; // something newer was spoken, this one is old
                  }
                  if (done == null || done.trim().isEmpty()) {
                    if (!origFirst) {
                      c.speak(text, earcons, haptics, queueMode, flags, group, marked, nonSpeechParams, startAction, rangeStartCallback, completedAction, eventId);
                    }
                    return;
                  }
                  deliver(c, mode, text, withLocale(done, lang), earcons, haptics, queueMode, flags, group, marked, nonSpeechParams, startAction, rangeStartCallback, completedAction, eventId);
                });
          });
      // The text goes on at once only in the mode "text first".
      return !origFirst;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static void deliver(
      SpeechControllerImpl c,
      String mode,
      CharSequence original,
      CharSequence translated,
      @Nullable Set<Integer> earcons,
      @Nullable Set<Integer> haptics,
      int queueMode,
      int flags,
      int group,
      Bundle marked,
      @Nullable Bundle nonSpeechParams,
      @Nullable UtteranceStartRunnable startAction,
      @Nullable UtteranceRangeStartCallback rangeStartCallback,
      @Nullable UtteranceCompleteRunnable completedAction,
      @Nullable EventId eventId) {
    if (mode.equals("orig_first")) {
      c.speak(translated, null, null, SpeechController.QUEUE_MODE_QUEUE, flags, group, marked, null, null, null, null, eventId);
      return;
    }
    if (mode.equals("trans_first")) {
      c.speak(translated, earcons, haptics, queueMode, flags, group, marked, nonSpeechParams, startAction, rangeStartCallback, null, eventId);
      c.speak(original, null, null, SpeechController.QUEUE_MODE_QUEUE, flags, group, marked, null, null, null, completedAction, eventId);
      return;
    }
    c.speak(translated, earcons, haptics, queueMode, flags, group, marked, nonSpeechParams, startAction, rangeStartCallback, completedAction, eventId);
  }
}
