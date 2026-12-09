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

package com.google.android.accessibility.utils

import android.app.ActivityManager
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings

/**
 * Nika SmartKey (version 99): the guard of the speech engine. On a weak phone Android may close the process of the
 * speech engine to free the memory (for example, on the heavy page of the sign-in to Google). Then the screen reader
 * goes on giving the text, but nobody speaks it, and it stays silent until a restart. The guard sees that a text was
 * given and no speech has started for 3.5 seconds, and connects to the engine again. It acts only after it has seen at
 * least one speech on this phone (so it never acts on a phone where it cannot see the speech), and not more often than
 * once in 20 seconds. Once a minute the diary also gets how much memory the phone has free and how much Nika takes.
 *
 * Version 100 / Nika 149: when the chosen engine failed and the screen reader went over to another one (for example to
 * Google), the guard comes back to the chosen engine (the one of the setting of Nika, or the preferred engine of the
 * system) every 30 seconds; if the chosen engine fails again soon, it waits longer (up to 10 minutes).
 *
 * Version 150 / SmartKey 101: before the first unlock after a restart the screen reader can speak with its own engine
 * (the setting "Engine before the first unlock"; only the engines that work before the unlock are listed). Right
 * after the unlock it comes back to the chosen engine. The chosen engine is now asked from the engine wrapper itself
 * (it knows the voice profiles too).
 */
object NikaTtsWatch {
  const val PREF_LOCKED = "nika_locked_tts"
  private const val GOOGLE = "com.google.android.tts"
  private const val WAIT_MS = 3500L
  private const val GAP_MS = 20000L
  private const val MEM_MS = 60000L

  private val main = Handler(Looper.getMainLooper())
  private var app: Context? = null
  private var controller: Any? = null
  @Volatile private var lastPlay = 0L
  @Volatile private var pending = 0L
  @Volatile private var seenPlay = false
  private var silentInRow = 0
  private var lastFix = 0L
  private var fixes = 0
  private val check = Runnable { check() }
  private val mem = Runnable { memory() }
  private val back = Runnable { returnToChosen() }
  private var backMs = 30000L
  private var lastReturn = 0L

  @JvmStatic
  fun onSpeak(context: Context, speechController: Any, text: CharSequence?) {
    try {
      if (app == null) start(context)
      controller = speechController
      if (!seenPlay || text.isNullOrBlank() || NikaSilence.isOn()) return
      val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
      if (am != null && (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION)) return
      val now = SystemClock.uptimeMillis()
      if (pending == 0L || pending < lastPlay) {
        pending = now
        main.removeCallbacks(check)
        // Version 151: a long text takes some engines (MultiTTS with the voices of Microsoft) longer to start.
        main.postDelayed(check, WAIT_MS + minOf(text.length * 25L, 8000L))
      }
    } catch (e: Throwable) {
      // the guard never stops the speech
    }
  }

