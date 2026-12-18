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
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.utils.NikaDiag
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/** Nika: plays a short sample of a voice of the helper, so that the person hears it before choosing. */
object NikaVoiceSample {
  private const val MODEL = "gemini-2.5-flash-preview-tts"
  @Volatile private var track: AudioTrack? = null
  @Volatile private var token = 0

  private fun log(text: String) = NikaDiag.log("ask", text)

  /** Says the sample in the background; a spoken message tells what went wrong. */
  @JvmStatic
  fun play(app: Context, voice: String) {
    val my = ++token
    stop()
    val key = NikaAskSettings.apiKey(app)
    if (key.isEmpty()) {
      NikaAskSpeak.say(app, R.string.nika_ask_nokey)
      return
    }
    val th =
      Thread(
        {
          val pcm = fetch(app, key, voice)
          if (pcm == null) {
            if (my == token) NikaAskSpeak.say(app, R.string.nika_ask_voice_fail)
          } else if (my == token) {
            playPcm(pcm, my)
          }
        },
        "nika-voice-sample",
      )
    th.isDaemon = true
    th.start()
  }

  @JvmStatic
  fun stop() {
    val t = track
    track = null
    if (t != null) {
      try {
        t.stop()
        t.release()
      } catch (e: Exception) {
        // skip
      }
    }
  }

  private fun fetch(app: Context, key: String, voice: String): ByteArray? {
    val body =
      JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", app.getString(R.string.nika_ask_voice_text))))))
        .put(
          "generationConfig",
          JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put(
              "speechConfig",
              JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice))),
            ),
        )
        .toString()
    var conn: HttpURLConnection? = null
    try {
      conn = URL("https://generativelanguage.googleapis.com/v1beta/models/" + MODEL + ":generateContent").openConnection() as HttpURLConnection
      conn.requestMethod = "POST"
      conn.connectTimeout = 15000
      conn.readTimeout = 40000
      conn.doOutput = true
      conn.setRequestProperty("Content-Type", "application/json")
      conn.setRequestProperty("x-goog-api-key", key)
      conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
      if (code !in 200..299) {
        log("the voice sample failed: " + code + " " + text.take(200))
        if (code == 429 || code == 400 || code == 401 || code == 403) NikaKeys.putAside(key, code == 429)
        return null
      }
      val parts = JSONObject(text).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return null
      for (i in 0 until parts.length()) {
        val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data", "").orEmpty()
        if (data.isNotEmpty()) return Base64.decode(data, Base64.DEFAULT)
      }
      return null
    } catch (e: Exception) {
      log("the voice sample failed: " + e)
      return null
    } finally {
      conn?.disconnect()
    }
  }

  private fun playPcm(pcm: ByteArray, my: Int) {
    try {
      val rate = 24000
      val t =
        AudioTrack.Builder()
          .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
          .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
          .setBufferSizeInBytes(pcm.size)
          .setTransferMode(AudioTrack.MODE_STATIC)
          .build()
      t.write(pcm, 0, pcm.size)
      if (my != token) {
        t.release()
        return
      }
      track = t
      t.play()
    } catch (e: Exception) {
      log("the voice sample is not played: " + e)
    }
  }
}
