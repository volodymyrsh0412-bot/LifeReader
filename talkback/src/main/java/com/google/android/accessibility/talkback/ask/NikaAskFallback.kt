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
import android.net.Uri
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.gemini.NikaGeminiActions
import com.google.android.accessibility.talkback.nikafocus.NikaGeminiVisual
import com.google.android.accessibility.utils.NikaDiag
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nika: what to do when the limit of the Gemini key is used up: open the ordinary Gemini app and start its voice talk,
 * or go on with a talk phrase by phrase (the recognizer of Android, a text answer of Gemini, the voice of Nika).
 */
object NikaAskFallback {
  const val P_FALLBACK = "nika_ask_fallback"

  private fun log(text: String) = NikaDiag.log("ask", text)

  @JvmStatic
  fun setting(app: Context): String = NikaAskSettings.prefs(app).getString(P_FALLBACK, null)?.takeIf { it.isNotBlank() } ?: "app"

  @JvmStatic
  fun isQuota(reason: String): Boolean {
    val low = reason.lowercase()
    return low.contains("quota") || low.contains("resource_exhausted") || low.contains("429") || low.contains("billing")
  }

  /** The limit is used up: say it and go to the chosen fallback. [source] is what the talk showed: none, camera or screen. */
  @JvmStatic
  fun onQuota(app: Context, source: String = "none") {
    when (setting(app)) {
      "app" -> {
        NikaAskSpeak.say(app, R.string.nika_ask_fb_app)
        openGemini(app, source)
      }
      "phrases" -> {
        NikaAskSpeak.say(app, R.string.nika_ask_fb_phrases)
        Phrases.start(app)
      }
      else -> {
        NikaAskSpeak.say(app, R.string.nika_ask_quota)
        NikaAskPhone.openLimitsPage(app)
      }
    }
  }

  /** There is no key at all: open the ordinary Gemini app in the same mode (camera, screen or voice). */
  @JvmStatic
  fun onNoKey(app: Context, source: String = "none") {
    if (setting(app) == "phrases") {
      NikaAskSpeak.say(app, R.string.nika_ask_nokey)
      return
    }
    NikaAskSpeak.say(app, R.string.nika_ask_fb_nokey)
    openGemini(app, source)
  }

  private val GEMINI_PACKAGES = listOf("com.google.android.apps.bard", "com.google.android.googlequicksearchbox")

  /** Opens the ordinary Gemini app and turns on the same mode: voice, camera or screen. */
  @JvmStatic
  fun openGemini(app: Context, source: String) {
    val action =
      when (source) {
        "camera" -> "nika_gem_video"
        "screen" -> "nika_gem_screen"
        else -> "nika_gem_live"
      }
    NikaAskOnce.runAsync {
      val pm = app.packageManager
      val chosen = NikaGeminiVisual.chosenApp(app)
      val intent =
        (if (chosen.isNotEmpty()) pm.getLaunchIntentForPackage(chosen) else null)
          ?: GEMINI_PACKAGES.firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
      if (intent == null || !NikaAskPhone.launch(app, intent)) {
        NikaAskSpeak.say(app, R.string.nika_ask_fb_noapp)
        return@runAsync
      }
      // Wait until the Gemini window is on the screen, then until it has drawn its buttons.
      var waited = 0
      var shown = false
      while (waited < 16000) {
        Thread.sleep(500)
        waited += 500
        val service = TalkBackService.getInstance() ?: continue
        val pkg = try { service.rootInActiveWindow?.packageName?.toString() } catch (e: RuntimeException) { null }
        if (pkg != null && (pkg == chosen || pkg in GEMINI_PACKAGES)) {
          shown = true
          break
        }
      }
      if (!shown) log("fallback: the Gemini window did not appear")
      Thread.sleep(2500)
      val service = TalkBackService.getInstance()
      if (service != null) NikaGeminiActions.perform(service, action)
    }
  }

  /** A talk phrase by phrase: no tools, only questions and answers, with the memory of the last turns. */
  object Phrases {
    @Volatile var running: Boolean = false
      private set

    private val history = ArrayList<Pair<String, String>>()

    @Volatile private var generation = 0

    @JvmStatic
    fun start(app: Context) {
      if (running) return
      running = true
      history.clear()
      val gen = ++generation
      NikaAskOnce.runAsync {
        val stt = NikaTrStt(app)
        var silent = 0
        val tag = java.util.Locale.getDefault().language.ifEmpty { "uk" }
        while (running && gen == generation) {
          val heard = stt.listen(tag, false, 12000)
          if (!running || gen != generation) break
          if (heard == null) {
            if (stt.lastError == 9) {
              NikaAskSpeak.say(app, R.string.nika_ask_nomic)
              break
            }
            silent++
            if (silent >= 6) {
              NikaAskSpeak.say(app, R.string.nika_ask_fb_end)
              break
            }
            Thread.sleep(500)
            continue
          }
          silent = 0
          val answer = ask(app, heard)
          if (answer == null) {
            Thread.sleep(1500)
            continue
          }
          NikaAskSpeak.say(answer)
          Thread.sleep(Math.min(20000L, 1500L + answer.length * 70L))
        }
        running = false
        NikaAskService.stopIfIdle(app)
      }
    }

    @JvmStatic
    fun stop() {
      running = false
      generation++
    }

    private fun ask(app: Context, text: String): String? {
      val key = NikaAskSettings.apiKey(app)
      if (key.isEmpty()) return null
      history.add(Pair("user", text))
      while (history.size > 12) history.removeAt(0)
      val contents = JSONArray()
      for (h in history) contents.put(JSONObject().put("role", h.first).put("parts", JSONArray().put(JSONObject().put("text", h.second))))
      val body =
        JSONObject()
          .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", NikaAskPrompts.shortSystem(app)))))
          .put("contents", contents)
          .toString()
      var conn: HttpURLConnection? = null
      try {
        conn = URL("https://generativelanguage.googleapis.com/v1beta/models/" + NikaAskSettings.textModel(app) + ":generateContent").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 45000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", key)
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
          log("phrases: " + code + " " + raw.take(200))
          if (code == 429 || code == 400 || code == 401 || code == 403) {
            NikaKeys.putAside(key, code == 429)
            if (NikaKeys.other(NikaAskSettings.apiKeyRaw(app), key) != null) {
              history.removeAt(history.size - 1)
              conn.disconnect()
              return ask(app, text)
            }
          }
          NikaAskSpeak.say(app, if (code == 429) R.string.nika_ask_quota else R.string.nika_ask_failed)
          if (code == 429) {
            running = false
            NikaAskPhone.openLimitsPage(app)
          }
          history.removeAt(history.size - 1)
          return null
        }
        val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) for (i in 0 until parts.length()) sb.append(parts.optJSONObject(i)?.optString("text", "").orEmpty())
        val answer = sb.toString().replace("*", "").replace("#", "").trim()
        if (answer.isEmpty()) {
          history.removeAt(history.size - 1)
          return null
        }
        history.add(Pair("model", answer))
        return answer
      } catch (e: Exception) {
        log("phrases failed: " + e)
        NikaAskSpeak.say(app, R.string.nika_ask_offline)
        history.removeAt(history.size - 1)
        return null
      } finally {
        conn?.disconnect()
      }
    }
  }
}
