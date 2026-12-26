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

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.accessibility.AccessibilityNodeInfo
import androidx.preference.PreferenceManager
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.ask.NikaAiKeys
import com.google.android.accessibility.talkback.macros.NikaVoiceCmds
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.NikaSilence
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nika (version 137): "Smart voice typing". The first use listens (the speech recognizer of the phone), the second one
 * stops the listening. The words of the filter are taken out, a send word at the end ("send") is taken out and Send is
 * pressed after the text is put in. The text is corrected by an AI service of the person's choice (punctuation, capital
 * letters, mistakes of the recognition) and put into the text field at the cursor. Without a service or a key the text
 * goes in as it was heard, with the words of signs of the voice typing.
 */
object NikaSmartVoice {
  const val ACTION = "nika_smart_voice"
  /** Version 166: "Smart voice editing": what is said is always a command about the text of the field. */
  const val EDIT_ACTION = "nika_smart_voice_edit"

  const val PREF_PROVIDER = "nika_smv_provider"
  const val PREF_KEY = "nika_smv_key"
  const val PREF_MODEL = "nika_smv_model"
  const val PREF_FILTER = "nika_smv_filter"
  const val PREF_SEND = "nika_smv_send"
  /** Version 142: the address of an own server (the person enters it; nothing is built in). */
  const val PREF_SERVER = "nika_smv_server_url"

  val PROVIDERS = listOf("auto", "none", "gemini", "claude", "openai", "grok", "mistral", "openrouter", "groq", "server")
  private val AI = listOf("gemini", "claude", "openai", "grok", "mistral", "openrouter", "groq", "server")

  /** Version 142: every service keeps its own API key. */
  @JvmStatic fun keyPref(provider: String): String = "nika_smv_key_" + provider

  const val DEFAULT_SEND = "надіслати, надішли, відправити, відправ, отправить, отправь, send"

  private val MODELS =
    mapOf(
      "gemini" to "gemini-3.8-flash",
      "claude" to "claude-sonnet-5-5",
      "openai" to NikaModels.OPENAI,
      "grok" to "grok-4",
      "mistral" to "mistral-small-latest",
      "openrouter" to "google/gemini-2.5-flash",
      "groq" to "llama-3.3-70b-versatile",
    )

  private val BASES =
    mapOf(
      "openai" to "https://api.openai.com/v1",
      "grok" to "https://api.x.ai/v1",
      "mistral" to "https://api.mistral.ai/v1",
      "groq" to "https://api.groq.com/openai/v1",
      "openrouter" to "https://openrouter.ai/api/v1",
    )

  /** The names of the Send buttons in the apps. */
  private val SEND_NAMES = listOf("отправить", "надіслати", "надослати", "send", "адправіць", "wyślij", "wyslij", "відправити", "адаслаць")

  private val handler = Handler(Looper.getMainLooper())
  private val worker = Executors.newSingleThreadExecutor()
  private var recognizer: SpeechRecognizer? = null
  private var listening = false
  private var started = false

  @JvmStatic fun isAction(value: String?): Boolean = value == ACTION || value == EDIT_ACTION

  /** Version 166: true while the listening was started by "Smart voice editing". */
  private var editMode = false

  @JvmStatic
  fun performValue(service: TalkBackService, value: String): Boolean {
    if (value != EDIT_ACTION) {
      if (!listening) editMode = false
      return perform(service)
    }
    if (!listening) {
      if (editField(service) == null) {
        say(service, service.getString(R.string.nika_dict_nofield))
        return true
      }
      if (currentText(service).isBlank()) {
        say(service, service.getString(R.string.nika_sve_empty))
        return true
      }
      if (provider(service).isEmpty()) {
        say(service, service.getString(R.string.nika_sve_no_ai))
        return true
      }
      editMode = true
    }
    return perform(service)
  }

  /** Version 838: "Speak while the button is held". Off at first. */
  const val PREF_HOLD = "nika_smv_hold_talk"
  private const val HOLD_MAX_MS = 120_000L
  private const val PREF_HINT_SAID = "nika_smv_hint_said"
  private var holding = false
  private var holdSince = 0L
  private var heldText = ""

