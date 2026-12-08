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

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.TypedValue
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.NikaSilence
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika: "Hold touch on the focused element" (version 135).
 *
 * The first use waits until the gesture of the user is fully over (otherwise Android takes the new finger for a part of
 * that gesture and the app gets no press), puts a finger on the element in focus (the record button of a voice message in
 * Telegram), keeps it there about a second, slides it about 1 cm up (this locks the recording in Telegram and WhatsApp)
 * and lifts it. The recording goes on, and the screen is free. The second use presses "Send" (the nearest button with
 * this name, or the same point, where the send button of the locked recording is).
 *
 * A touch of the screen before the lock cancels the held finger (Android does so), then Nika says that the hold is broken.
 * From the moment the finger is put until 1.5 seconds after Send, Nika is silent and the focus does not jump (so her
 * voice does not get into the message); then the focus goes back to the record button.
 */
object NikaHoldFocus {
  const val ACTION = "nika_hold_focus"

  const val PREF_MINUTES = "nika_holdfocus_minutes"
  private const val DEFAULT_MINUTES = 3

  /** Send is looked for not farther than this from the record button, in millimetres. */
  private const val SEND_MAX_MM = 30f
  /** After Send or the lift, Nika stays silent this long (the end of the recording), then the focus is put back. */
  private const val AFTER_SEND_MS = 1500L
  /** A pause after the end of the gesture of the user, before the finger is put. */
  private const val AFTER_GESTURE_MS = 300L
  /** If the end of the gesture is not reported, the finger is put after this time. */
  private const val WAIT_END_MAX_MS = 2000L
  /** How long the finger is held still before it slides up. */
  private const val HOLD_BEFORE_LOCK_MS = 1300L
  /** How long the slide up lasts. */
  private const val SLIDE_MS = 500L
  /** How long the finger stays at the top before it is lifted. */
  private const val TOP_MS = 400L
  /**
   * How far up the finger slides, in millimetres. Version 141: 12 mm, a fast slide and a short stay at the top sometimes
   * did not lock the recording in Telegram, and the lift sent a message of one second; now it is longer and slower.
   */
  private const val LOCK_MM = 20f

  /**
   * Version 148: WhatsApp. Its lock is higher than in Telegram, and a short fast slide did not reach it: the button was
   * held a second and let go. In WhatsApp (and WhatsApp Business) the slide is longer and slower, the finger stays longer
   * at the top, and before the lift Nika looks whether "Send" has appeared (the recording is locked); if not, the finger
   * slides higher, up to RETRIES times.
   */
  const val PREF_LOCK_MM = "nika_holdfocus_lock_mm"
  private const val WA_LOCK_MM = 45f
  private const val WA_SLIDE_MS = 900L
  private const val WA_TOP_MS = 700L
  private const val RETRY_MM = 12f
  private const val RETRY_SLIDE_MS = 400L
  private const val RETRIES = 2

  private enum class State { IDLE, WAITING, DOWN, SLIDING, LOCKED }

  private val handler = Handler(Looper.getMainLooper())
  private var state = State.IDLE
  private var stroke: GestureDescription.StrokeDescription? = null
  private var x = 0f
  private var y = 0f
  private var topY = 0f
  /** Where the held finger of Nika is now (the next part of the stroke must start there). */
  private var endY = 0f
  private var pkg: CharSequence? = null
  /** The name of the element that was held (the record button), to put the focus back on it. */
  private var label: String = ""
  private var svc: TalkBackService? = null
  /** Whether a finger of the user is on the screen (by the touch interaction events). */
  private var touching = false
  /** Version 148: the hold is in WhatsApp, and how many times the finger has slid higher. */
  private var wa = false
  private var tries = 0
  /** Each start gets a new number, so that the callbacks of an old hold do nothing. */
  private var serial = 0

  private val limit = Runnable { onLimit() }
  private val begin = Runnable { putFinger() }
  private val slide = Runnable { slideUp() }
  private val after = Runnable { afterEnd() }
  private val press = Runnable { pressDown() }
  private val directEnd = Runnable { directOff() }

  // Version 136: the finger of Nika went through the touch exploration (the diary showed hover events, Telegram got no
  // press). Now, while it is held, its place is a pass-through region (Android 11 and newer) or the touch exploration is
  // off for a moment (Android 8-10): then it is a real press for the app.
  private var directRegion = false
  private var directNoExplore = false

