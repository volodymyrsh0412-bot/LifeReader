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

import com.google.android.accessibility.utils.NikaDiag

/** Nika 841: the server of an AI service answered with an error; [code] is the HTTP code. */
class NikaHttpException(val code: Int, message: String) : IllegalStateException(message)

/**
 * Nika 841: the servers of the AI services are overloaded for seconds (HTTP 503). The request is sent again, and then to the
 * next models of Gemini, which have servers and limits of their own. It has nothing of Android but the diary, so it can
 * be tested alone. Not for the main thread.
 */
object NikaRetry {
  private val NEXT_MODELS = listOf("gemini-3.6-flash", "gemini-3.5-flash-lite")
  private val PAUSES = listOf(1500L, 3000L)
  private const val LONGEST_MS = 60_000L

  fun busy(code: Int): Boolean = code == 500 || code == 502 || code == 503 || code == 504 || code == 529

  /**
   * Asks [model]. [codeOf] gives the HTTP code of an error, or 0. [waiting] runs once, before the first repeat. If nothing
   * helps, the first error is thrown: it is about the model of the person's choice.
   */
  fun <T> run(
    tag: String,
    model: String,
    gemini: Boolean,
    codeOf: (Exception) -> Int = { (it as? NikaHttpException)?.code ?: 0 },
    waiting: () -> Unit = {},
    now: () -> Long = { System.nanoTime() / 1_000_000L },
    sleep: (Long) -> Unit = { Thread.sleep(it) },
    ask: (String) -> T,
  ): T {
    val began = now()
    var first: Exception? = null
    val models = if (gemini) (listOf(model) + NEXT_MODELS).distinct() else listOf(model)
    for ((i, m) in models.withIndex()) {
      var tries = 0
      while (true) {
        try {
          val answer = ask(m)
          if (first != null) NikaDiag.log(tag, "$m answered after the error: " + codeOf(first))
          return answer
        } catch (e: Exception) {
          val code = codeOf(e)
          // The limit of one model says nothing about the others.
          val overLimit = gemini && code == 429
          if (i == 0 && !busy(code) && !overLimit) throw first ?: e
          if (first == null) {
            first = e
            waiting()
          }
          NikaDiag.log(tag, "$m: error $code, the request number " + (tries + 1))
          if (now() - began > LONGEST_MS) throw first
          // Another model is asked only once: it is a spare one.
          if (i > 0 || overLimit || tries >= PAUSES.size) break
          sleep(PAUSES[tries])
          tries++
        }
      }
    }
    throw first ?: IllegalStateException("no model")
  }
}
