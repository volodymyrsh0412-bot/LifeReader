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
import android.util.Base64
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** Nika: short answers without a live conversation: one picture, one answer, said by Nika's own voice. */
object NikaAskOnce {
  private val pool = Executors.newCachedThreadPool { r -> Thread(r, "nika-ask-once").apply { isDaemon = true } }

  private val count = java.util.concurrent.atomic.AtomicInteger(0)

  val busy: Boolean
    get() = count.get() > 0

  @Volatile private var watching = false
  @Volatile private var generation = 0

  @JvmStatic fun isWatching(): Boolean = watching

  private fun log(text: String) = NikaDiag.log("ask", text)

  /** Sends pictures and a question; returns the text of the answer or null with a spoken reason. */
  private fun generate(app: Context, system: String, question: String, images: List<ByteArray>): String? {
    val key = NikaAskSettings.apiKey(app)
    if (key.isEmpty()) {
      NikaAskSpeak.say(app, R.string.nika_ask_nokey)
      return null
    }
    val parts = JSONArray()
    for (img in images) {
      parts.put(
        JSONObject()
          .put(
            "inlineData",
            JSONObject().put("mimeType", "image/jpeg").put("data", Base64.encodeToString(img, Base64.NO_WRAP)),
          )
      )
    }
    parts.put(JSONObject().put("text", question))
    val body =
      JSONObject()
        .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        .toString()
    val model = NikaAskSettings.textModel(app)
    var conn: HttpURLConnection? = null
    try {
      conn = URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent").openConnection() as HttpURLConnection
      conn.requestMethod = "POST"
      conn.connectTimeout = 15000
      conn.readTimeout = 45000
      conn.doOutput = true
      conn.setRequestProperty("Content-Type", "application/json")
      conn.setRequestProperty("x-goog-api-key", key)
      conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
      if (code !in 200..299) {
        log("the answer failed: " + code + " " + text.take(300))
        if (code == 429 || code == 400 || code == 401 || code == 403) {
          // Several keys can be written separated by commas: this one is put aside and the next one is tried.
          NikaKeys.putAside(key, code == 429)
          if (NikaKeys.other(NikaAskSettings.apiKeyRaw(app), key) != null) {
            log("the key is put aside, the next key is tried")
            conn.disconnect()
            return generate(app, system, question, images)
          }
        }
        NikaAskSpeak.say(
          app,
          when (code) {
            400, 401, 403 -> R.string.nika_ask_key_bad
            429 -> R.string.nika_ask_quota
            else -> R.string.nika_ask_failed
          },
        )
        if (code == 429) NikaAskPhone.openLimitsPage(app)
        return null
      }
      val parts2 = JSONObject(text).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
      val sb = StringBuilder()
      if (parts2 != null) for (i in 0 until parts2.length()) sb.append(parts2.optJSONObject(i)?.optString("text", "").orEmpty())
      val answer = sb.toString().trim()
      if (answer.isEmpty()) {
        NikaAskSpeak.say(app, R.string.nika_ask_empty)
        return null
      }
      return answer
    } catch (e: java.io.IOException) {
      log("the network failed: " + e)
      NikaAskSpeak.say(app, R.string.nika_ask_offline)
      return null
    } catch (e: Exception) {
      log("the answer failed: " + e)
      NikaAskSpeak.say(app, R.string.nika_ask_failed)
      return null
    } finally {
      conn?.disconnect()
    }
  }