  private fun start(context: Context) {
    val c = context.applicationContext ?: context
    app = c
    try {
      val am = c.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
      am.registerAudioPlaybackCallback(
        object : AudioManager.AudioPlaybackCallback() {
          override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            for (cfg in configs) {
              if (isSpeech(cfg.audioAttributes)) {
                lastPlay = SystemClock.uptimeMillis()
                if (!seenPlay) NikaDiag.log("tts", "the guard of the speech engine sees the speech")
                seenPlay = true
                break
              }
            }
          }
        },
        main,
      )
    } catch (e: Throwable) {
      NikaDiag.log("tts", "the guard cannot watch the sound: " + e)
    }
    main.postDelayed(mem, 5000L)
    main.postDelayed(back, if (locked(c)) 1500L else 30000L)
    try {
      val r =
        object : BroadcastReceiver() {
          override fun onReceive(ctx: Context?, intent: Intent?) {
            NikaDiag.log("tts", "the phone is unlocked: coming back to the chosen engine")
            backMs = 30000L
            lastReturn = 0L
            main.removeCallbacks(back)
            main.postDelayed(back, 1000L)
          }
        }
      val f = IntentFilter(Intent.ACTION_USER_UNLOCKED)
      if (android.os.Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, f, Context.RECEIVER_EXPORTED) else c.registerReceiver(r, f)
    } catch (e: Throwable) {
      NikaDiag.log("tts", "the unlock is not watched: " + e)
    }
  }

  /** True before the first unlock after a restart (the storage of the apps is still closed). */
  @JvmStatic
  fun locked(c: Context): Boolean =
    try {
      val um = c.getSystemService(UserManager::class.java)
      um != null && !um.isUserUnlocked
    } catch (e: Throwable) {
      false
    }

  private fun isSpeech(a: AudioAttributes?): Boolean {
    if (a == null) return false
    // Only the speech: the sounds of Nika (earcons) also go to the accessibility stream, but they are not speech.
    return a.contentType == AudioAttributes.CONTENT_TYPE_SPEECH
  }

  private fun check() {
    val p = pending
    if (p == 0L || lastPlay >= p) {
      silentInRow = 0
      return
    }
    val now = SystemClock.uptimeMillis()
    // Version 151: an engine that keeps its sound open (MultiTTS) sends no new start of the sound: ask what plays now.
    try {
      val am = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
      if (am != null && am.activePlaybackConfigurations.any { isSpeech(it.audioAttributes) }) {
        lastPlay = now
        pending = 0L
        silentInRow = 0
        return
      }
    } catch (e: Throwable) {
      // as before
    }
    // Version 151: one silence may be a slow start; the engine is connected again only after two in a row.
    silentInRow++
    if (silentInRow < 2) {
      NikaDiag.log("tts", "no speech yet " + (now - p) + " ms after the text; waiting for the next text before connecting again")
      pending = 0L
      return
    }
    silentInRow = 0
    if (now - lastFix < GAP_MS) return
    lastFix = now
    pending = 0L
    fixes++
    NikaDiag.log("tts", "silence: a text was given " + (now - p) + " ms ago and no speech started; connecting to the engine again (" + fixes + ")")
    memory()
    reconnect()
  }

  private fun wrapper(): Any? {
    val sc = controller ?: return null
    var k: Class<*>? = sc.javaClass
    while (k != null) {
      for (f in k.declaredFields) {
        if (f.type.simpleName == "FailoverTextToSpeech") {
          f.isAccessible = true
          return f.get(sc)
        }
      }
      k = k.superclass
    }
    return null
  }

  private fun engines(c: Context): Set<String> {
    val engines = HashSet<String>()
    try {
      for (r in c.packageManager.queryIntentServices(Intent("android.intent.action.TTS_SERVICE"), 0)) {
        engines.add(r.serviceInfo.packageName)
      }
    } catch (e: Throwable) {
      // skip
    }
    return engines
  }

  /** The engine the screen reader speaks with now. */
  private fun current(fo: Any, engines: Set<String>): String? {
    try {
      val f = fo.javaClass.getDeclaredField("ttsEngine")
      f.isAccessible = true
      val v = f.get(fo) as? String
      if (!v.isNullOrEmpty()) return v
    } catch (e: Throwable) {
      // the name is different: look at all the texts of the wrapper
    }
    var engine: String? = null
    for (f in fo.javaClass.declaredFields) {
      if (f.type != String::class.java) continue
      f.isAccessible = true
      val v = f.get(fo) as? String ?: continue
      if (engines.contains(v)) {
        engine = v
        if (f.name.contains("ngine")) break
      }
    }
    return engine
  }

  /**
   * The engine the person chose: before the first unlock the engine of that setting; else what the engine wrapper
   * wants (the voice profile, the setting of Nika or the preferred engine of the system); else the settings.
   */
  private fun chosen(c: Context, fo: Any?): String? {
    if (locked(c)) {
      val l =
        try {
          SharedPreferencesUtils.getSharedPreferences(c).getString(PREF_LOCKED, null)
        } catch (e: Throwable) {
          null
        }
      if (!l.isNullOrEmpty()) return l
      // Version 102 (SmartKey): the setting was never chosen -> Google speech, if it is on the phone (it works before
      // the unlock); otherwise the phone would speak with its own default engine.
      if (l == null && c.packageName.contains("smartkey") && engines(c).contains(GOOGLE)) return GOOGLE
    }
    if (fo != null) {
      try {
        val m = fo.javaClass.getDeclaredMethod("getTargetEngine")
        m.isAccessible = true
        val v = m.invoke(fo) as? String
        if (!v.isNullOrEmpty()) return v
      } catch (e: Throwable) {
        // an older wrapper: the settings below
      }
    }
    val p =
      try {
        SharedPreferencesUtils.getSharedPreferences(c).getString("pref_tts_engine", null)
      } catch (e: Throwable) {
        null
      }
    if (!p.isNullOrEmpty()) return p
    return Settings.Secure.getString(c.contentResolver, "tts_default_synth")
  }

  private fun returnToChosen() {
    main.removeCallbacks(back)
    try {
      val c = app ?: return
      val fo = wrapper() ?: return
      val engines = engines(c)
      val cur = current(fo, engines)
      val want = chosen(c, fo)
      if (want.isNullOrEmpty() || cur.isNullOrEmpty() || want == cur || !engines.contains(want)) {
        if (want == cur && SystemClock.uptimeMillis() - lastReturn > 600000L) backMs = 30000L
        return
      }
      val now = SystemClock.uptimeMillis()
      if (lastReturn > 0L && now - lastReturn < 120000L) backMs = minOf(backMs * 2, 600000L)
      lastReturn = now
      NikaDiag.log("tts", "the screen reader speaks with " + cur + ", the chosen engine is " + want + ": coming back to it")
      setEngine(fo, want)
    } catch (e: Throwable) {
      NikaDiag.log("tts", "coming back to the chosen engine failed: " + e)
    } finally {
      main.postDelayed(back, backMs)
    }
  }

  /** Connects to the speech engine again through FailoverTextToSpeech (kept by name in proguard-rules.pro). */
  private fun reconnect() {
    val c = app ?: return
    try {
      val fo = wrapper()
      if (fo == null) {
        NikaDiag.log("tts", "the engine wrapper is not found")
        return
      }
      var engine = current(fo, engines(c))
      if (engine == null) engine = Settings.Secure.getString(c.contentResolver, "tts_default_synth")
      if (engine.isNullOrEmpty()) {
        NikaDiag.log("tts", "the engine is not known")
        return
      }
      setEngine(fo, engine)
    } catch (e: Throwable) {
      NikaDiag.log("tts", "connecting again failed: " + e)
    }
  }

  private fun setEngine(fo: Any, engine: String) {
    try {
      val ms = fo.javaClass.declaredMethods
      val two =
        ms.firstOrNull {
          it.name == "setTtsEngine" && it.parameterTypes.size == 2 && it.parameterTypes[0] == String::class.java &&
            it.parameterTypes[1] == java.lang.Boolean.TYPE
        }
      if (two != null) {
        two.isAccessible = true
        two.invoke(fo, engine, true)
        NikaDiag.log("tts", "connected again to " + engine)
        return
      }
      val one = ms.firstOrNull { it.name.contains("TtsEngine", true) && it.parameterTypes.size == 1 && it.parameterTypes[0] == String::class.java }
      if (one != null) {
        one.isAccessible = true
        one.invoke(fo, engine)
        NikaDiag.log("tts", "connected again to " + engine + " (" + one.name + ")")
        return
      }
      NikaDiag.log("tts", "no way to connect again: " + ms.joinToString { it.name })
    } catch (e: Throwable) {
      NikaDiag.log("tts", "connecting to " + engine + " failed: " + e)
    }
  }

  private fun memory() {
    main.removeCallbacks(mem)
    val c = app ?: return
    try {
      val am = c.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
      if (am != null) {
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val pss = Debug.getPss() / 1024
        NikaDiag.log(
          "memory",
          "free " + mi.availMem / 1048576 + " of " + mi.totalMem / 1048576 + " MB" + (if (mi.lowMemory) ", LOW" else "") +
            "; Nika takes " + pss + " MB; light mode " + (if (NikaLight.isOn(c)) "on" else "off"),
        )
      }
    } catch (e: Throwable) {
      // skip
    }
    main.postDelayed(mem, MEM_MS)
  }
}

