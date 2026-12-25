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
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import androidx.preference.PreferenceManager
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.ask.NikaAiKeys
import com.google.android.accessibility.talkback.translate.NikaTranslator
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import com.google.android.accessibility.utils.screencapture.NikaShot
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nika: reads the text that is on the screen or in the focused element as a picture (OCR). Two engines: an AI
 * (Gemini, needs the internet and a key) and Tesseract (works on the phone; the language files are downloaded once).
 */
object NikaOcr {
  const val SCREEN = "nika_ocr_screen"
  const val FOCUS = "nika_ocr_focus"
  /** From the menu: the focused element, always with the AI, the text is read and the picture is described. */
  const val PICTURE = "nika_ocr_picture"
  /** Nika 843: the whole screen, always with the AI: what is on it, and its text. */
  const val DESCRIBE = "nika_describe_screen"
  const val PREF_MODEL = "nika_ocr_model"
  const val PREF_ENGINE = "nika_ocr_engine"
  private const val LANGS = "ukr+rus+eng"
  private const val TESS_URL = "https://github.com/tesseract-ocr/tessdata_fast/raw/main/"

  private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nika-ocr").apply { isDaemon = true } }
  private val main = Handler(Looper.getMainLooper())
  @Volatile private var busy = false

  private class Failure(message: String) : Exception(message)