  /** One answer about the screen. */
  @JvmStatic
  fun screenOnce(app: Context) {
    NikaAskSession.attach(app)
    run {
      val service = TalkBackService.getInstance() ?: return@run
      NikaAskSpeak.say(app, R.string.nika_ask_wait)
      val latch = java.util.concurrent.CountDownLatch(1)
      var bmp: android.graphics.Bitmap? = null
      // Nika 846: the question about the hidden screen may wait for the answer of the person.
      NikaAskScreen.shoot(service, true) {
        bmp = it
        latch.countDown()
      }
      latch.await(40, java.util.concurrent.TimeUnit.SECONDS)
      val b = bmp
      if (b == null) {
        NikaAskSpeak.say(app, R.string.nika_ask_noshot)
        return@run
      }
      val text = NikaAskScreen.screenText(service, 3000)
      val answer =
        generate(
          app,
          NikaAskPrompts.shortSystem(app),
          "Опиши, що зараз на екрані телефона. Текст елементів екрана для допомоги: " + text,
          listOf(NikaAskScreen.jpeg(b, 1280, 75)),
        )
      if (answer != null) NikaAskSpeak.say(clean(answer))
    }
  }

  /** One answer about what the camera sees. */
  @JvmStatic
  fun cameraOnce(app: Context) {
    NikaAskSession.attach(app)
    NikaAskSpeak.say(app, R.string.nika_ask_wait)
    val pic = NikaAskSession.pictureForAnswer(app)
    if (pic == null) {
      NikaAskSpeak.say(app, R.string.nika_ask_nocamera)
      return
    }
    val answer = generate(app, NikaAskPrompts.shortSystem(app), "Опиши, що видно на фото з камери телефона, і чим я можу бути корисною. Якщо щось важливо - прочитай текст.", listOf(pic))
    if (answer != null) NikaAskSpeak.say(clean(answer))
  }

  private fun clean(s: String): String = s.replace("*", "").replace("#", "").trim()

  /** Watches the screen and says only what has changed. */
  @JvmStatic
  fun watchScreen(app: Context, on: Boolean) {
    if (!on) {
      watching = false
      generation++
      return
    }
    if (watching) return
    NikaAskSession.attach(app)
    watching = true
    count.incrementAndGet()
    val gen = ++generation
    NikaAskSpeak.say(app, R.string.nika_ask_watch_on)
    pool.execute {
      try {
        var prev: ByteArray? = null
        var prevSmall: IntArray? = null
        while (watching && gen == generation) {
          val service = TalkBackService.getInstance() ?: break
          val latch = java.util.concurrent.CountDownLatch(1)
          var bmp: android.graphics.Bitmap? = null
          NikaAskScreen.shoot(service) {
            bmp = it
            latch.countDown()
          }
          latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
          val b = bmp
          if (b != null) {
            val small = android.graphics.Bitmap.createScaledBitmap(b, 24, 48, true)
            val px = IntArray(24 * 48)
            small.getPixels(px, 0, 24, 0, 0, 24, 48)
            val cur = NikaAskScreen.jpeg(b, 1024, 60)
            val old = prevSmall
            val oldJpeg = prev
            if (old != null && oldJpeg != null && differs(old, px)) {
              val answer =
                generate(
                  app,
                  NikaAskPrompts.shortSystem(app),
                  "Перша картинка - екран раніше, друга - екран зараз. Скажи одним коротким реченням, що змінилося важливого для людини, яка не бачить екран. Якщо нічого важливого не змінилося, відповідай тільки словом НІЧОГО.",
                  listOf(oldJpeg, cur),
                )
              if (answer != null && !answer.trim().uppercase().startsWith("НІЧОГО") && watching && gen == generation) {
                NikaAskSpeak.say(clean(answer))
              }
            }
            prev = cur
            prevSmall = px
          }
          var waited = 0
          val total = Math.max(2, NikaAskSettings.watchSeconds(app)) * 1000
          while (waited < total && watching && gen == generation) {
            Thread.sleep(250)
            waited += 250
          }
        }
      } catch (e: Exception) {
        log("the watching failed: " + e)
      } finally {
        count.decrementAndGet()
        if (gen == generation) watching = false
        NikaAskService.stopIfIdle(app)
      }
    }
  }

