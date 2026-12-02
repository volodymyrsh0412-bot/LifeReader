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

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.macros.NikaVoiceCmds
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika: voice typing into the text field with the speech recognizer of Google. It does not need the
 * keyboard of Google. The first press starts listening, the second one stops it. The words that were
 * heard are put into the field at the cursor.
 */
object NikaDictation {
  const val VALUE = "nika_dictate"
  private val handler = Handler(Looper.getMainLooper())
  private var recognizer: SpeechRecognizer? = null
  private var listening = false
  private var started = false

  @JvmStatic fun isAction(value: String?): Boolean = value == VALUE

  @JvmStatic
  fun perform(service: TalkBackService): Boolean {
    try {
      if (listening) {
        stop()
        return true
      }
      val node = editField(service)
      if (node == null) {
        NikaDiag.log("dictate", "no edit field: the input focus and the accessibility focus are not on a text field")
        say(service, service.getString(R.string.nika_dict_nofield))
        return true
      }
      if (!SpeechRecognizer.isRecognitionAvailable(service)) {
        say(service, service.getString(R.string.nika_dict_nospeech))
        return true
      }
      val r = SpeechRecognizer.createSpeechRecognizer(service)
      recognizer = r
      listening = true
      started = false
      r.setRecognitionListener(
        object : RecognitionListener {
          override fun onReadyForSpeech(params: Bundle?) {}

          override fun onBeginningOfSpeech() {}

          override fun onRmsChanged(rmsdB: Float) {}

          override fun onBufferReceived(buffer: ByteArray?) {}

          override fun onEndOfSpeech() {}

          override fun onPartialResults(partialResults: Bundle?) {}

          override fun onEvent(eventType: Int, params: Bundle?) {}

          override fun onError(error: Int) {
            NikaDiag.log("dictate", "error $error")
            cleanup()
            say(service, service.getString(R.string.nika_dict_fail))
          }

          override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim() ?: ""
            NikaDiag.log(
              "dictate",
              "recognized (" + (results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.size ?: 0) + " variants): " +
                (results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.joinToString(" | ") ?: ""),
            )
            cleanup()
            if (text.isEmpty()) {
              say(service, service.getString(R.string.nika_dict_fail))
            } else {
              insert(service, text)
            }
          }
        }
      )
      val intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
          .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
      val lang = NikaVoiceCmds.language(service)
      if (lang.isNotBlank()) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
      val silence =
        (com.google.android.accessibility.utils.SharedPreferencesUtils.getSharedPreferences(service)
          .getString("nika_dict_silence", "0")
          ?.toLongOrNull() ?: 0L) * 1000L
      if (silence > 0L) {
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silence)
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silence)
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, silence)
      }
      started = true
      com.google.android.accessibility.utils.NikaSilence.dictating = true
      r.startListening(intent)
    } catch (e: RuntimeException) {
      NikaDiag.log("dictate", "failed: $e")
      cleanup()
    }
    return true
  }

  /** The field for the text: the focus of the input, or else the focused element when it is a text field. */
  private fun editField(service: TalkBackService): AccessibilityNodeInfo? {
    val list = ArrayList<AccessibilityNodeInfo?>()
    try {
      list.add(service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT))
    } catch (e: RuntimeException) {
      // skip
    }
    try {
      list.add(service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY))
    } catch (e: RuntimeException) {
      // skip
    }
    try {
      list.add(service.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT))
    } catch (e: RuntimeException) {
      // skip
    }
    return list.firstOrNull { it != null && it.isEditable }
  }

  private fun stop() {
    val r = recognizer
    if (r != null && started) {
      r.stopListening()
    } else {
      cleanup()
    }
  }

  private fun cleanup() {
    com.google.android.accessibility.utils.NikaSilence.dictating = false
    listening = false
    started = false
    try {
      recognizer?.destroy()
    } catch (e: RuntimeException) {
      // skip
    }
    recognizer = null
  }

  private fun insert(service: TalkBackService, text: String) {
    val node = editField(service)
    if (node == null) {
      NikaDiag.log("dictate", "no edit field after the recognition")
      say(service, service.getString(R.string.nika_dict_nofield))
      return
    }
    val raw = node.text?.toString() ?: ""
    val hint = node.hintText?.toString().orEmpty()
    val desc = node.contentDescription?.toString().orEmpty()
    val tip = node.tooltipText?.toString().orEmpty()
    NikaDiag.log(
      "dictate",
      "field: text=[" + raw + "] hint=[" + hint + "] desc=[" + desc + "] tooltip=[" + tip + "] showingHint=" + node.isShowingHintText +
        " selection=" + node.textSelectionStart + ".." + node.textSelectionEnd + " package=" + node.packageName,
    )
    var old = if (node.isShowingHintText) "" else raw
    // Some programs give the hint of the field ("Message") as a text: it is not a text of the person.
    if (old.isNotEmpty() && (old == hint || old == desc || old == tip || old.trim() == hint.trim())) {
      NikaDiag.log("dictate", "the text of the field is only its hint, it is not kept")
      old = ""
    }
    var a = if (old.isEmpty()) 0 else node.textSelectionStart
    var b = if (old.isEmpty()) 0 else node.textSelectionEnd
    if (a < 0 || b < 0) {
      a = old.length
      b = old.length
    }
    val s = minOf(a, b).coerceIn(0, old.length)
    val e = maxOf(a, b).coerceIn(0, old.length)
    val sep = if (s > 0 && !old[s - 1].isWhitespace()) " " else ""
    val converted = NikaDictWords.apply(service, text)
    NikaDiag.log("dictate", "the text after the words of signs: " + converted + (if (converted == text) " (nothing changed)" else ""))
    val ins = sep + converted
    val args = Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, old.substring(0, s) + ins + old.substring(e))
    if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
      val sel = Bundle()
      sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, s + ins.length)
      sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, s + ins.length)
      node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
      say(service, service.getString(R.string.nika_dict_done, text))
    } else {
      say(service, service.getString(R.string.nika_dict_fail))
    }
  }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }
}