  @JvmStatic fun isAction(value: String?): Boolean = value == SCREEN || value == FOCUS || value == PICTURE || value == DESCRIBE

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    if (busy) return true
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      say(service, service.getString(R.string.nika_ocr_noapi))
      return true
    }
    var crop: Rect? = null
    var window = -1
    if (value == FOCUS || value == PICTURE) {
      val node = service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      if (node == null) {
        say(service, service.getString(R.string.nika_ocr_nothing))
        return true
      }
      val r = Rect()
      node.getBoundsInScreen(r)
      crop = r
      window = node.windowId
    }
    NikaDiag.log("ocr", "action=" + value + ", the element: " + (if (crop == null) "the whole screen" else crop.toShortString()))
    busy = true
    say(service, service.getString(R.string.nika_ocr_working))
    shoot(service, crop, window, value == PICTURE || value == DESCRIBE)
    return true
  }

  /** Nika 843: the picture is taken also under the hidden screen; when there is none, the reason is said. */
  private fun shoot(service: TalkBackService, crop: Rect?, window: Int, forceAi: Boolean) {
    NikaShot.take(service, window, worker) { picture, state ->
      if (picture != null) work(service, picture, crop, forceAi)
      else finish(service, null, Failure(service.getString(if (state == NikaShot.FAILED) R.string.nika_ocr_fail else NikaBeMyEyes.noPicture(state))))
    }
  }

  private fun work(service: TalkBackService, shot: Bitmap, crop: Rect?, forceAi: Boolean) {
    try {
      var bmp = shot
      if (crop != null) {
        val l = crop.left.coerceIn(0, shot.width - 1)
        val t = crop.top.coerceIn(0, shot.height - 1)
        val r = crop.right.coerceIn(l + 1, shot.width)
        val b = crop.bottom.coerceIn(t + 1, shot.height)
        bmp = Bitmap.createBitmap(shot, l, t, r - l, b - t)
      }
      val engine = SharedPreferencesUtils.getSharedPreferences(service).getString(PREF_ENGINE, "ai") ?: "ai"
      NikaDiag.log("ocr", "picture " + bmp.width + "x" + bmp.height + ", engine=" + engine + ", forceAi=" + forceAi + ", brightness=" + brightness(bmp))
      if (brightness(bmp) < 0.003) {
        // Only said in the diary: a screen of black colour may be a real dark screen.
        NikaDiag.log("ocr", "the picture is black: the program may forbid the screenshots")
      }
      // The recognition of Vivo reads Cyrillic as strange Latin letters: for such languages Tesseract is used.
      val vivoLatin = !forceAi && engine != "offline" && wantsCyrillic(service) && chooseProvider(service) == "vivo"
      if (vivoLatin) NikaDiag.log("ocr", "Vivo reads only Latin letters: Tesseract is used")
      // Nika 839: it is hard to type a key on a watch, so without one the text is read by the watch itself.
      val noKeyOnWatch =
        com.google.android.accessibility.talkback.watch.NikaWatch.isWatch() &&
          chooseProvider(service).isEmpty()
      if (noKeyOnWatch) NikaDiag.log("ocr", "no key on the watch: Tesseract is used")
      val text = if (noKeyOnWatch || (engine == "offline" || vivoLatin) && !forceAi) offline(service, bmp) else onlineOrOffline(service, bmp, forceAi, crop == null)
      finish(service, text, null)
    } catch (e: Exception) {
      finish(service, null, e)
    }
  }

  /** Nika 841: when the service does not answer, at least the text is read by the phone itself. */
  private fun onlineOrOffline(service: TalkBackService, bmp: Bitmap, forceAi: Boolean, whole: Boolean): String {
    try {
      return online(service, bmp, forceAi, whole)
    } catch (e: Exception) {
      val why = reason(service, e)
      NikaDiag.log("ocr", "the service did not help: $e")
      // Without a key, or with a wrong one, the person must hear about it.
      if (e is Failure || (e is NikaHttpException && !NikaRetry.busy(e.code) && e.code != 429)) throw e
      val text =
        try {
          offline(service, bmp).trim()
        } catch (second: Exception) {
          NikaDiag.log("ocr", "nor did the phone: $second")
          ""
        }
      if (text.isEmpty()) throw e
      return service.getString(R.string.nika_rt_without_ai, why.trimEnd('.') + ".", text)
    }
  }

  private fun reason(service: TalkBackService, e: Exception): String {
    val name = asked.ifEmpty { chooseProvider(service) }.replaceFirstChar { it.uppercase() }.let { if (it == "Openai") "GPT" else it }
    return when {
      e is Failure -> e.message ?: service.getString(R.string.nika_ocr_fail)
      e is NikaHttpException && NikaRetry.busy(e.code) -> service.getString(R.string.nika_rt_busy, name)
      e is NikaHttpException && e.code == 429 -> service.getString(R.string.nika_rt_limit, name)
      e is NikaHttpException && (e.code == 401 || e.code == 403) -> service.getString(R.string.nika_rt_key, name)
      e is NikaHttpException -> e.message ?: service.getString(R.string.nika_ocr_fail)
      e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.NoRouteToHostException ->
        service.getString(R.string.nika_rt_offline)
      e is java.net.SocketTimeoutException -> service.getString(R.string.nika_rt_slow)
      e is java.io.IOException -> service.getString(R.string.nika_rt_broken)
      e is org.json.JSONException -> service.getString(R.string.nika_rt_empty)
      else -> service.getString(R.string.nika_ocr_fail)
    }
  }

  /** The mean brightness of a few points of the picture, 0 is all black: a program may forbid the screenshots. */
  private fun brightness(bmp: Bitmap): Double {
    var sum = 0.0
    var n = 0
    for (i in 1..12) {
      for (j in 1..12) {
        val c = bmp.getPixel(bmp.width * i / 13, bmp.height * j / 13)
        sum += (0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255)) / 255.0
        n++
      }
    }
    return sum / n
  }

  private fun finish(service: TalkBackService, text: String?, error: Exception?) {
    busy = false
    NikaDiag.log("ocr", "finished: error=" + error + ", text length=" + (text?.length ?: -1) + ", begin=[" + text.orEmpty().take(80) + "]")
    main.post {
      if (error != null) {
        NikaDiag.log("ocr", "failed: $error")
        say(service, reason(service, error))
      } else {
        val clean = text.orEmpty().replace(Regex("\\n{3,}"), "\n\n").trim()
        say(service, if (clean.isEmpty()) service.getString(R.string.nika_ocr_nothing) else clean)
      }
    }
  }

  // ----- offline: Tesseract -----

  private fun offline(service: TalkBackService, bmp: Bitmap): String {
    val dir = File(service.filesDir, "ocr")
    val tess = File(dir, "tessdata")
    tess.mkdirs()
    var said = false
    for (lang in LANGS.split("+")) {
      val f = File(tess, "$lang.traineddata")
      if (f.exists() && f.length() > 100000L) continue
      if (!said) {
        said = true
        main.post { say(service, service.getString(R.string.nika_ocr_downloading)) }
      }
      download(TESS_URL + lang + ".traineddata", f)
    }
    val cls =
      try {
        Class.forName("com.googlecode.tesseract.android.TessBaseAPI")
      } catch (e: ClassNotFoundException) {
        throw Failure(service.getString(R.string.nika_ocr_noengine))
      }
    val api = cls.getConstructor().newInstance()
    try {
      val ok = cls.getMethod("init", String::class.java, String::class.java).invoke(api, dir.absolutePath, LANGS)
      if (ok != true) throw Failure(service.getString(R.string.nika_ocr_fail))
      cls.getMethod("setImage", Bitmap::class.java).invoke(api, bmp)
      return cls.getMethod("getUTF8Text").invoke(api) as? String ?: ""
    } finally {
      try {
        cls.getMethod("recycle").invoke(api)
      } catch (e: Exception) {
        // skip
      }
    }
  }

  /**
   * Version 143: the lines of text of a picture with their places, for "Recognized elements of the screen". Tesseract
   * (the offline recognition) gives them through its result iterator, level "text line".
   */
  @JvmStatic
  fun lines(service: TalkBackService, bmp: Bitmap): List<Pair<Rect, String>> {
    val out = ArrayList<Pair<Rect, String>>()
    val dir = File(service.filesDir, "ocr")
    val tess = File(dir, "tessdata")
    tess.mkdirs()
    for (lang in LANGS.split("+")) {
      val f = File(tess, "$lang.traineddata")
      if (f.exists() && f.length() > 100000L) continue
      download(TESS_URL + lang + ".traineddata", f)
    }
    val cls = Class.forName("com.googlecode.tesseract.android.TessBaseAPI")
    val api = cls.getConstructor().newInstance()
    try {
      val ok = cls.getMethod("init", String::class.java, String::class.java).invoke(api, dir.absolutePath, LANGS)
      if (ok != true) throw Failure(service.getString(R.string.nika_ocr_fail))
      cls.getMethod("setImage", Bitmap::class.java).invoke(api, bmp)
      cls.getMethod("getUTF8Text").invoke(api)
      val it = cls.getMethod("getResultIterator").invoke(api) ?: return out
      val ic = it.javaClass
      val level = 2 // RIL_TEXTLINE
      val getText = ic.getMethod("getUTF8Text", Int::class.javaPrimitiveType)
      val getRect = ic.getMethod("getBoundingRect", Int::class.javaPrimitiveType)
      val next = ic.getMethod("next", Int::class.javaPrimitiveType)
      try {
        ic.getMethod("begin").invoke(it)
      } catch (e: Exception) {
        // some versions start at the beginning anyway
      }
      var guard = 0
      do {
        val text = (getText.invoke(it, level) as? String)?.trim().orEmpty()
        val rect = getRect.invoke(it, level) as? Rect
        if (text.isNotEmpty() && rect != null && !rect.isEmpty) out.add(Pair(Rect(rect), text))
        guard++
      } while (guard < 500 && next.invoke(it, level) == true)
      try {
        ic.getMethod("delete").invoke(it)
      } catch (e: Exception) {
        // skip
      }
    } finally {
      try {
        cls.getMethod("recycle").invoke(api)
      } catch (e: Exception) {
        // skip
      }
    }
    return out
  }

  private fun download(url: String, target: File) {
    val part = File(target.parentFile, target.name + ".part")
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
      conn.connectTimeout = 20000
      conn.readTimeout = 60000
      conn.instanceFollowRedirects = true
      conn.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
    } finally {
      conn.disconnect()
    }
    if (part.length() < 100000L || !part.renameTo(target)) {
      part.delete()
      throw Failure("download failed")
    }
  }

  // ----- online: Gemini -----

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

  private val PROVIDERS = listOf("gemini", "claude", "openai", "grok", "mistral", "openrouter", "groq", "vivo")

  private val MODELS =
    mapOf(
      "gemini" to "gemini-3.8-flash",
      "claude" to "claude-sonnet-5-5",
      "openai" to NikaModels.OPENAI,
      "grok" to "grok-4",
      "mistral" to "mistral-small-latest",
      "openrouter" to "google/gemini-2.5-flash",
      "groq" to "meta-llama/llama-4-scout-17b-16e-instruct",
    )

  private val BASES =
    mapOf(
      "openai" to "https://api.openai.com/v1",
      "grok" to "https://api.x.ai/v1",
      "mistral" to "https://api.mistral.ai/v1",
      "groq" to "https://api.groq.com/openai/v1",
      "openrouter" to "https://openrouter.ai/api/v1",
    )

  /** Nika 843: the services with a key that are marked for pictures in "AI keys", in the order of the person. */
  private fun order(service: TalkBackService): List<String> =
    NikaAiKeys.order(service, NikaAiKeys.VISION).filter { it in PROVIDERS }

  private fun chooseProvider(service: TalkBackService): String = order(service).firstOrNull().orEmpty()

  /** The service that gave the last error: its name is said. */
  @Volatile private var asked = ""

  private fun post(service: TalkBackService, name: String, url: String, headers: Map<String, String>, body: String): JSONObject {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
      conn.requestMethod = "POST"
      conn.doOutput = true
      conn.connectTimeout = 15000
      conn.readTimeout = 90000
      for ((k, v) in headers) conn.setRequestProperty(k, v)
      conn.outputStream.use { it.write(body.toByteArray()) }
      val code = conn.responseCode
      val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
      if (code !in 200..299) {
        NikaDiag.log("ocr", name + " " + code + ": " + raw.take(300))
        throw NikaHttpException(code, service.getString(R.string.nika_ocr_http, name, code))
      }
      return JSONObject(raw)
    } finally {
      conn.disconnect()
    }
  }

  private fun online(service: TalkBackService, source: Bitmap, forceAi: Boolean, whole: Boolean): String {
    val services = order(service)
    if (services.isEmpty()) throw Failure(service.getString(R.string.nika_ak_need))
    asked = ""
    var bmp = source
    val longest = maxOf(bmp.width, bmp.height)
    if (longest > 1800) {
      val k = 1800f / longest
      bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
    }
    val jpeg = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 85, jpeg)
    val data = Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)
    val read =
      "First read all the text that is visible in this image, in the reading order, exactly as it is written, " +
        "without translating it. Then, if there is a picture, a photo, an icon or a chart, describe it in one or two " +
        "short sentences. Do not add any comments. Answer in the language with the code " +
        service.resources.configuration.locales.get(0).language + " (the text itself stays as it is written)."
    // Nika 843: "Describe the whole screen": a short picture of the screen, not only its letters.
    val prompt =
      if (!forceAi || !whole) read
      else
        "This is the screen of a phone; the person who asks is blind. Say in a few short sentences what app and what screen " +
          "it is, what is most important on it now, and what the photos and pictures on it show. Then give the main text " +
          "of the screen as it is written, without the time, the battery and the buttons of the bars. Do not add any comments. " +
          "Answer in the language with the code " + service.resources.configuration.locales.get(0).language +
          " (the text itself stays as it is written)."
    val code: (Exception) -> Int = { (it as? NikaHttpException)?.code ?: if (asked == "vivo") 500 else 0 }
    return NikaAiKeys.run(service, NikaAiKeys.VISION, code) { provider, key ->
      // The first error is the one that is thrown, so its service is remembered.
      if (asked.isEmpty()) asked = provider
      if (provider !in PROVIDERS) throw NikaHttpException(404, provider)
      NikaRetry.run(
        "ocr",
        modelOf(service, provider, provider == services.first()),
        provider == "gemini",
        waiting = { main.post { say(service, service.getString(R.string.nika_rt_waiting)) } },
      ) {
        request(service, provider, key, it, data, prompt, forceAi)
      }
    }
  }

  /** The model that the person wrote is for the first service: the others do not know it. */
  private fun modelOf(service: TalkBackService, provider: String, first: Boolean): String {
    val own = if (first) cleanModel(pref(service, PREF_MODEL)) else ""
    val gemini = if (provider == "gemini") cleanModel(pref(service, "nika_tr_gemini_model")) else ""
    return own.ifEmpty { gemini }.ifEmpty { MODELS[provider].orEmpty() }.let { if (provider == "openai") NikaModels.alive(it) else it }
  }

  private fun request(
    service: TalkBackService,
    provider: String,
    key: String,
    model: String,
    data: String,
    prompt: String,
    forceAi: Boolean,
  ): String {
    val out = StringBuilder()
    when (provider) {
      "vivo" -> {
        // The picture is described (and the text on it is read) with BlueLM; the plain OCR of Vivo reads only the text.
        try {
          val tr = NikaTranslator.get(service)
          out.append(if (forceAi) tr.vivoPicture(data, prompt) else tr.vivoOcr(data))
        } catch (e: Failure) {
          throw e
        } catch (e: Exception) {
          NikaDiag.log("ocr", "vivo failed: " + e)
          throw Failure(e.message ?: service.getString(R.string.nika_ocr_fail))
        }
      }
      "gemini" -> {
        val body =
          JSONObject()
            .put(
              "contents",
              JSONArray()
                .put(
                  JSONObject()
                    .put(
                      "parts",
                      JSONArray()
                        .put(JSONObject().put("text", prompt))
                        .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", data))),
                    )
                ),
            )
        val reply =
          post(
            service,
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
            .put(
              "messages",
              JSONArray()
                .put(
                  JSONObject()
                    .put("role", "user")
                    .put(
                      "content",
                      JSONArray()
                        .put(
                          JSONObject()
                            .put("type", "image")
                            .put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", data))
                        )
                        .put(JSONObject().put("type", "text").put("text", prompt)),
                    )
                ),
            )
        val reply =
          post(
            service,
            "Claude",
            "https://api.anthropic.com/v1/messages",
            mapOf("Content-Type" to "application/json", "x-api-key" to key, "anthropic-version" to "2023-06-01"),
            body.toString(),
          )
        val parts = reply.getJSONArray("content")
        for (i in 0 until parts.length()) {
          val part = parts.getJSONObject(i)
          if (part.optString("type") == "text") out.append(part.optString("text", "")).append('\n')
        }
      }
      else -> {
        val base = BASES[provider] ?: throw Failure(service.getString(R.string.nika_ocr_fail))
        val body =
          JSONObject()
            .put("model", model)
            .put(
              "messages",
              JSONArray()
                .put(
                  JSONObject()
                    .put("role", "user")
                    .put(
                      "content",
                      JSONArray()
                        .put(JSONObject().put("type", "text").put("text", prompt))
                        .put(
                          JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + data))
                        ),
                    )
                ),
            )
        val reply =
          post(
            service,
            provider,
            base + "/chat/completions",
            mapOf("Content-Type" to "application/json", "Authorization" to "Bearer " + key),
            body.toString(),
          )
        out.append(reply.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", ""))
      }
    }
    return out.toString()
  }

  // A model name from the settings can have spaces, a prefix "models/" or a second line: the server answers 400.
  private fun cleanModel(raw: String): String {
    var m = raw.trim().lineSequence().firstOrNull()?.trim().orEmpty()
    if (m.startsWith("models/")) m = m.substring(7)
    val sp = m.indexOf(' ')
    if (sp > 0) m = m.substring(0, sp)
    return m
  }

  /** The built-in recognition of the screen reader reads only Latin letters: for Cyrillic languages Tesseract is used. */
  @JvmStatic
  fun wantsCyrillic(context: android.content.Context): Boolean {
    val l = context.resources.configuration.locales.get(0).language
    return l == "uk" || l == "ru" || l == "be"
  }

  /** The text of the picture for the built-in recognition. An empty text means: use the usual recognition. */
  @JvmStatic
  fun captionText(service: android.accessibilityservice.AccessibilityService, bmp: Bitmap): String {
    if (service !is TalkBackService || bmp.isRecycled) return ""
    return try {
      val soft = bmp.copy(Bitmap.Config.ARGB_8888, false) ?: return ""
      val text = offline(service, soft).trim()
      NikaDiag.log("ocr", "caption: picture " + soft.width + "x" + soft.height + ", text length=" + text.length)
      soft.recycle()
      text
    } catch (e: Throwable) {
      NikaDiag.log("ocr", "caption failed: " + e)
      ""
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