  private fun stillHeld(): Boolean = holding && android.os.SystemClock.elapsedRealtime() - holdSince < HOLD_MAX_MS

  /** A key with [value] on holding is held now. True when the listening must end with the release of the key. */
  @JvmStatic
  fun holdStart(service: TalkBackService, value: String): Boolean {
    if (!isAction(value) || listening || !prefs(service).getBoolean(PREF_HOLD, false)) return false
    holding = true
    holdSince = android.os.SystemClock.elapsedRealtime()
    heldText = ""
    return true
  }

  /** The key is released: the last words are still heard, then the text goes in. */
  @JvmStatic
  fun holdEnd() {
    if (!holding) return
    holding = false
    NikaDiag.log("smartvoice", "the key is released")
    handler.postDelayed({ if (listening && !holding) stop() }, 250L)
  }

  /** The recognizer ends at every pause. While the key is held, it starts again and the parts are put together. */
  private fun listenMore(service: TalkBackService) {
    handler.postDelayed(
      {
        if (stillHeld()) {
          if (!listening) perform(service)
          if (!listening) heldDone(service)
        } else if (!listening) {
          heldDone(service)
        }
      },
      200L,
    )
  }

  private fun heldDone(service: TalkBackService) {
    val all = heldText
    heldText = ""
    if (all.isBlank()) say(service, service.getString(R.string.nika_dict_fail)) else process(service, all)
  }

  /** Version 838: the action "Send the message". */
  internal fun send(service: TalkBackService) = pressSend(service)

  private fun prefs(context: Context): SharedPreferences = SharedPreferencesUtils.getSharedPreferences(context)

  private fun stores(context: Context): List<SharedPreferences> {
    val list = ArrayList<SharedPreferences>(2)
    try {
      list.add(PreferenceManager.getDefaultSharedPreferences(context))
    } catch (e: RuntimeException) {
      // skip
    }
    try {
      val other = SharedPreferencesUtils.getSharedPreferences(context)
      if (list.none { it === other }) list.add(other)
    } catch (e: RuntimeException) {
      // skip
    }
    return list
  }

  /** A key or a model from any of the stores of the settings (the translator keeps its keys there). */
  private fun pref(context: Context, vararg keys: String): String {
    for (key in keys) {
      for (store in stores(context)) {
        val v =
          try {
            store.getString(key, null)
          } catch (e: ClassCastException) {
            null
          }
        if (!v.isNullOrBlank()) return v.filter { it in '!'..'~' }
      }
    }
    return ""
  }

  private fun str(context: Context, key: String, default: String): String =
    try {
      prefs(context).getString(key, default) ?: default
    } catch (e: ClassCastException) {
      default
    }

  /** The token of the own server. Nika 843: the keys of the services are in one place, "AI keys". */
  private fun serverToken(context: Context): String {
    val mine = str(context, keyPref("server"), "").trim()
    val old = if (str(context, PREF_PROVIDER, "auto") == "server") str(context, PREF_KEY, "").trim() else ""
    return mine.ifEmpty { old }.filter { it in '!'..'~' }
  }

  private fun order(context: Context): List<String> = NikaAiKeys.order(context, NikaAiKeys.SMART).filter { it in AI }

  private fun serverUrl(context: Context): String = str(context, PREF_SERVER, "").trim()

  /** The first service that is asked: the own server when it is chosen, or the first one of "AI keys"; "" when there is none. */
  private fun provider(context: Context): String {
    val chosen = str(context, PREF_PROVIDER, "auto")
    if (chosen == "none") return ""
    if (chosen == "server") return chosen
    return order(context).firstOrNull() ?: if (serverUrl(context).isNotEmpty()) "server" else ""
  }