  private fun mmPx(service: TalkBackService, mm: Float): Float =
    try {
      TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM, mm, service.resources.displayMetrics)
    } catch (e: RuntimeException) {
      mm * 16f
    }

  private fun directOn(service: TalkBackService, left: Float, top: Float, right: Float, bottom: Float) {
    handler.removeCallbacks(directEnd)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      try {
        val region = Region(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
        service.setTouchExplorationPassthroughRegion(android.view.Display.DEFAULT_DISPLAY, region)
        service.setGestureDetectionPassthroughRegion(android.view.Display.DEFAULT_DISPLAY, region)
        directRegion = true
        NikaDiag.log("holdfocus", "a real press is allowed in " + region.bounds.toShortString())
        return
      } catch (e: RuntimeException) {
        NikaDiag.log("holdfocus", "the pass-through region failed: " + e)
      }
    }
    try {
      val info = service.serviceInfo ?: return
      val flag = AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
      if ((info.flags and flag) != 0) {
        info.flags = info.flags and flag.inv()
        service.serviceInfo = info
        directNoExplore = true
        NikaDiag.log("holdfocus", "the touch exploration is off for the press")
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("holdfocus", "the touch exploration could not be turned off: " + e)
    }
  }

  private fun directOff() {
    handler.removeCallbacks(directEnd)
    val service = svc ?: return
    if (directRegion) {
      directRegion = false
      try {
        service.setTouchExplorationPassthroughRegion(android.view.Display.DEFAULT_DISPLAY, Region())
        service.setGestureDetectionPassthroughRegion(android.view.Display.DEFAULT_DISPLAY, Region())
      } catch (e: RuntimeException) {
        // skip
      }
      NikaDiag.log("holdfocus", "the pass-through region is removed")
    }
    if (directNoExplore) {
      directNoExplore = false
      try {
        val info = service.serviceInfo
        if (info != null) {
          info.flags = info.flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
          service.serviceInfo = info
        }
      } catch (e: RuntimeException) {
        // skip
      }
      NikaDiag.log("holdfocus", "the touch exploration is on again")
    }
  }

  /** The direct press ends a bit later, so that the last events of the finger still go to the app. */
  private fun directOffLater() {
    handler.removeCallbacks(directEnd)
    handler.postDelayed(directEnd, 400L)
  }

  /** Nika is silent and the focus does not jump while her finger holds or the recording goes. */
  private fun silenceOn(service: TalkBackService) {
    handler.removeCallbacks(after)
    NikaSilence.nikaFinger = true
    NikaSilence.hold = true
    try {
      service.speechController.interrupt(false)
    } catch (e: RuntimeException) {
      // skip
    }
    NikaDiag.log("holdfocus", "the speech and the moving of the focus are off")
  }

  private fun silenceOff() {
    handler.removeCallbacks(after)
    if (NikaSilence.nikaFinger) {
      NikaSilence.nikaFinger = false
      NikaSilence.hold = false
      NikaDiag.log("holdfocus", "the speech and the moving of the focus are on")
    }
  }

  /** The recording is over: the speech is back and the focus goes back to the record button (not to a message). */
  private fun afterEnd() {
    silenceOff()
    val service = svc ?: return
    val node = findBack(service)
    if (node == null) {
      NikaDiag.log("holdfocus", "the record button is not found, the focus stays")
      return
    }
    if (node.isAccessibilityFocused) {
      NikaDiag.log("holdfocus", "the focus is already on \"" + name(node) + "\"")
      return
    }
    val ok = try { node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) } catch (e: RuntimeException) { false }
    NikaDiag.log("holdfocus", "the focus is put back on \"" + name(node) + "\": " + ok)
  }

  private fun name(n: AccessibilityNodeInfo): String =
    ((n.contentDescription ?: n.text ?: "").toString()).trim()

  /** The held element by its name, or else the nearest element that can be pressed, in the same app. */
  private fun findBack(service: TalkBackService): AccessibilityNodeInfo? {
    var byName: AccessibilityNodeInfo? = null
    var near: AccessibilityNodeInfo? = null
    val far =
      try {
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM, 15f, service.resources.displayMetrics)
      } catch (e: RuntimeException) {
        200f
      }
    var bestD = far * far
    val r = Rect()
    try {
      for (w in service.windows) {
        val root = w.root ?: continue
        if (pkg != null && root.packageName != pkg) continue
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var count = 0
        while (stack.isNotEmpty() && count < 3000) {
          val n = stack.removeLast()
          count++
          if (n.isVisibleToUser) {
            if (byName == null && label.isNotEmpty() && name(n) == label) byName = n
            if (n.isClickable || n.isFocusable) {
              n.getBoundsInScreen(r)
              if (!r.isEmpty) {
                val dx = r.exactCenterX() - x
                val dy = r.exactCenterY() - y
                val d = dx * dx + dy * dy
                if (d < bestD) {
                  bestD = d
                  near = n
                }
              }
            }
          }
          for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("holdfocus", "the search of the record button failed: " + e)
    }
    return byName ?: near
  }

  @JvmStatic
  fun toggle(service: TalkBackService) {
    svc = service
    when (state) {
      State.IDLE -> prepare(service)
      State.WAITING -> {
        handler.removeCallbacks(begin)
        handler.removeCallbacks(press)
        directOff()
        silenceOff()
        state = State.IDLE
        NikaDiag.log("holdfocus", "the start is cancelled: the action was used again")
        say(service, service.getString(R.string.nika_hold_focus_off))
      }
      State.DOWN, State.SLIDING -> lift("the action was used again")
      State.LOCKED -> send(service, "the action was used again")
    }
  }

  private fun focused(service: TalkBackService): AccessibilityNodeInfo? {
    try {
      service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)?.let { return it }
    } catch (e: RuntimeException) {
      // look in the windows
    }
    try {
      for (w in service.windows) {
        val n = w.root?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        if (n != null) return n
      }
    } catch (e: RuntimeException) {
      // nothing
    }
    return null
  }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun vibrate(service: TalkBackService, ms: Long) {
    // A short vibration instead of speech: the speech would be recorded into the voice message.
    try {
      val v = service.getSystemService(Vibrator::class.java)
      v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    } catch (e: RuntimeException) {
      // skip
    }
  }

  /** After how long a forgotten hold or recording is ended (the setting is from 1 minute to 5 hours). */
  private fun limitMs(service: TalkBackService): Long {
    val minutes =
      try {
        com.google.android.accessibility.utils.SharedPreferencesUtils.getSharedPreferences(service)
          .getInt(PREF_MINUTES, DEFAULT_MINUTES)
      } catch (e: RuntimeException) {
        DEFAULT_MINUTES
      }
    return minutes.coerceIn(1, 300) * 60_000L
  }

  /** Step 1: remember the point and wait until the gesture of the user is over. */
  private fun prepare(service: TalkBackService) {
    val node = focused(service)
    val r = Rect()
    node?.getBoundsInScreen(r)
    if (node == null || r.isEmpty) {
      say(service, service.getString(R.string.nika_hold_focus_none))
      return
    }
    x = r.exactCenterX()
    y = r.exactCenterY()
    pkg = node.packageName
    label = name(node)
    wa = isWhatsApp(pkg)
    tries = 0
    val lockMm = lockMm(service)
    val mm =
      try {
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM, lockMm, service.resources.displayMetrics)
      } catch (e: RuntimeException) {
        lockMm * 7.5f
      }
    topY = (y - mm).coerceAtLeast(1f)
    NikaDiag.log("holdfocus", "the app is " + pkg + ", the slide up is " + lockMm.toInt() + " mm" + (if (wa) " (WhatsApp)" else ""))
    serial++
    state = State.WAITING
    handler.removeCallbacks(begin)
    if (touching) {
      NikaDiag.log("holdfocus", "waiting for the end of the gesture, the point is " + x.toInt() + "," + y.toInt())
      handler.postDelayed(begin, WAIT_END_MAX_MS)
    } else {
      NikaDiag.log("holdfocus", "the gesture is over, the point is " + x.toInt() + "," + y.toInt())
      handler.postDelayed(begin, AFTER_GESTURE_MS)
    }
  }

  private fun callback(n: Int, what: String, onDone: (() -> Unit)?): AccessibilityService.GestureResultCallback =
    object : AccessibilityService.GestureResultCallback() {
      override fun onCompleted(gestureDescription: GestureDescription?) {
        if (n != serial) return
        NikaDiag.log("holdfocus", what + ": done")
        onDone?.invoke()
      }

      override fun onCancelled(gestureDescription: GestureDescription?) {
        if (n != serial) return
        NikaDiag.log("holdfocus", what + ": cancelled by Android (most often a touch of the screen)")
        broken()
      }
    }

  /** Step 2: the finger is put on the element and stays there. */
  private fun putFinger() {
    val service = svc ?: return
    if (state != State.WAITING) return
    silenceOn(service)
    val w = mmPx(service, 8f)
    // in WhatsApp the finger may slide higher (the retries), so the region of the direct press is higher too
    val extra = if (wa) mmPx(service, RETRY_MM * RETRIES) else 0f
    directOn(service, x - w, (topY - w - extra).coerceAtLeast(0f), x + w, y + w)
    // the system needs a moment to take the region
    handler.removeCallbacks(press)
    handler.postDelayed(press, 150L)
  }

  private fun pressDown() {
    val service = svc ?: return
    if (state != State.WAITING) return
    val path = Path()
    path.moveTo(x, y)
    val s = GestureDescription.StrokeDescription(path, 0L, 100L, true)
    val n = serial
    val ok =
      try {
        service.dispatchGesture(
          GestureDescription.Builder().addStroke(s).build(),
          callback(n, "the finger is put", null),
          handler,
        )
      } catch (e: RuntimeException) {
        NikaDiag.log("holdfocus", "the finger is not put: " + e)
        false
      }
    if (!ok) {
      state = State.IDLE
      silenceOff()
      directOff()
      say(service, service.getString(R.string.nika_hold_focus_none))
      return
    }
    stroke = s
    endY = y
    state = State.DOWN
    handler.removeCallbacks(limit)
    handler.postDelayed(limit, limitMs(service))
    NikaDiag.log("holdfocus", "the finger is held on the focused element at " + x.toInt() + "," + y.toInt())
    vibrate(service, 40L)
    handler.removeCallbacks(slide)
    handler.postDelayed(slide, HOLD_BEFORE_LOCK_MS)
  }

  /** Step 3: the finger slides up (the lock of the recording), stays a moment and is lifted. */
  private fun slideUp() {
    val service = svc ?: return
    val prev = stroke ?: return
    if (state != State.DOWN) return
    val path = Path()
    path.moveTo(x, y)
    path.lineTo(x, topY)
    val n = serial
    val s =
      try {
        prev.continueStroke(path, 0L, if (wa) WA_SLIDE_MS else SLIDE_MS, true)
      } catch (e: RuntimeException) {
        NikaDiag.log("holdfocus", "the slide up is not possible: " + e)
        lift("the slide up is not possible")
        return
      }
    state = State.SLIDING
    stroke = s
    endY = topY
    NikaDiag.log("holdfocus", "the finger slides up to " + x.toInt() + "," + topY.toInt())
    val ok =
      try {
        service.dispatchGesture(
          GestureDescription.Builder().addStroke(s).build(),
          callback(n, "the slide up") { if (wa) holdTop(n) else liftAtTop(n) },
          handler,
        )
      } catch (e: RuntimeException) {
        false
      }
    if (!ok) broken()
  }

  private fun liftAtTop(n: Int) {
    val service = svc ?: return
    val prev = stroke ?: return
    if (state != State.SLIDING || n != serial) return
    val path = Path()
    path.moveTo(x, topY)
    val s =
      try {
        prev.continueStroke(path, 0L, TOP_MS, false)
      } catch (e: RuntimeException) {
        NikaDiag.log("holdfocus", "the lift is not possible: " + e)
        broken()
        return
      }
    stroke = null
    val ok =
      try {
        service.dispatchGesture(
          GestureDescription.Builder().addStroke(s).build(),
          callback(n, "the finger is lifted at the top") {
            state = State.LOCKED
            directOffLater()
            NikaDiag.log("holdfocus", "the recording should be locked now; the action again presses Send")
            vibrate(service, 40L)
          },
          handler,
        )
      } catch (e: RuntimeException) {
        false
      }
    if (!ok) broken()
  }

  private fun isWhatsApp(p: CharSequence?): Boolean {
    val s = p?.toString() ?: return false
    return s == "com.whatsapp" || s == "com.whatsapp.w4b"
  }

  /** The length of the slide up: the setting, or by itself (WhatsApp 45 mm, the others 20 mm). */
  private fun lockMm(service: TalkBackService): Float {
    val v =
      try {
        com.google.android.accessibility.utils.SharedPreferencesUtils.getSharedPreferences(service)
          .getString(PREF_LOCK_MM, "0")
          ?.toFloatOrNull() ?: 0f
      } catch (e: RuntimeException) {
        0f
      }
    if (v > 0f) return v.coerceIn(10f, 80f)
    return if (wa) WA_LOCK_MM else LOCK_MM
  }

  /** WhatsApp: the finger stays at the top (still pressed), then Nika checks the lock. */
  private fun holdTop(n: Int) {
    val service = svc ?: return
    val prev = stroke ?: return
    if (state != State.SLIDING || n != serial) return
    val path = Path()
    path.moveTo(x, topY)
    val s =
      try {
        prev.continueStroke(path, 0L, WA_TOP_MS, true)
      } catch (e: RuntimeException) {
        NikaDiag.log("holdfocus", "the stay at the top is not possible: " + e)
        liftAtTop(n)
        return
      }
    stroke = s
    val ok =
      try {
        service.dispatchGesture(
          GestureDescription.Builder().addStroke(s).build(),
          callback(n, "the stay at the top") { checkTop(n) },
          handler,
        )
      } catch (e: RuntimeException) {
        false
      }
    if (!ok) broken()
  }

  /** WhatsApp: "Send" is there, so the recording is locked and the finger is lifted; if not, it slides higher. */
  private fun checkTop(n: Int) {
    val service = svc ?: return
    val prev = stroke ?: return
    if (state != State.SLIDING || n != serial) return
    val sendNode = findSend(service)
    if (sendNode != null || tries >= RETRIES) {
      NikaDiag.log(
        "holdfocus",
        if (sendNode != null) "Send (\"" + name(sendNode) + "\") is seen: the recording is locked"
        else "Send is not seen after " + tries + " slides higher, the finger is lifted",
      )
      liftAtTop(n)
      return
    }
    tries++
    val newTop = (topY - mmPx(service, RETRY_MM)).coerceAtLeast(1f)
    val path = Path()
    path.moveTo(x, topY)
    path.lineTo(x, newTop)
    val s =
      try {
        prev.continueStroke(path, 0L, RETRY_SLIDE_MS, true)
      } catch (e: RuntimeException) {
        NikaDiag.log("holdfocus", "the slide higher is not possible: " + e)
        liftAtTop(n)
        return
      }
    stroke = s
    topY = newTop
    endY = newTop
    NikaDiag.log("holdfocus", "Send is not seen, the finger slides higher (" + tries + ") to " + x.toInt() + "," + newTop.toInt())
    val ok =
      try {
        service.dispatchGesture(
          GestureDescription.Builder().addStroke(s).build(),
          callback(n, "the slide higher") { holdTop(n) },
          handler,
        )
      } catch (e: RuntimeException) {
        false
      }
    if (!ok) broken()
  }

  /** The finger is lifted where it was put (the second use before the lock, or the time limit). */
  private fun lift(why: String) {
    val service = svc
    val prev = stroke
    handler.removeCallbacks(slide)
    handler.removeCallbacks(limit)
    stroke = null
    state = State.IDLE
    serial++
    if (service == null || prev == null) {
      silenceOff()
      return
    }
    val path = Path()
    path.moveTo(x, endY)
    try {
      service.dispatchGesture(
        GestureDescription.Builder().addStroke(prev.continueStroke(path, 0L, 100L, false)).build(),
        null,
        null,
      )
    } catch (e: RuntimeException) {
      // the finger is already gone
    }
    NikaDiag.log("holdfocus", "the finger is lifted: " + why)
    directOffLater()
    vibrate(service, 40L)
    handler.removeCallbacks(after)
    handler.postDelayed(after, AFTER_SEND_MS)
  }

  /** Android has cancelled the held finger (usually a touch of the screen): the recording is most likely deleted. */
  private fun broken() {
    val service = svc
    handler.removeCallbacks(slide)
    handler.removeCallbacks(limit)
    handler.removeCallbacks(begin)
    stroke = null
    state = State.IDLE
    serial++
    NikaDiag.log("holdfocus", "the hold is broken")
    handler.removeCallbacks(press)
    directOff()
    silenceOff()
    if (service != null) say(service, service.getString(R.string.nika_hold_focus_broken))
  }

  private val SEND_WORDS =
    listOf("отправить", "надіслати", "надослати", "send", "адправіць", "wyślij", "wyslij")

  private fun isSend(n: AccessibilityNodeInfo): Boolean {
    val t = ((n.contentDescription ?: "").toString() + " " + (n.text ?: "").toString()).lowercase()
    return SEND_WORDS.any { t.contains(it) }
  }

  /** The nearest visible "Send" in the window of the app where the recording goes. */
  private fun findSend(service: TalkBackService): AccessibilityNodeInfo? {
    var best: AccessibilityNodeInfo? = null
    val far =
      try {
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM, SEND_MAX_MM, service.resources.displayMetrics)
      } catch (e: RuntimeException) {
        400f
      }
    var bestD = far * far
    val r = Rect()
    try {
      for (w in service.windows) {
        val root = w.root ?: continue
        if (pkg != null && root.packageName != pkg) continue
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var count = 0
        while (stack.isNotEmpty() && count < 3000) {
          val n = stack.removeLast()
          count++
          if (n.isVisibleToUser && isSend(n)) {
            n.getBoundsInScreen(r)
            if (!r.isEmpty) {
              val dx = r.exactCenterX() - x
              val dy = r.exactCenterY() - y
              val d = dx * dx + dy * dy
              if (d < bestD) {
                bestD = d
                best = n
              }
            }
          }
          for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("holdfocus", "the search of Send failed: " + e)
    }
    return best
  }

  private fun tapAt(service: TalkBackService, px: Float, py: Float) {
    val w = mmPx(service, 6f)
    directOn(service, px - w, py - w, px + w, py + w)
    handler.postDelayed({ tapNow(service, px, py) }, 150L)
  }

  private fun tapNow(service: TalkBackService, px: Float, py: Float) {
    val path = Path()
    path.moveTo(px, py)
    directOffLater()
    try {
      service.dispatchGesture(
        GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 60L)).build(),
        null,
        null,
      )
    } catch (e: RuntimeException) {
      NikaDiag.log("holdfocus", "the tap failed: " + e)
    }
  }

  /** Step 4: the second use presses Send. */
  private fun send(service: TalkBackService, why: String) {
    handler.removeCallbacks(limit)
    state = State.IDLE
    serial++
    val node = findSend(service)
    var done = false
    if (node != null) {
      val sendName = name(node)
      var target: AccessibilityNodeInfo? = node
      while (target != null && !target.isClickable) target = target.parent
      if (target != null) {
        done = try { target.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (e: RuntimeException) { false }
      }
      if (!done) {
        val r = Rect()
        node.getBoundsInScreen(r)
        tapAt(service, r.exactCenterX(), r.exactCenterY())
        done = true
        NikaDiag.log("holdfocus", "Send (\"" + sendName + "\") is tapped at " + r.centerX() + "," + r.centerY() + ": " + why)
      } else {
        NikaDiag.log("holdfocus", "Send (\"" + sendName + "\") is pressed: " + why)
      }
    }
    if (!done) {
      tapAt(service, x, y)
      NikaDiag.log("holdfocus", "no Send is found, the point " + x.toInt() + "," + y.toInt() + " is tapped: " + why)
    }
    // No speech here: it could still get into the message. A vibration, and after a pause the focus goes back.
    vibrate(service, 40L)
    handler.removeCallbacks(after)
    handler.postDelayed(after, AFTER_SEND_MS)
  }

  private fun onLimit() {
    val service = svc ?: return
    when (state) {
      State.DOWN, State.SLIDING -> lift("the time limit")
      State.LOCKED -> send(service, "the time limit")
      else -> silenceOff()
    }
  }

  /** Tracks whether a finger of the user is on the screen; after the end of the gesture the finger of Nika is put. */
  @JvmStatic
  fun onEvent(e: AccessibilityEvent?) {
    if (e == null) return
    when (e.eventType) {
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_START -> touching = true
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_END -> {
        touching = false
        if (state == State.WAITING) {
          handler.removeCallbacks(begin)
          handler.postDelayed(begin, AFTER_GESTURE_MS)
          NikaDiag.log("holdfocus", "the gesture is over")
        }
      }
    }
  }
}
