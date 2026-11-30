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

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import androidx.preference.PreferenceManager
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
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
  const val PREF_ENGINE = "nika_ocr_engine"
  private const val LANGS = "ukr+rus+eng"
  private const val TESS_URL = "https://github.com/tesseract-ocr/tessdata_fast/raw/main/"

  private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nika-ocr").apply { isDaemon = true } }
  private val main = Handler(Looper.getMainLooper())
  @Volatile private var busy = false

  private class Failure(message: String) : Exception(message)

  @JvmStatic fun isAction(value: String?): Boolean = value == SCREEN || value == FOCUS

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    if (busy) return true
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      say(service, service.getString(R.string.nika_ocr_noapi))
      return true
    }
    var crop: Rect? = null
    if (value == FOCUS) {
      val node = service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      if (node == null) {
        say(service, service.getString(R.string.nika_ocr_nothing))
        return true
      }
      val r = Rect()
      node.getBoundsInScreen(r)
      crop = r
    }
    busy = true
    say(service, service.getString(R.string.nika_ocr_working))
    shoot(service, crop)
    return true
  }

  @RequiresApi(Build.VERSION_CODES.R)
  private fun shoot(service: TalkBackService, crop: Rect?) {
    try {
      service.takeScreenshot(
        Display.DEFAULT_DISPLAY,
        worker,
        object : AccessibilityService.TakeScreenshotCallback {
          override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
            try {
              val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
              val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
              result.hardwareBuffer.close()
              if (soft == null) throw Failure(service.getString(R.string.nika_ocr_fail))
              work(service, soft, crop)
            } catch (e: Exception) {
              finish(service, null, e)
            }
          }

          override fun onFailure(errorCode: Int) {
            NikaDiag.log("ocr", "screenshot error $errorCode")
            finish(service, null, Failure(service.getString(R.string.nika_ocr_fail)))
          }
        },
      )
    } catch (e: RuntimeException) {
      finish(service, null, e)
    }
  }

  private fun work(service: TalkBackService, shot: Bitmap, crop: Rect?) {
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
      val text = if (engine == "offline") offline(service, bmp) else online(service, bmp)
      finish(service, text, null)
    } catch (e: Exception) {
      finish(service, null, e)
    }
  }

  private fun finish(service: TalkBackService, text: String?, error: Exception?) {
    busy = false
    main.post {
      if (error != null) {
        NikaDiag.log("ocr", "failed: $error")
        val m = if (error is Failure) error.message else null
        say(service, m ?: service.getString(R.string.nika_ocr_fail))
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

  private fun online(service: TalkBackService, source: Bitmap): String {
    val key = pref(service, "nika_tr_gemini_key", "pref_gemini_api_key")
    if (key.isEmpty()) throw Failure(service.getString(R.string.nika_ocr_no_key))
    val model = pref(service, "nika_tr_gemini_model").ifEmpty { "gemini-3.8-flash" }
    var bmp = source
    val longest = maxOf(bmp.width, bmp.height)
    if (longest > 1800) {
      val k = 1800f / longest
      bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
    }
    val jpeg = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 85, jpeg)
    val prompt =
      "Read all the text that is visible in this image, in the reading order, exactly as it is written. " +
        "Do not translate it and do not comment. If there is no readable text, describe the image in one or two " +
        "short sentences in the language with the code " + service.resources.configuration.locales.get(0).language + "."
    val conn =
      URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key")
        .openConnection() as HttpURLConnection
    try {
      conn.requestMethod = "POST"
      conn.doOutput = true
      conn.connectTimeout = 15000
      conn.readTimeout = 60000
      conn.setRequestProperty("Content-Type", "application/json")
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
                      .put(
                        JSONObject()
                          .put(
                            "inline_data",
                            JSONObject()
                              .put("mime_type", "image/jpeg")
                              .put("data", Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)),
                          )
                      ),
                  )
              ),
          )
      conn.outputStream.use { it.write(body.toString().toByteArray()) }
      val code = conn.responseCode
      val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
      if (code !in 200..299) {
        NikaDiag.log("ocr", "gemini $code: " + raw.take(300))
        throw Failure(service.getString(R.string.nika_ocr_fail))
      }
      val parts =
        JSONObject(raw).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
      val out = StringBuilder()
      for (i in 0 until parts.length()) out.append(parts.getJSONObject(i).optString("text", ""))
      return out.toString()
    } finally {
      conn.disconnect()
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
