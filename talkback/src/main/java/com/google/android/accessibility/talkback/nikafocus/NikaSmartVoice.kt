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

  const val PREF_PROVIDER = "nika_smv_provider"
  const val PREF_KEY = "nika_smv_key"
  const val PREF_MODEL = "nika_smv_model"
  const val PREF_FILTER = "nika_smv_filter"
  const val PREF_SEND = "nika_smv_send"

  val PROVIDERS = listOf("auto", "none", "gemini", "claude", "openai", "grok", "mistral", "openrouter", "groq")
  private val AI = listOf("gemini", "claude", "openai", "grok", "mistral", "openrouter", "groq")

  const val DEFAULT_SEND = "надіслати, надішли, відправити, відправ, отправить, отправь, send"

  private val MODELS =
    mapOf(
      "gemini" to "gemini-3.8-flash",
      "claude" to "claude-sonnet-5-5",
      "openai" to "gpt-5-mini",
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
  private val SEND_NAMES = listOf("отправить", "надіслати", "надослати", "send", "адправіць", "wyślij", "wyslij")

  private val handler = Handler(Looper.getMainLooper())
  private val worker = Executors.newSingleThreadExecutor()
  private var recognizer: SpeechRecognizer? = null
  private var listening = false
  private var started = false

  @JvmStatic fun isAction(value: String?): Boolean = value == ACTION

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

  /** The own key of the smart voice typing, or else the key of this service from the settings of the translator. */
  private fun keyOf(context: Context, provider: String): String {
    val own = str(context, PREF_KEY, "").trim()
    if (own.isNotEmpty() && provider == str(context, PREF_PROVIDER, "auto")) return own.filter { it in '!'..'~' }
    return if (provider == "gemini") pref(context, "nika_tr_gemini_key", "pref_gemini_api_key") else pref(context, "nika_tr_" + provider + "_key")
  }

  /** The chosen service, or (auto) the first one that has a key; "" when there is none. */
  private fun provider(context: Context): String {
    val chosen = str(context, PREF_PROVIDER, "auto")
    if (chosen == "none") return ""
    if (chosen in AI) return chosen
    for (p in AI) if (keyOf(context, p).isNotEmpty()) return p
    return ""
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
            say(service, service.getString(R.string.nika_dict_fail))
          }

          override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim() ?: ""
            NikaDiag.log("smartvoice", "heard: " + text)
            cleanup()
            if (text.isEmpty()) say(service, service.getString(R.string.nika_dict_fail)) else process(service, text)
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
    if (provider.isEmpty()) {
      NikaDiag.log("smartvoice", "no AI service: the text goes in as heard")
      finish(service, NikaDictWords.apply(service, text), send)
      return
    }
    say(service, service.getString(R.string.nika_smv_working))
    val source = text
    worker.execute {
      val result =
        try {
          correct(service, provider, source)
        } catch (e: Exception) {
          NikaDiag.log("smartvoice", provider + " failed: " + e)
          null
        }
      handler.post {
        if (result.isNullOrBlank()) {
          say(service, service.getString(R.string.nika_smv_ai_fail))
          handler.postDelayed({ finish(service, NikaDictWords.apply(service, source), send) }, 1500L)
        } else {
          NikaDiag.log("smartvoice", provider + " answered: " + result)
          finish(service, result, send)
        }
      }
    }
  }

  private fun finish(service: TalkBackService, text: String, send: Boolean) {
    val ok = insert(service, text)
    if (ok) say(service, service.getString(R.string.nika_dict_done, text))
    if (ok && send) handler.postDelayed({ pressSend(service) }, 700L)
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
        throw IllegalStateException(name + " " + code + ": " + why.take(300))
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

  private fun correct(service: Context, provider: String, text: String): String {
    val key = keyOf(service, provider)
    if (key.isEmpty()) throw IllegalStateException("no key for " + provider)
    val own = cleanModel(str(service, PREF_MODEL, ""))
    val model =
      own.ifEmpty { if (provider == "gemini") cleanModel(pref(service, "nika_tr_gemini_model")) else "" }
        .ifEmpty { MODELS[provider].orEmpty() }
    val ask = prompt(service, text)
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
    val raw = node.text?.toString() ?: ""
    val hint = node.hintText?.toString().orEmpty()
    val desc = node.contentDescription?.toString().orEmpty()
    var old = if (node.isShowingHintText) "" else raw
    if (old.isNotEmpty() && (old == hint || old == desc || old.trim() == hint.trim())) old = ""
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

  private fun modelOf(context: Context, provider: String): String {
    val own = cleanModel(str(context, PREF_MODEL, ""))
    return own.ifEmpty { if (provider == "gemini") cleanModel(pref(context, "nika_tr_gemini_model")) else "" }
      .ifEmpty { MODELS[provider].orEmpty() }
  }

  /**
   * Version 139: "Check the connection" in the settings. A short text is sent to the chosen service with the same key and
   * model as the voice typing uses; the answer or the error of the server comes back. Works in the background.
   */
  @JvmStatic
  fun check(context: Context, done: (Check) -> Unit) {
    val app = context.applicationContext
    worker.execute {
      val provider = provider(app)
      val result =
        if (provider.isEmpty()) {
          Check(false, "", "", "", "")
        } else {
          val own = str(app, PREF_KEY, "").trim().isNotEmpty() && provider == str(app, PREF_PROVIDER, "auto")
          val keyFrom = if (keyOf(app, provider).isEmpty()) "" else if (own) "own" else "translator"
          val model = modelOf(app, provider)
          try {
            val answer = correct(app, provider, "привіт як справи кома це перевірка зв'язку")
            NikaDiag.log("smartvoice", "check " + provider + " " + model + ": " + answer)
            Check(answer.isNotBlank(), provider, model, keyFrom, answer)
          } catch (e: Exception) {
            NikaDiag.log("smartvoice", "check " + provider + " " + model + " failed: " + e)
            Check(false, provider, model, keyFrom, e.message ?: e.toString())
          }
        }
      handler.post { done(result) }
    }
  }
}