/** Nika SmartKey (version 99): the light mode for weak phones (by itself when the phone has up to 3 GB of memory). */
object NikaLight {
  const val PREF = "nika_light"
  private var auto: Boolean? = null

  @JvmStatic
  fun isOn(context: Context): Boolean {
    val v =
      try {
        SharedPreferencesUtils.getSharedPreferences(context).getString(PREF, "auto") ?: "auto"
      } catch (e: Throwable) {
        "auto"
      }
    if (v == "on") return true
    if (v == "off") return false
    var a = auto
    if (a == null) {
      a =
        try {
          val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
          val mi = ActivityManager.MemoryInfo()
          am.getMemoryInfo(mi)
          mi.totalMem in 1..(3300L * 1048576)
        } catch (e: Throwable) {
          false
        }
      auto = a
    }
    return a
  }

  /** What the light mode turns off in the settings: the speech of the keyboard keys prepared in advance. */
  @JvmStatic
  fun apply(context: Context) {
    try {
      if (!isOn(context)) return
      val prefs = SharedPreferencesUtils.getSharedPreferences(context)
      if (prefs.getBoolean("pref_cache_keyboard_keys", false)) {
        prefs.edit().putBoolean("pref_cache_keyboard_keys", false).apply()
        NikaDiag.log("memory", "light mode: the keys are not prepared in advance")
      }
    } catch (e: Throwable) {
      // skip
    }
  }
}
