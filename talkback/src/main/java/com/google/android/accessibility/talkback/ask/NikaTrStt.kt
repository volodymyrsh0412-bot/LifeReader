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
package com.google.android.accessibility.talkback.ask

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.google.android.accessibility.utils.NikaDiag
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Nika: speech to text with the recognizer of Android, online or on the phone. One phrase at a time. */
class NikaTrStt(private val app: Context) {
  private val main = Handler(Looper.getMainLooper())
  @Volatile private var recognizer: SpeechRecognizer? = null

  /** The last error code of the recognizer: 0 none; 7 nothing was recognized; 6 silence; 12 and 13 language problems. */
  @Volatile var lastError: Int = 0
    private set

  @Volatile private var current: CountDownLatch? = null

  private fun log(text: String) = NikaDiag.log("trl", text)

  /** Listens to one phrase. Call from a background thread. Returns the text, or null. */
  fun listen(tag: String, offline: Boolean, timeoutMs: Long): String? {
    val latch = CountDownLatch(1)
    current = latch
    var result: String? = null
    lastError = 0
    main.post {
      try {
        val r =
          if (offline && Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(app)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
          } else {
            SpeechRecognizer.createSpeechRecognizer(app)
          }
        recognizer = r
        r.setRecognitionListener(
          object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {}

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
              lastError = error
              latch.countDown()
            }

            override fun onResults(results: Bundle?) {
              val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
              result = list?.firstOrNull()
              latch.countDown()
            }

            override fun onPartialResults(partialResults: Bundle?) {}

            override fun onEvent(eventType: Int, params: Bundle?) {}
          }
        )
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offline)
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 800L)
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 600L)
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
        r.startListening(i)
      } catch (e: Exception) {
        log("the recognizer did not start: " + e)
        lastError = -1
        latch.countDown()
      }
    }
    val finished = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    main.post { destroy() }
    if (!finished) lastError = 6
    return result?.trim()?.takeIf { it.isNotEmpty() }
  }

  private fun destroy() {
    try {
      recognizer?.cancel()
      recognizer?.destroy()
    } catch (e: Exception) {
      // skip
    }
    recognizer = null
  }

  /** Stops the current listening at once (for example to switch to the other person). */
  fun cancel() {
    current?.countDown()
    main.post {
      try {
        recognizer?.cancel()
      } catch (e: Exception) {
        // skip
      }
    }
  }
}
