/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.clock

/**
 * Nika 837: which announcement of the stopwatch or of the timer is due. A late tick still gives its announcement, a tick
 * that comes a moment too early too. It has nothing of Android, so it can be tested alone.
 */
object NikaClockProgress {
  private const val EARLY_MS = 300L

  /** The last whole [step] that has passed. */
  fun passed(elapsed: Long, step: Long): Long = (elapsed + EARLY_MS) / step * step

  /** The last whole [step] of the time that is left: with 3:59 left and a step of a minute it is 4 minutes. */
  fun left(left: Long, step: Long): Long = (left - EARLY_MS + step - 1).coerceAtLeast(0L) / step * step
}