  /** Asks the services of "AI keys" one after another. */
  private fun askServices(context: Context, ask: String): String {
    val first = provider(context)
    return NikaAiKeys.run(context, NikaAiKeys.SMART, { (it as? NikaHttpException)?.code ?: 0 }) { p, key ->
      if (p !in AI) throw NikaHttpException(404, p)
      val answer = sendPrompt(context, p, p == first, key, ask)
      if (answer.isBlank()) throw NikaHttpException(500, "$p: empty answer")
      answer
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

  @JvmStatic
  fun perform(service: TalkBackService): Boolean {
    try {
      if (listening) {
        stop()
        return true
      }
      if (editField(service) == null) {
        NikaDiag.log("smartvoice", "no edit field")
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
            NikaDiag.log("smartvoice", "recognition error $error")
            cleanup()
            val silent = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
              error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
            if (silent && stillHeld()) listenMore(service)
            else if (heldText.isNotBlank()) heldDone(service)
            else say(service, service.getString(R.string.nika_dict_fail))
          }

          override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim() ?: ""
            NikaDiag.log("smartvoice", "heard: " + text)
            cleanup()
            if (holding || heldText.isNotEmpty()) {
              heldText = (heldText + " " + text).trim()
              if (stillHeld()) listenMore(service) else heldDone(service)
            } else if (text.isEmpty()) say(service, service.getString(R.string.nika_dict_fail)) else process(service, text)
          }
        }
      )
      val intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
          .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
      val lang = NikaVoiceCmds.language(service)
      if (lang.isNotBlank()) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
      val silence = (str(service, "nika_dict_silence", "0").toLongOrNull() ?: 0L) * 1000L
      if (silence > 0L) {
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silence)
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silence)
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, silence)
      }
      started = true
      NikaSilence.dictating = true
      r.startListening(intent)
      NikaDiag.log("smartvoice", "listening, the language " + lang + ", the service " + provider(service).ifEmpty { "none" })
    } catch (e: RuntimeException) {
      NikaDiag.log("smartvoice", "failed: $e")
      cleanup()
    }
    return true
  }

  private fun stop() {
    val r = recognizer
    if (r != null && started) r.stopListening() else cleanup()
  }

  private fun cleanup() {
    NikaSilence.dictating = false
    listening = false
    started = false
    try {
      recognizer?.destroy()
    } catch (e: RuntimeException) {
      // skip
    }
    recognizer = null
  }

  private fun words(raw: String): List<String> =
    raw.split(',', ';', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

  private fun process(service: TalkBackService, heard: String) {
    var text = heard
    // the send word at the end
    var send = false
    val sendWords = words(str(service, PREF_SEND, DEFAULT_SEND)).sortedByDescending { it.length }
    val bare = text.trimEnd(' ', '.', ',', '!', '?').lowercase()
    for (w in sendWords) {
      if (bare == w || bare.endsWith(" " + w)) {
        send = true
        text = text.trimEnd(' ', '.', ',', '!', '?')
        text = text.substring(0, text.length - w.length).trimEnd(' ', ',')
        NikaDiag.log("smartvoice", "the send word \"" + w + "\" is found")
        break
      }
    }
    // the words of the filter
    val filter = words(str(service, PREF_FILTER, ""))
    if (filter.isNotEmpty()) {
      var t = text
      for (w in filter) {
        t = Regex("(?iu)(?<![\\p{L}\\p{N}])" + Regex.escape(w) + "(?![\\p{L}\\p{N}])").replace(t, "")
      }
      t = t.replace(Regex("\\s{2,}"), " ").replace(Regex("\\s+([,.!?])"), "$1").trim()
      if (t != text) NikaDiag.log("smartvoice", "after the filter: " + t)
      text = t
    }
    if (text.isBlank()) {
      if (send) pressSend(service) else say(service, service.getString(R.string.nika_dict_fail))
      return
    }
    val provider = provider(service)
    val edit = editMode
    editMode = false
    if (edit) {
      send = false
      text = heard.trim()
    }
    if (provider.isEmpty()) {
      NikaDiag.log("smartvoice", "no AI service: the text goes in as heard")
      finish(service, NikaDictWords.apply(service, text), send, false, keyHint(service))
      return
    }
    say(service, service.getString(R.string.nika_smv_working))
    val source = text
    // Version 142: the AI also gets the text that is already in the field, so the person can dictate or give a command
    // about the text ("fix the mistakes", "make it shorter"); then the answer is the whole new text of the field.
    val current = currentText(service)
    val whole = current.isNotBlank() || provider == "server" || edit
    if (edit) NikaDiag.log("smartvoice", "editing: the command " + source)
    worker.execute {
      val result =
        try {
          if (edit && provider != "server") askServices(service, editOnlyPrompt(service, current, source))
          else correct(service, provider, source, current)
        } catch (e: Exception) {
          NikaDiag.log("smartvoice", provider + " failed: " + e)
          null
        }
      handler.post {
        if (result.isNullOrBlank()) {
          say(service, service.getString(R.string.nika_smv_ai_fail))
          if (!edit) handler.postDelayed({ finish(service, NikaDictWords.apply(service, source), send, false) }, 1500L)
        } else if (edit) {
          NikaDiag.log("smartvoice", provider + " edited: " + result)
          if (result.trim() == current.trim()) say(service, service.getString(R.string.nika_sve_same))
          else if (replaceField(service, result)) say(service, changes(service, current, result))
        } else {
          NikaDiag.log("smartvoice", provider + " answered: " + result)
          finish(service, if (whole) result else NikaDictWords.applySure(service, result), send, whole)
        }
      }
    }
  }

  /** Version 838: said once: why the signs do not appear by themselves. Not for those who chose "Without AI". */
  private fun keyHint(service: TalkBackService): String {
    if (str(service, PREF_PROVIDER, "auto") == "none" || prefs(service).getBoolean(PREF_HINT_SAID, false)) return ""
    return service.getString(R.string.nika_smv_no_key_hint)
  }

  private fun finish(service: TalkBackService, text: String, send: Boolean, whole: Boolean, hint: String = "") {
    val ok = if (whole) replaceField(service, text) else insert(service, text)
    if (ok && hint.isNotEmpty()) prefs(service).edit().putBoolean(PREF_HINT_SAID, true).apply()
    if (ok) say(service, service.getString(R.string.nika_dict_done, text) + (if (hint.isEmpty()) "" else ". " + hint))
    if (ok && send) handler.postDelayed({ pressSend(service) }, 700L)
  }

  /** The text that is in the field now (a hint is not text). */
  private fun currentText(service: TalkBackService): String {
    val node = editField(service) ?: return ""
    // Version 144: a placeholder such as "Message" is no text (it went into the answer of the AI before).
    return NikaSmartEdit.realText(node)
  }

  /** The whole field gets the new text; the cursor goes to the end. */
  private fun replaceField(service: TalkBackService, text: String): Boolean {
    val node = editField(service)
    if (node == null) {
      say(service, service.getString(R.string.nika_dict_nofield))
      return false
    }
    val args = Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
      NikaDiag.log("smartvoice", "the field did not take the text")
      say(service, service.getString(R.string.nika_dict_fail))
      return false
    }
    val sel = Bundle()
    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, text.length)
    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, text.length)
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
    return true
  }

  private fun editPrompt(service: Context, current: String, said: String): String =
    "You edit the text of a text field by voice. The current text of the field is between <field> and </field>; what " +
      "the person said (recognized by a speech recognizer) is between <said> and </said>.\n" +
      "If what the person said is an instruction about the text (fix it, rewrite it, make it shorter or politer, " +
      "translate it, delete or replace a part, add something and the like), apply it to the current text. Otherwise " +
      "it is dictation: add it to the end of the current text, with the punctuation and the capital letters, fixing " +
      "the words the recognizer obviously heard wrong and turning spoken punctuation words into the signs. Keep the " +
      "language unless asked to translate. Reply with the complete new text of the field only, without quotes, tags " +
      "or comments. The language of the phone is " + service.resources.configuration.locales.get(0).language + ".\n\n" +
      "<field>" + current + "</field>\n<said>" + said + "</said>"

  /** Version 166: the command is always about the text (never dictation). */
  private fun editOnlyPrompt(service: Context, current: String, said: String): String =
    "You edit the text of a text field by a voice command. The current text of the field is between <field> and " +
      "</field>; the command of the person (recognized by a speech recognizer) is between <command> and </command>.\n" +
      "Apply the command to the text: fix, rewrite, shorten, make politer, translate, delete, replace, insert or move " +
      "a part, change the punctuation and the like. The command is never text to add unless it says to add or insert " +
      "something. Change only what the command asks; keep everything else exactly as it is. If the command cannot be " +
      "applied, return the text unchanged. Reply with the complete new text of the field only, without quotes, tags or " +
      "comments. The language of the phone is " + service.resources.configuration.locales.get(0).language + ".\n\n" +
      "<field>" + current + "</field>\n<command>" + said + "</command>"

  /** Version 166: what changed, by words: "Was ... Now ...", or only what was added or removed. */
  private fun changes(service: TalkBackService, old: String, new: String): String {
    val a = old.trim().split(Regex("\\s+"))
    val b = new.trim().split(Regex("\\s+"))
    var p = 0
    while (p < a.size && p < b.size && a[p] == b[p]) p++
    var s = 0
    while (s < a.size - p && s < b.size - p && a[a.size - 1 - s] == b[b.size - 1 - s]) s++
    val removed = a.subList(p, a.size - s).joinToString(" ").take(200)
    val added = b.subList(p, b.size - s).joinToString(" ").take(200)
    return when {
      removed.isEmpty() && added.isEmpty() -> service.getString(R.string.nika_sve_same)
      removed.isEmpty() -> service.getString(R.string.nika_sve_added, added)
      added.isEmpty() -> service.getString(R.string.nika_sve_removed, removed)
      else -> service.getString(R.string.nika_sve_changed, removed, added)
    }
  }

  private fun prompt(service: Context, text: String): String =
    "The text below was dictated by voice and recognized by a speech recognizer. Correct it: put the punctuation and " +
      "the capital letters, fix the words that the recognizer obviously heard wrong, turn spoken punctuation words " +
      "(comma, period, question mark and the like, in any language) into the signs. Keep the language of the text, " +
      "keep the meaning and the words of the person, do not translate, do not add anything, do not answer the text. " +
      "Reply with the corrected text only, without quotes or comments. The language of the phone is " +
      service.resources.configuration.locales.get(0).language + ".\n\nText:\n" + text

  private fun post(name: String, url: String, headers: Map<String, String>, body: String): JSONObject {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
      conn.requestMethod = "POST"
      conn.doOutput = true
      conn.connectTimeout = 15000
      conn.readTimeout = 60000
      for ((k, v) in headers) conn.setRequestProperty(k, v)
      conn.outputStream.use { it.write(body.toByteArray()) }
      val code = conn.responseCode
      val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
      if (code !in 200..299) {
        NikaDiag.log("smartvoice", name + " " + code + ": " + raw.take(300))
        val why =
          try {
            val o = JSONObject(raw)
            val err = o.opt("error")
            when (err) {
              is JSONObject -> err.optString("message", "")
              is String -> err
              else -> o.optString("message", "")
            }
          } catch (e: Exception) {
            ""
          }.ifEmpty { raw.take(200) }
        throw NikaHttpException(code, name + " " + code + ": " + why.take(300))
      }
      return JSONObject(raw)
    } finally {
      conn.disconnect()
    }
  }

  private fun cleanModel(raw: String): String {
    var m = raw.trim().lineSequence().firstOrNull()?.trim().orEmpty()
    if (m.startsWith("models/")) m = m.substring(7)
    val sp = m.indexOf(' ')
    if (sp > 0) m = m.substring(0, sp)
    return m
  }

  private fun correct(service: Context, provider: String, text: String, current: String = ""): String {
    if (provider == "server") return askServer(service, serverToken(service), text, current)
    return askServices(service, if (current.isBlank()) prompt(service, text) else editPrompt(service, current, text))
  }

  /** Version 143: the request itself, with the final text of the question. */
  private fun sendPrompt(service: Context, provider: String, first: Boolean, key: String, ask: String): String =
    NikaRetry.run("smartvoice", modelOf(service, provider, first), provider == "gemini") { request(provider, key, ask, it) }

  private fun request(provider: String, key: String, ask: String, model: String): String {
    val out = StringBuilder()
    when (provider) {
      "gemini" -> {
        val body =
          JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", ask)))))
        val reply =
          post(
            "Gemini",
            "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent",
            mapOf("Content-Type" to "application/json", "x-goog-api-key" to key),
            body.toString(),
          )
        val parts = reply.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        for (i in 0 until parts.length()) out.append(parts.getJSONObject(i).optString("text", ""))
      }
      "claude" -> {
        val body =
          JSONObject()
            .put("model", model)
            .put("max_tokens", 2000)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", ask)))
        val reply =
          post(
            "Claude",
            "https://api.anthropic.com/v1/messages",
            mapOf("Content-Type" to "application/json", "x-api-key" to key, "anthropic-version" to "2023-06-01"),
            body.toString(),
          )
        val parts = reply.getJSONArray("content")
        for (i in 0 until parts.length()) {
          val part = parts.getJSONObject(i)
          if (part.optString("type") == "text") out.append(part.optString("text", ""))
        }
      }
      else -> {
        val base = BASES[provider] ?: throw IllegalStateException("unknown service " + provider)
        val body =
          JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", ask)))
        // Version 838: this model thinks for long by default; for a dictated phrase a short answer time matters more.
        if (provider == "openai" && model == NikaModels.OPENAI) body.put("reasoning_effort", "low")
        val reply =
          post(
            provider,
            base + "/chat/completions",
            mapOf("Content-Type" to "application/json", "Authorization" to "Bearer " + key),
            body.toString(),
          )
        out.append(reply.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", ""))
      }
    }
    return out.toString().trim().removeSurrounding("\"").removeSurrounding("«", "»").trim()
  }

  /**
   * Version 142: an own server, as in the voice typing scripts of Jieshuo: POST {token, message, current_text} to the
   * address the person entered; the answer {"response": "..."} is the whole new text of the field.
   */
  private fun askServer(service: Context, key: String, said: String, current: String): String {
    val url = serverUrl(service)
    if (url.isEmpty()) throw IllegalStateException("no address of the server")
    val id =
      try {
        android.provider.Settings.Secure.getString(service.contentResolver, android.provider.Settings.Secure.ANDROID_ID) ?: ""
      } catch (e: RuntimeException) {
        ""
      }
    val body = JSONObject().put("token", key).put("message", said).put("current_text", current)
    val reply =
      post(
        "server",
        url,
        mapOf("Content-Type" to "application/json", "user-agent" to id, "application" to "function_with_google"),
        body.toString(),
      )
    val r = reply.optString("response", "")
    if (r.isEmpty()) throw IllegalStateException("server: no \"response\" in the answer: " + reply.toString().take(200))
    return r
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

  private fun insert(service: TalkBackService, text: String): Boolean {
    val node = editField(service)
    if (node == null) {
      NikaDiag.log("smartvoice", "no edit field after the recognition")
      say(service, service.getString(R.string.nika_dict_nofield))
      return false
    }
    val old = NikaSmartEdit.realText(node)
    var a = if (old.isEmpty()) 0 else node.textSelectionStart
    var b = if (old.isEmpty()) 0 else node.textSelectionEnd
    if (a < 0 || b < 0) {
      a = old.length
      b = old.length
    }
    val s = minOf(a, b).coerceIn(0, old.length)
    val e = maxOf(a, b).coerceIn(0, old.length)
    val sep = if (s > 0 && !old[s - 1].isWhitespace()) " " else ""
    val ins = sep + text
    val args = Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, old.substring(0, s) + ins + old.substring(e))
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
      NikaDiag.log("smartvoice", "the field did not take the text")
      say(service, service.getString(R.string.nika_dict_fail))
      return false
    }
    val sel = Bundle()
    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, s + ins.length)
    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, s + ins.length)
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
    return true
  }

  /** Send: the nearest button with the name "Send" (in the languages of Nika) in the app of the text field. */
  private fun pressSend(service: TalkBackService) {
    val field = editField(service)
    val fr = Rect()
    field?.getBoundsInScreen(fr)
    val pkg = field?.packageName
    var best: AccessibilityNodeInfo? = null
    var bestD = Long.MAX_VALUE
    val r = Rect()
    try {
      for (w in service.windows) {
        val root = w.root ?: continue
        if (pkg != null && root.packageName != pkg) continue
        if (pkg == null && !w.isActive) continue
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var count = 0
        while (stack.isNotEmpty() && count < 3000) {
          val n = stack.removeLast()
          count++
          if (n.isVisibleToUser && !n.isEditable) {
            val name = ((n.contentDescription ?: "").toString() + " " + (n.text ?: "").toString()).trim().lowercase()
            if (name.isNotEmpty() && name.length < 40 && SEND_NAMES.any { name.contains(it) }) {
              n.getBoundsInScreen(r)
              val dx = (r.centerX() - fr.centerX()).toLong()
              val dy = (r.centerY() - fr.centerY()).toLong()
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
      NikaDiag.log("smartvoice", "the search of Send failed: " + e)
    }
    var target = best
    while (target != null && !target.isClickable) target = target.parent
    val ok = try { target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false } catch (e: RuntimeException) { false }
    NikaDiag.log("smartvoice", "Send: " + (if (best == null) "not found" else "pressed " + ok))
    say(service, service.getString(if (ok) R.string.nika_smv_sent else R.string.nika_smv_no_send))
  }

  /** The result of the check of the connection, for the settings. */
  class Check(val ok: Boolean, val provider: String, val model: String, val keyFrom: String, val text: String)

  /** The model that the person chose is for the first service: the others do not know it. */
  private fun modelOf(context: Context, provider: String, first: Boolean = true): String {
    val own = (if (first) cleanModel(str(context, PREF_MODEL, "")) else "").let { if (provider == "openai") NikaModels.alive(it) else it }
    return own.ifEmpty { if (provider == "gemini") cleanModel(pref(context, "nika_tr_gemini_model")) else "" }
      .ifEmpty { MODELS[provider].orEmpty() }
  }

  /**
   * Version 139: "Check the connection" in the settings. A short text is sent to the chosen service with the same key and
   * model as the voice typing uses; the answer or the error of the server comes back. Works in the background.
   */
  @JvmStatic
  fun check(context: Context, done: (List<Check>) -> Unit) {
    val app = context.applicationContext
    worker.execute {
      val provider = provider(app)
      val text = "привіт як справи кома це перевірка зв'язку"
      val result =
        if (provider.isEmpty()) {
          listOf(Check(false, "", "", "", ""))
        } else if (provider != "server") {
          // Nika 845: every service answers for itself: before, only the first error was told.
          order(app).map { p ->
            val model = modelOf(app, p, p == provider)
            try {
              val answer =
                NikaAiKeys.runWith(listOf(p), { com.google.android.accessibility.talkback.ask.NikaKeys.ordered(NikaAiKeys.raw(app, it)) }, NikaAiKeys.SMART, { (it as? NikaHttpException)?.code ?: 0 }) { s, key ->
                  sendPrompt(app, s, s == provider, key, prompt(app, text))
                }
              NikaDiag.log("smartvoice", "check $p $model: $answer")
              Check(answer.isNotBlank(), p, model, "own", answer)
            } catch (e: Exception) {
              NikaDiag.log("smartvoice", "check $p $model failed: $e")
              Check(false, p, model, "own", e.message ?: e.toString())
            }
          }
        } else {
          val keyFrom = "own"
          val model = serverUrl(app)
          try {
            val answer = correct(app, provider, text)
            NikaDiag.log("smartvoice", "check " + provider + " " + model + ": " + answer)
            listOf(Check(answer.isNotBlank(), provider, model, keyFrom, answer))
          } catch (e: Exception) {
            NikaDiag.log("smartvoice", "check " + provider + " " + model + " failed: " + e)
            listOf(Check(false, provider, model, keyFrom, e.message ?: e.toString()))
          }
        }
      handler.post { done(result) }
    }
  }

  /**
   * Version 143: the macro step "Ask the AI". The question goes to the service chosen in the smart voice typing, with
   * its key; done(answer, error) comes on the main thread.
   */
  @JvmStatic
  fun ask(context: Context, question: String, done: (String?, String?) -> Unit) {
    val app = context.applicationContext
    worker.execute {
      var answer: String? = null
      var error: String? = null
      try {
        val provider = provider(app)
        if (provider.isEmpty()) {
          error = app.getString(R.string.nika_ak_need)
        } else {
          answer =
            if (provider == "server") askServer(app, serverToken(app), question, "")
            else askServices(app, question)
          NikaDiag.log("smartvoice", "ask " + provider + ": " + answer.take(200))
        }
      } catch (e: Exception) {
        NikaDiag.log("smartvoice", "ask failed: " + e)
        error = e.message ?: e.toString()
      }
      handler.post { done(answer, error) }
    }
  }
}
