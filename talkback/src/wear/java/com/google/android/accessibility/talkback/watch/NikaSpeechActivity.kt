/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.watch

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import com.google.android.accessibility.utils.NikaDiag

/** Nika 835: opens the window of the speech recognizer of the watch and gives its answer to the voice commands. */
class NikaSpeechActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (savedInstanceState != null) return
    val lang =
      when (val l = intent.getStringExtra("lang") ?: "uk") {
        "uk" -> "uk-UA"
        "ru" -> "ru-RU"
        "be" -> "be-BY"
        "pl" -> "pl-PL"
        else -> l
      }
    try {
      @Suppress("DEPRECATION")
      startActivityForResult(
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang),
        REQUEST,
      )
    } catch (e: RuntimeException) {
      NikaDiag.log("watch", "the window of the recognizer: $e")
      answer(false, "")
    }
  }

  @Deprecated("Deprecated in Java")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
    if (requestCode != REQUEST) return
    val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
    NikaDiag.log("watch", "the window of the recognizer answered $resultCode, letters: " + text.length)
    answer(true, if (resultCode == RESULT_OK) text else "")
  }

  private fun answer(ok: Boolean, text: String) {
    NikaWatch.speechResult(ok, text)
    finish()
  }

  private companion object {
    const val REQUEST = 7
  }
}
