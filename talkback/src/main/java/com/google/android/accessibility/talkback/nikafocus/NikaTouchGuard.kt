/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.nikafocus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.watch.NikaWatch
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika 843: the phone goes dark at the ear while a finger is still on the screen, and the end of that touch never comes. After
 * the call Nika goes on waiting for the finger to be lifted: no swipe and no double tap work until Nika is turned off and on.
 * Here the same is done without turning Nika off: the listening to the touches is stopped and started again. It is done after
 * every call, when the screen goes dark with a touch that has not ended, and when touches come but no gesture does.
 * After a call the focus also returns to the item where it was.
 */
object NikaTouchGuard {
  const val ACTION = "nika_touch_restart"

  private const val ORPHANS = 3
  private const val ORPHANS_MS = 10_000L
  private const val QUIET_MS = 3000L

  private val handler = Handler(Looper.getMainLooper())
  private var service: TalkBackService? = null

  private var openSince = 0L
  // The screen went dark while the touch was open: its end will not come.
  private var wentDark = false
  private var orphans = 0
  private var orphanAt = 0L
  private var screenOff = false
  private var goodTouches = 0
  private var lastRestart = 0L

  private var inCall = false
  private var callEndedAt = 0L
  private var touchedAfterCall = false
  private var quietUntil = 0L
  private var before: AccessibilityEvent? = null

  // ------------------------------------------------------------------ start and stop

