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

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika: go to the last used app, a list of the recent apps with steps, the volume of the speech, the reset of the speech
 * settings and (for the button phone) the lock of the touch screen.
 */
object NikaV129Actions {
  const val LAST_APP = "nika_last_app"
  const val RESET_SPEECH = "nika_reset_speech"
  const val SPEECH_VOL_UP = "nika_speech_vol_up"
  const val SPEECH_VOL_DOWN = "nika_speech_vol_down"
  const val RECENT_NEXT = "nika_recent_next"
  const val RECENT_PREV = "nika_recent_prev"
  const val TOUCH_LOCK = "nika_touch_lock"
  const val PREF_TOUCH_SIGNAL = "nika_touchlock_signal"

  private val ALL =
    setOf(LAST_APP, RESET_SPEECH, SPEECH_VOL_UP, SPEECH_VOL_DOWN, RECENT_NEXT, RECENT_PREV, TOUCH_LOCK)

  private val handler = Handler(Looper.getMainLooper())

  @JvmStatic fun isAction(value: String?): Boolean = value != null && value in ALL

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    try {
      when (value) {
        LAST_APP -> lastApp(service)
        RESET_SPEECH -> resetSpeech(service)
        SPEECH_VOL_UP -> speechVolume(service, true)
        SPEECH_VOL_DOWN -> speechVolume(service, false)
        RECENT_NEXT -> recentStep(service, true)
        RECENT_PREV -> recentStep(service, false)
        TOUCH_LOCK -> toggleTouchLock(service)
        else -> return false
      }
    } catch (e: RuntimeException) {
      // skip
    }
    return true
  }

  private fun say(service: TalkBackService, text: String) {
    service.speechController.speak(
      text,
      SpeechController.QUEUE_MODE_FLUSH_ALL,
      FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
      null,
      Performance.EVENT_ID_UNTRACKED,
    )
  }

  /** Two quick calls of "Recent apps" bring the previous app to the front. */
  private fun lastApp(service: TalkBackService) {
    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
    handler.postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) }, 400L)
  }

  /** The speed, the pitch and the volume of the speech go back to the standard values. */
  private fun resetSpeech(service: TalkBackService) {
    val prefs = SharedPreferencesUtils.getSharedPreferences(service)
    val editor = prefs.edit()
    for (name in arrayOf("pref_speech_rate_key", "pref_speech_pitch_key", "pref_speech_volume_key", "pref_voice_profile_key")) {
      val id = service.resources.getIdentifier(name, "string", service.packageName)
      if (id != 0) editor.remove(service.getString(id))
    }
    editor.apply()
    say(service, service.getString(R.string.nika_speech_reset_done))
  }

  // ------------------------------------------------------------ volume of the speech

  /** The volume of the speech goes up or down by 10 per cent; the way the screen reader stores it (a number or a text) is kept. */
  private fun speechVolume(service: TalkBackService, up: Boolean) {
    val id = service.resources.getIdentifier("pref_speech_volume_key", "string", service.packageName)
    if (id == 0) {
      say(service, service.getString(R.string.nika_speech_vol_missing))
      return
    }
    val key = service.getString(id)
    val prefs: SharedPreferences = SharedPreferencesUtils.getSharedPreferences(service)
    val stored: Any? = prefs.all[key]
    var scaleOne = false
    val current: Int =
      when (stored) {
        is Int -> stored
        is Float -> {
          scaleOne = stored <= 1.0f
          if (scaleOne) Math.round(stored * 100f) else Math.round(stored)
        }
        is Long -> stored.toInt()
        is String -> {
          val f = stored.toFloatOrNull() ?: 100f
          scaleOne = f <= 1.0f && stored.contains('.')
          if (scaleOne) Math.round(f * 100f) else Math.round(f)
        }
        else -> 100
      }
    val next = (current + (if (up) 10 else -10)).coerceIn(0, 100)
    // The screen reader reads this setting as a text, so it is always written as a text (a number would break its start).
    val editor = prefs.edit()
    editor.remove(key)
    editor.putString(key, next.toString())
    editor.apply()
    say(service, service.getString(R.string.nika_speech_vol_now, next))
  }

  /**
   * Called at the start of the service: a number written by an earlier version in the place of the text of the speech volume
   * is turned into a text, otherwise the screen reader stops at its start.
   */
  @JvmStatic
  fun healPrefs(context: Context) {
    try {
      val id = context.resources.getIdentifier("pref_speech_volume_key", "string", context.packageName)
      if (id == 0) return
      val key = context.getString(id)
      val prefs = SharedPreferencesUtils.getSharedPreferences(context)
      val v = prefs.all[key] ?: return
      if (v is String) return
      val number =
        when (v) {
          is Int -> v
          is Long -> v.toInt()
          is Float -> if (v <= 1.0f) Math.round(v * 100f) else Math.round(v)
          else -> 100
        }
      prefs.edit().remove(key).putString(key, number.toString()).commit()
    } catch (e: Throwable) {
      // skip
    }
  }

  // ------------------------------------------------------------ recent apps

  private val history = ArrayList<String>()
  private var browseIndex = 0
  private var browsing = false
  private var browseEnd: Runnable? = null
  private val launchable = HashMap<String, Boolean>()

  /** Called for every accessibility event: remembers the order in which the apps were used. */
  @JvmStatic
  fun onEvent(service: TalkBackService, event: AccessibilityEvent?) {
    try {
      if (event == null || browsing || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
      val pkg = event.packageName?.toString() ?: return
      if (pkg == service.packageName || pkg == "com.android.systemui") return
      val ok =
        launchable.getOrPut(pkg) { service.packageManager.getLaunchIntentForPackage(pkg) != null }
      if (!ok) return
      if (history.isNotEmpty() && history[0] == pkg) return
      history.remove(pkg)
      history.add(0, pkg)
      while (history.size > 20) history.removeAt(history.size - 1)
    } catch (e: RuntimeException) {
      // skip
    }
  }

  /** The package of the app that is on the screen now (the first in the list), or an empty text. */
  @JvmStatic fun currentApp(): String = if (history.isNotEmpty()) history[0] else ""

  /** A step through the recent apps: forward goes to an older app, back to a newer one; the app is opened and named. */
  private fun recentStep(service: TalkBackService, forward: Boolean) {
    if (history.size < 2) {
      say(service, service.getString(R.string.nika_recent_none))
      return
    }
    if (!browsing) browseIndex = 0
    browsing = true
    browseIndex = (browseIndex + (if (forward) 1 else -1) + history.size) % history.size
    val pkg = history[browseIndex]
    browseEnd?.let { handler.removeCallbacks(it) }
    val end = Runnable {
      browsing = false
      if (browseIndex in history.indices) {
        val p = history.removeAt(browseIndex)
        history.add(0, p)
      }
    }
    browseEnd = end
    handler.postDelayed(end, 4000L)
    val pm = service.packageManager
    val label =
      try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
      } catch (e: Exception) {
        pkg
      }
    val intent = pm.getLaunchIntentForPackage(pkg)
    if (intent != null) {
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      service.startActivity(intent)
    }
    say(service, service.getString(R.string.nika_recent_now, label, browseIndex + 1, history.size))
  }

  // ------------------------------------------------------------ lock of the touch screen

  private var lockView: View? = null
  private var lastSignalAt = 0L

  private fun toggleTouchLock(service: TalkBackService) {
    val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val old = lockView
    if (old != null) {
      try {
        wm.removeView(old)
      } catch (e: RuntimeException) {
        // already gone
      }
      lockView = null
      say(service, service.getString(R.string.nika_touchlock_off))
      return
    }
    val view =
      object : View(service) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
          if (event.actionMasked == MotionEvent.ACTION_DOWN) touchSignal(service)
          return true
        }

        override fun onHoverEvent(event: MotionEvent): Boolean {
          if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) touchSignal(service)
          return true
        }
      }
    view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    val params =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      )
    wm.addView(view, params)
    lockView = view
    say(service, service.getString(R.string.nika_touchlock_on))
  }

  /** The touch screen is locked and was touched: a short signal (the voice, the sound or both). */
  private fun touchSignal(service: TalkBackService) {
    val now = SystemClock.uptimeMillis()
    if (now - lastSignalAt < 1500L) return
    lastSignalAt = now
    val how =
      try {
        SharedPreferencesUtils.getSharedPreferences(service).getString(PREF_TOUCH_SIGNAL, "both") ?: "both"
      } catch (e: RuntimeException) {
        "both"
      }
    if (how == "sound" || how == "both") {
      try {
        val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
        tone.startTone(ToneGenerator.TONE_PROP_NACK, 250)
        handler.postDelayed({ tone.release() }, 600L)
      } catch (e: RuntimeException) {
        // skip
      }
    }
    if (how == "voice" || how == "both") {
      say(service, service.getString(R.string.nika_touchlock_touched))
    }
  }
}
