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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.accessibility.utils.NikaBeep
import com.google.android.accessibility.utils.NikaDiag

/** Nika 836: whether the helper Nika AI is writing a plugin now, for the screen "Scripts". */
object NikaPluginWork {
  private const val LONGEST_MS = 20 * 60_000L
  private val handler = Handler(Looper.getMainLooper())
  private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
  @Volatile private var since = 0L

  /** The time of the clock when the work began, or 0 when there is none. */
  @Volatile
  var startedAt = 0L
    private set

  val active: Boolean
    get() = startedAt != 0L && SystemClock.elapsedRealtime() - since < LONGEST_MS

  /** [state] is "start", "ready" (the plugin is written, with a sound) or "stop". */
  fun set(context: Context, state: String) {
    NikaDiag.log("script", "the plugin work: $state")
    if (state == "start") {
      since = SystemClock.elapsedRealtime()
      startedAt = System.currentTimeMillis()
    } else {
      startedAt = 0L
    }
    val app = context.applicationContext
    handler.post {
      if (state == "ready") NikaBeep.play(app, NikaBeep.START)
      listeners.forEach { it() }
    }
  }

  fun addListener(listener: () -> Unit) = listeners.add(listener)

  fun removeListener(listener: () -> Unit) = listeners.remove(listener)
}