  private fun differs(a: IntArray, b: IntArray): Boolean {
    var changed = 0
    for (i in a.indices) {
      val d =
        Math.abs(((a[i] shr 16) and 0xFF) - ((b[i] shr 16) and 0xFF)) +
          Math.abs(((a[i] shr 8) and 0xFF) - ((b[i] shr 8) and 0xFF)) +
          Math.abs((a[i] and 0xFF) - (b[i] and 0xFF))
      if (d > 60) changed++
    }
    return changed > a.size / 40
  }

  @JvmStatic
  fun runAsync(block: () -> Unit) {
    count.incrementAndGet()
    pool.execute {
      try {
        block()
      } catch (e: Exception) {
        log("the answer failed: " + e)
      } finally {
        count.decrementAndGet()
      }
    }
  }

  /** The answer of the server to a short request with one key: the code, or throws IOException; [answered] tells that the server has answered. */
  private fun checkOne(app: Context, key: String, answered: BooleanArray): Int {
    var conn: HttpURLConnection? = null
    try {
      val body =
        JSONObject()
          .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", "ok")))))
          .put("generationConfig", JSONObject().put("maxOutputTokens", 8))
          .toString()
      // Try the chosen model, then a second name; a busy server is tried once more after a pause.
      val models = listOf(NikaAskSettings.textModel(app), "gemini-flash-latest", "gemini-2.5-flash").distinct()
      var code = 0
      var tries = 0
      var index = 0
      while (index < models.size && tries < 4) {
        tries++
        conn?.disconnect()
        conn = URL("https://generativelanguage.googleapis.com/v1beta/models/" + models[index] + ":generateContent").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", key)
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        code = conn.responseCode
        log("the key check: " + code + " (" + models[index] + ")")
        answered[0] = true
        if (code == 404) {
          index++
        } else if (code == 500 || code == 503) {
          if (tries >= 2) break
          Thread.sleep(2500)
        } else {
          break
        }
      }
      return code
    } finally {
      conn?.disconnect()
    }
  }

  /** Checks the Gemini key (or every key, when several are written separated by commas): does it work, is it accepted, is the limit used up. The result is spoken. */
  @JvmStatic
  fun checkKey(app: Context) {
    runAsync {
      val keys = NikaKeys.split(NikaAskSettings.apiKeyRaw(app))
      if (keys.isEmpty()) {
        NikaAskSpeak.say(app, R.string.nika_ask_nokey)
        return@runAsync
      }
      NikaAskSpeak.say(app, R.string.nika_ask_checking)
      val answered = BooleanArray(1)
      try {
        val codes = keys.map { checkOne(app, it, answered) }
        for (i in keys.indices) {
          if (codes[i] in 200..299) NikaKeys.clearAside(keys[i]) else if (codes[i] == 429 || codes[i] in 400..403) NikaKeys.putAside(keys[i], codes[i] == 429)
        }
        val good = codes.count { it in 200..299 }
        val code = codes.firstOrNull { it !in 200..299 } ?: codes[0]
        when {
          good == codes.size -> NikaAskSpeak.say(app, R.string.nika_ask_key_ok)
          good > 0 -> NikaAskSpeak.say(app.getString(R.string.nika_ask_keys_some, good, codes.size))
          code == 400 || code == 401 || code == 403 -> NikaAskSpeak.say(app, R.string.nika_ask_key_bad)
          code == 429 -> {
            NikaAskSpeak.say(app, R.string.nika_ask_quota)
            NikaAskPhone.openLimitsPage(app)
          }
          code == 404 -> NikaAskSpeak.say(app, R.string.nika_ask_check_model)
          code == 500 || code == 503 -> NikaAskSpeak.say(app, R.string.nika_ask_check_busy)
          else -> NikaAskSpeak.say(app.getString(R.string.nika_ask_check_code, code))
        }
      } catch (e: java.io.IOException) {
        // If the server of Google has answered already, there is a connection: it is only busy.
        NikaAskSpeak.say(app, if (answered[0]) R.string.nika_ask_check_busy else R.string.nika_ask_offline)
      } catch (e: Exception) {
        NikaAskSpeak.say(app, R.string.nika_ask_failed)
      }
    }
  }
}