  private val screen =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_SCREEN_OFF) onScreenOff() else if (intent.action == Intent.ACTION_SCREEN_ON) onScreenOn()
      }
    }

  // An object of an interface of Android 12, so it is made only there.
  private var modeListener: Any? = null

  @JvmStatic
  fun start(s: TalkBackService) {
    if (NikaWatch.isWatch() || service === s) return
    service?.let { stop(it) }
    service = s
    reset()
    inCall = false
    try {
      val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
      filter.addAction(Intent.ACTION_SCREEN_ON)
      s.registerReceiver(screen, filter)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val listener = AudioManager.OnModeChangedListener { mode -> onMode(mode) }
        s.getSystemService(AudioManager::class.java)?.addOnModeChangedListener(s.mainExecutor, listener)
        modeListener = listener
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("guard", "not started: $e")
    }
  }

  @JvmStatic
  fun stop(s: TalkBackService) {
    if (service !== s) return
    service = null
    handler.removeCallbacksAndMessages(null)
    before = null
    try {
      s.unregisterReceiver(screen)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (modeListener as? AudioManager.OnModeChangedListener)?.let {
          s.getSystemService(AudioManager::class.java)?.removeOnModeChangedListener(it)
        }
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("guard", "not stopped: $e")
    }
    modeListener = null
  }

  private fun reset() {
    openSince = 0L
    wentDark = false
    orphans = 0
  }

  // ------------------------------------------------------------------ the touches

  /** Every event of the service. True when the event must not be spoken. */
  @JvmStatic
  fun onEvent(event: AccessibilityEvent?): Boolean {
    if (event == null || service == null) return false
    val now = SystemClock.uptimeMillis()
    when (event.eventType) {
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_START -> {
        openSince = now
        wentDark = false
        orphans = 0
        if (callEndedAt != 0L) touchedAfterCall = true
      }
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_END -> {
        if (openSince != 0L) {
          goodTouches++
          openSince = 0L
        } else {
          orphan(now)
        }
      }
      AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED -> if (!inCall) remember(event)
      AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ->
        // Before Android 12 nobody tells about the call, so it is looked up when a window changes.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
          service?.getSystemService(AudioManager::class.java)?.let { onMode(it.mode) }
        }
      AccessibilityEvent.TYPE_ANNOUNCEMENT ->
        // The lock icon says "Unlocked" just when the item in focus should be read.
        if (now < quietUntil && event.packageName == "com.android.systemui") return true
    }
    return false
  }

  /** A gesture was understood: the touches work. */
  @JvmStatic
  fun onGesture() {
    orphans = 0
    goodTouches++
  }

  /** The end of a touch whose beginning was not seen. One can be lost; several in a row mean that the touch hangs. */
  private fun orphan(now: Long) {
    if (now - orphanAt > ORPHANS_MS) orphans = 0
    orphanAt = now
    orphans++
    if (orphans >= ORPHANS) restart("ends of touches without beginnings: $orphans")
  }

  /** From the detector of the gestures: a new finger is down, but the old touch has not ended there. */
  @JvmStatic
  fun hanging(what: String) {
    handler.post { restart(what) }
  }

  private fun onScreenOff() {
    screenOff = true
    val hangs = openSince != 0L
    wentDark = hangs
    val nothing = goodTouches == 0
    goodTouches = 0
    // Nothing worked while the screen was on: the button of the power is also a way to bring the gestures back.
    if (hangs || nothing) {
      val why = if (hangs) "the screen went dark in the middle of a touch" else "no touch worked before the screen went dark"
      handler.postDelayed({ restart(why, sure = true) }, 250L)
    }
  }

  private fun onScreenOn() {
    screenOff = false
    if (callEndedAt != 0L) handler.postDelayed({ returnFocus(3) }, 700L)
  }

  /** Stops and starts the listening to the touches, as when Nika is turned off and on. */
  private fun restart(why: String, sure: Boolean = false) {
    val s = service ?: return
    val now = SystemClock.uptimeMillis()
    // Not in a circle, if it does not help.
    if (!sure && now - lastRestart < 4000L) return
    lastRestart = now
    reset()
    NikaHold.touchLost()
    val ok =
      try {
        s.nikaRestartTouch()
      } catch (e: RuntimeException) {
        NikaDiag.log("guard", "restart failed: $e")
        false
      }
    NikaDiag.log("guard", "the touches are started again: $why: $ok")
  }

  /** The action for a key: "Restart the gestures". */
  @JvmStatic
  fun perform(s: TalkBackService): Boolean {
    if (service == null) service = s
    restart("by the person", sure = true)
    handler.postDelayed(
      { NikaQuickActions.say(s, s.getString(com.google.android.accessibility.talkback.R.string.nika_tg_restarted)) },
      500L,
    )
    return true
  }

  // ------------------------------------------------------------------ the call

  private fun onMode(mode: Int) {
    val call = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
    if (call == inCall) return
    inCall = call
    if (call) {
      callEndedAt = 0L
      NikaDiag.log("guard", "a call begins, the focus was in " + (before?.packageName ?: "nothing"))
      return
    }
    callEndedAt = SystemClock.uptimeMillis()
    touchedAfterCall = false
    quietUntil = callEndedAt + QUIET_MS
    NikaDiag.log("guard", "the call is over, screen off: $screenOff, a touch is open: " + (openSince != 0L))
    handler.postDelayed({ afterCall(8) }, 400L)
  }

  /** Waits until the finger that ended the call is lifted; a finger that "lies" for long hangs. */
  private fun afterCall(tries: Int) {
    if (inCall) return
    if (openSince != 0L && !wentDark && tries > 0) {
      handler.postDelayed({ afterCall(tries - 1) }, 400L)
      return
    }
    restart("after a call", sure = true)
    // A phrase cut by the end of the call can hold the queue of the speech.
    if (!touchedAfterCall) {
      try {
        service?.speechController?.interrupt(false)
      } catch (e: RuntimeException) {
        // skip
      }
    }
    if (!screenOff) handler.postDelayed({ returnFocus(4) }, 500L)
  }

  private fun remember(event: AccessibilityEvent) {
    val pkg = event.packageName?.toString().orEmpty()
    // The window of the call and the shade are not the place where the person was.
    if (pkg.isEmpty() || pkg == "com.android.systemui" || pkg.contains("incallui") || pkg.contains("telecom") || pkg.contains("dialer")) return
    @Suppress("DEPRECATION")
    before = AccessibilityEvent.obtain(event)
  }

  private fun visible(node: AccessibilityNodeInfo?): Boolean = node != null && node.refresh() && node.isVisibleToUser

  /** The focus goes back to the item where it was before the call; if it is gone, to the first item of the screen. */
  private fun returnFocus(tries: Int) {
    val s = service ?: return
    if (touchedAfterCall || inCall || callEndedAt == 0L) return
    if (screenOff) return
    val again = { if (tries > 0) handler.postDelayed({ returnFocus(tries - 1) }, 600L) else callEndedAt = 0L }
    try {
      s.setRootDirty(true)
      val window = s.windows.firstOrNull { it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
      val root = window?.root
      if (root == null) {
        again()
        return
      }
      val now = s.windows.firstNotNullOfOrNull { it.root?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) }
      val old = before?.source
      val target =
        if (old != null && old.windowId == root.windowId && visible(old)) old
        else if (now != null && now.isVisibleToUser && now.windowId == root.windowId) null
        else first(root)
      if (target == null) {
        // There is a focus in this window already.
        if (now != null) callEndedAt = 0L else again()
        return
      }
      if (target == now) {
        callEndedAt = 0L
        return
      }
      val ok = target.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
      NikaDiag.log("guard", "the focus after the call: " + (if (target === old) "the item from before the call" else "the first item") + ", set: $ok")
      if (ok) callEndedAt = 0L else again()
    } catch (e: RuntimeException) {
      NikaDiag.log("guard", "the focus after the call: $e")
      again()
    }
  }

  private fun first(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    val r = Rect()
    return NikaQuickActions.nodes(root).firstOrNull {
      it.getBoundsInScreen(r)
      !r.isEmpty && !(it.text.isNullOrBlank() && it.contentDescription.isNullOrBlank())
    }
  }
}
