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

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import android.util.Base64
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Nika: the live conversation with the AI helper (the Gemini Live API) and everything the helper
 * can do on the phone: look through the camera or at the screen, switch the torch, take photos
 * and screenshots, record video. The helper calls these actions as "tools" by voice commands.
 */
object NikaAskSession {
  private const val TAG = "ask"
  private const val HOST = "generativelanguage.googleapis.com"
  private const val PATH = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="
  private val FALLBACK_MODELS = listOf("gemini-3.8-live", "gemini-3.1-flash-live-preview")

  private val pool = Executors.newCachedThreadPool { r -> Thread(r, "nika-ask").apply { isDaemon = true } }
  private val scheduler = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "nika-ask-timer").apply { isDaemon = true } }

  @Volatile private var appContext: Context? = null
  @Volatile private var ws: NikaAskWs? = null
  @Volatile private var setupDone = false
  @Volatile private var fullSetup = true
  @Volatile private var resumeHandle: String? = null
  @Volatile private var reconnects = 0
  @Volatile private var modelIndex = 0
  /** Free keys get no quota for the web search of the new models: after such an answer the search is left out. */
  @Volatile private var noSearch = false
  @Volatile private var searchSent = false
  @Volatile private var quotaSwitched = false
  /** The key of the connection that is open now (several keys can be written separated by commas). */
  @Volatile private var usedKey = ""
  @Volatile private var firstSetup = true
  @Volatile private var wantVideo = "none"
  @Volatile private var videoSource = "none"
  @Volatile private var bargeAllowed = true
  @Volatile private var player: Player? = null
  @Volatile private var audioRecord: AudioRecord? = null
  @Volatile private var camera: NikaAskCamera? = null
  private var screenJob: ScheduledFuture<*>? = null
  private var limitJob: ScheduledFuture<*>? = null
  private var savedMode = AudioManager.MODE_NORMAL
  private var savedSpeaker = false
  private var routeChanged = false

  @Volatile
  var active: Boolean = false
    private set

  /** True when nothing of the helper works, so the service of the helper can stop. */
  @JvmStatic
  fun idle(): Boolean = !active && camera == null && screenJob == null

  @JvmStatic fun recording(): Boolean = camera?.recording == true

  @JvmStatic fun paused(): Boolean = camera?.paused == true

  private val PHONE_TOOLS = setOf("call_person", "call_number", "send_sms", "open_app", "set_alarm", "show_alarms", "set_timer", "add_reminder", "navigate")
  private val SCREEN_TOOLS = setOf("click_element", "click_at", "scroll", "press_back", "press_home", "type_text")

  private fun log(text: String) = NikaDiag.log(TAG, text)

  /** Ends the conversation after a pause, so that the helper can say goodbye. */
  @JvmStatic
  fun endSoon(ms: Long) {
    scheduler.schedule({ endLive() }, ms, TimeUnit.MILLISECONDS)
  }

  @JvmStatic
  fun endSoon(ms: Int) = endSoon(ms.toLong())

  private fun hasPermission(context: Context, permission: String): Boolean =
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

  // ------------------------------------------------------------------ the conversation

  /** Starts the conversation. [video] is camera, screen or none. Returns false when it cannot start. */
  @Synchronized
  @JvmStatic
  fun startLive(context: Context, video: String): Boolean {
    if (active) return true
    val app = context.applicationContext ?: context
    appContext = app
    if (NikaAskSettings.apiKey(app).isEmpty()) {
      NikaAskFallback.onNoKey(app, video)
      return false
    }
    if (!hasPermission(app, Manifest.permission.RECORD_AUDIO)) {
      NikaAskSpeak.say(app, R.string.nika_ask_nomic)
      return false
    }
    active = true
    setupDone = false
    fullSetup = true
    firstSetup = true
    resumeHandle = null
    reconnects = 0
    modelIndex = 0
    quotaSwitched = false
    wantVideo = video
    videoSource = "none"
    routeAudio(app)
    log("the conversation starts, video=" + video + ", model=" + models(app)[0] + ", barge=" + bargeAllowed)
    NikaAskSpeak.say(app, R.string.nika_ask_connecting)
    connect()
    val limit = NikaAskSettings.limitMinutes(app)
    if (limit > 0) {
      limitJob = scheduler.schedule({ if (active) limitReached() }, limit.toLong(), TimeUnit.MINUTES)
    }
    return true
  }

  private fun models(app: Context): List<String> {
    val list = ArrayList<String>()
    list.add(NikaAskSettings.liveModel(app))
    for (m in FALLBACK_MODELS) if (!list.contains(m)) list.add(m)
    return list
  }

  private fun limitReached() {
    val app = appContext ?: return
    NikaAskSpeak.say(app, R.string.nika_ask_limit)
    endLive()
  }

  private fun hasHeadset(am: AudioManager): Boolean {
    return try {
      for (d in am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
        when (d.type) {
          AudioDeviceInfo.TYPE_WIRED_HEADSET,
          AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
          AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
          AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
          AudioDeviceInfo.TYPE_USB_HEADSET -> return true
          else -> {}
        }
      }
      false
    } catch (e: Exception) {
      false
    }
  }

  @Suppress("DEPRECATION")
  private fun routeAudio(app: Context) {
    try {
      val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      savedMode = am.mode
      savedSpeaker = am.isSpeakerphoneOn
      am.mode = AudioManager.MODE_IN_COMMUNICATION
      val headset = hasHeadset(am)
      if (!headset) am.isSpeakerphoneOn = true
      routeChanged = true
      bargeAllowed =
        when (NikaAskSettings.barge(app)) {
          "on" -> true
          "off" -> false
          else -> headset
        }
    } catch (e: Exception) {
      log("the sound route failed: " + e)
    }
  }

  @Suppress("DEPRECATION")
  private fun restoreAudio(app: Context) {
    if (!routeChanged) return
    routeChanged = false
    try {
      val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      am.isSpeakerphoneOn = savedSpeaker
      am.mode = savedMode
    } catch (e: Exception) {
      log("the sound route was not restored: " + e)
    }
  }

  private fun connect() {
    val app = appContext ?: return
    val key = NikaAskSettings.apiKey(app)
    usedKey = key
    val holder = arrayOfNulls<NikaAskWs>(1)
    val listener =
      object : NikaAskWs.Listener {
        override fun onOpen() {
          val s = holder[0] ?: return
          if (s !== ws) return
          s.send(buildSetup(app, fullSetup))
        }

        override fun onMessage(text: String) {
          val s = holder[0] ?: return
          if (s !== ws) return
          handle(text)
        }

        override fun onClosed(code: Int, reason: String) {
          val s = holder[0] ?: return
          if (s !== ws) return
          closed(code, reason)
        }
      }
    val socket = NikaAskWs(HOST, PATH + key, listener)
    holder[0] = socket
    ws = socket
    pool.execute { socket.run() }
  }

  private fun buildSetup(app: Context, full: Boolean): String {
    val locationOk = NikaAskSettings.location(app) != "never" && NikaAskLocation.allowed(app)
    val model = models(app)[Math.min(modelIndex, models(app).size - 1)]
    val speech =
      JSONObject()
        .put(
          "voiceConfig",
          JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", NikaAskSettings.voice(app))),
        )
    val gen = JSONObject().put("responseModalities", JSONArray().put("AUDIO")).put("speechConfig", speech)
    val setup = JSONObject()
    setup.put("model", "models/" + model)
    setup.put("generationConfig", gen)
    setup.put(
      "systemInstruction",
      JSONObject().put("parts", JSONArray().put(JSONObject().put("text", NikaAskPrompts.system(app, locationOk)))),
    )
    val tools = JSONArray()
    searchSent = full && !noSearch && NikaAskSettings.webSearch(app)
    if (searchSent) tools.put(JSONObject().put("googleSearch", JSONObject()))
    tools.put(JSONObject().put("functionDeclarations", NikaAskPrompts.functions(locationOk)))
    setup.put("tools", tools)
    if (full) {
      setup.put("inputAudioTranscription", JSONObject())
      setup.put("outputAudioTranscription", JSONObject())
      val resumption = JSONObject()
      val h = resumeHandle
      if (h != null) resumption.put("handle", h)
      setup.put("sessionResumption", resumption)
      setup.put("realtimeInputConfig", JSONObject().put("turnCoverage", "TURN_INCLUDES_AUDIO_ACTIVITY_AND_ALL_VIDEO"))
    }
    log("setup is sent: model=" + model + ", full=" + full + ", tools=" + tools.length())
    return JSONObject().put("setup", setup).toString()
  }

  private fun closed(code: Int, reason: String) {
    log("the connection closed: code=" + code + ", " + reason.take(300))
    if (!active) return
    val app = appContext ?: return
    if (NikaAskFallback.isQuota(reason)) {
      if (!setupDone) {
        if (searchSent && !noSearch) {
          // Often the quota is missing only for the web search: try again without it.
          noSearch = true
          fullSetup = true
          log("no quota: the web search is left out, a new try")
          connect()
          return
        }
        if (nextKey(app)) return
        if (!quotaSwitched && modelIndex + 1 < models(app).size) {
          quotaSwitched = true
          modelIndex++
          fullSetup = true
          log("no quota: the next model is tried")
          connect()
          return
        }
      }
      val source = if (setupDone) videoSource else wantVideo
      endLive()
      NikaAskFallback.onQuota(app, source)
      return
    }
    if (!setupDone) {
      if (fullSetup) {
        // The server may not know some of the extra settings: try the short setup.
        fullSetup = false
        connect()
        return
      }
      val bad = reason.contains("not found", true) || reason.contains("not supported", true) || reason.contains("is not", true)
      if (bad && modelIndex + 1 < models(app).size) {
        modelIndex++
        fullSetup = true
        connect()
        return
      }
      failed(reason)
      return
    }
    if (resumeHandle != null && reconnects < 3) {
      reconnects++
      setupDone = false
      log("the connection is renewed, try " + reconnects)
      connect()
      return
    }
    NikaAskSpeak.say(app, R.string.nika_ask_lost)
    endLive()
  }

  /** The key has no quota or is not accepted: if the person wrote another key, it is tried (true when a new try started). */
  private fun nextKey(app: Context, spentQuota: Boolean = true): Boolean {
    val current = usedKey
    if (spentQuota) NikaKeys.putAside(current, true)
    if (NikaKeys.other(NikaAskSettings.apiKeyRaw(app), current) == null) return false
    log("the key is put aside, the next key is tried")
    fullSetup = true
    connect()
    return true
  }

  private fun failed(reason: String) {
    val app = appContext ?: return
    val res =
      when {
        reason.contains("API key", true) || reason.contains("API_KEY", true) || reason.contains(" 400") || reason.contains(" 401") || reason.contains(" 403") || reason.contains("PERMISSION", true) -> R.string.nika_ask_key_bad
        reason.contains("quota", true) || reason.contains("RESOURCE_EXHAUSTED", true) || reason.contains(" 429") || reason.contains("billing", true) -> R.string.nika_ask_quota
        reason.contains("UnknownHost", true) || reason.contains("timed out", true) || reason.contains("Unable to resolve", true) -> R.string.nika_ask_offline
        else -> R.string.nika_ask_failed
      }
    log("the conversation did not start: " + reason.take(400))
    if (res == R.string.nika_ask_key_bad && !setupDone) {
      NikaKeys.putAside(usedKey, false)
      if (nextKey(app, false)) return
    }
    val source = if (setupDone) videoSource else wantVideo
    endLive()
    if (res == R.string.nika_ask_quota) NikaAskFallback.onQuota(app, source) else NikaAskSpeak.say(app, res)
  }

  private fun onSetupComplete() {
    val app = appContext ?: return
    val first = firstSetup
    firstSetup = false
    setupDone = true
    reconnects = 0
    log("the helper is ready")
    if (player == null) player = Player()
    startMic(app)
    if (first) {
      NikaAskBeep.play(1)
      NikaAskSpeak.say(app, R.string.nika_ask_ready)
      pool.execute {
        when (wantVideo) {
          "camera" -> runTool("set_camera", JSONObject().put("on", true))
          "screen" -> runTool("set_screen_sharing", JSONObject().put("on", true))
        }
      }
    }
  }

  private fun handle(text: String) {
    val j =
      try {
        JSONObject(text)
      } catch (e: JSONException) {
        return
      }
    if (j.has("setupComplete")) {
      onSetupComplete()
      return
    }
    val upd = j.optJSONObject("sessionResumptionUpdate")
    if (upd != null) {
      val h = upd.optString("newHandle", "")
      if (h.isNotEmpty() && upd.optBoolean("resumable", true)) resumeHandle = h
    }
    if (j.has("goAway")) log("the server will close the connection soon")
    val tc = j.optJSONObject("toolCall")
    if (tc != null) onToolCall(tc)
    val sc = j.optJSONObject("serverContent") ?: return
    if (sc.optBoolean("interrupted", false)) player?.flush()
    if (sc.optBoolean("turnComplete", false)) hushed = false
    val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
    if (parts != null && !hushed) {
      for (i in 0 until parts.length()) {
        val inline = parts.optJSONObject(i)?.optJSONObject("inlineData")
        if (inline == null) continue
        val data = inline.optString("data", "")
        if (data.isEmpty()) continue
        val pcm = Base64.decode(data, Base64.DEFAULT)
        player?.enqueue(pcm, rateOf(inline.optString("mimeType", "")))
      }
    }
    val heard = sc.optJSONObject("inputTranscription")?.optString("text", "").orEmpty()
    if (heard.isNotEmpty()) {
      hushed = false
      log("person: " + heard)
    }
    val said = sc.optJSONObject("outputTranscription")?.optString("text", "").orEmpty()
    if (said.isNotEmpty()) log("Nika: " + said)
  }

  private fun rateOf(mime: String): Int {
    val m = Regex("rate=(\\d+)").find(mime)
    return m?.groupValues?.get(1)?.toIntOrNull() ?: 24000
  }

  // ------------------------------------------------------------------ the sound

  private class Player {
    private val queue = LinkedBlockingQueue<ByteArray>()
    @Volatile private var track: AudioTrack? = null
    @Volatile private var rate = 0
    @Volatile private var playUntil = 0L
    @Volatile private var running = true

    init {
      make(24000)
      val t = Thread({ loop() }, "nika-ask-play")
      t.isDaemon = true
      t.start()
    }

    @Synchronized
    private fun make(newRate: Int) {
      try {
        track?.stop()
        track?.release()
      } catch (e: Exception) {
        // skip
      }
      rate = newRate
      val min = AudioTrack.getMinBufferSize(newRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
      val t =
        AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
              .build()
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setSampleRate(newRate)
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build()
          )
          .setBufferSizeInBytes(Math.max(min, newRate))
          .setTransferMode(AudioTrack.MODE_STREAM)
          .build()
      t.play()
      track = t
    }

    fun enqueue(pcm: ByteArray, sampleRate: Int) {
      if (sampleRate != rate && sampleRate > 0) make(sampleRate)
      queue.offer(pcm)
    }

    private fun loop() {
      while (running) {
        val b = queue.poll(250, TimeUnit.MILLISECONDS) ?: continue
        val t = track ?: continue
        val start = SystemClock.elapsedRealtime()
        var off = 0
        while (off < b.size && running) {
          val n = t.write(b, off, b.size - off)
          if (n < 0) break
          off += n
        }
        val ms = b.size * 1000L / (rate * 2L)
        playUntil = Math.max(playUntil, start) + ms
      }
    }

    fun playing(): Boolean = SystemClock.elapsedRealtime() < playUntil + 300L

    fun flush() {
      queue.clear()
      playUntil = 0L
      try {
        track?.pause()
        track?.flush()
        track?.play()
      } catch (e: Exception) {
        // skip
      }
    }

    fun release() {
      running = false
      queue.clear()
      try {
        track?.stop()
        track?.release()
      } catch (e: Exception) {
        // skip
      }
      track = null
    }
  }

  private fun startMic(app: Context) {
    if (audioRecord != null) return
    try {
      val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
      val rec =
        AudioRecord(
          MediaRecorder.AudioSource.VOICE_COMMUNICATION,
          16000,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
          Math.max(min, 8192),
        )
      if (rec.state != AudioRecord.STATE_INITIALIZED) {
        rec.release()
        log("the microphone did not start")
        NikaAskSpeak.say(app, R.string.nika_ask_nomic)
        endLive()
        return
      }
      try {
        if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.setEnabled(true)
        if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.setEnabled(true)
      } catch (e: Exception) {
        log("the echo filter is not available: " + e)
      }
      rec.startRecording()
      audioRecord = rec
      val t = Thread({ micLoop(rec) }, "nika-ask-mic")
      t.isDaemon = true
      t.start()
    } catch (e: Exception) {
      log("the microphone failed: " + e)
      NikaAskSpeak.say(app, R.string.nika_ask_nomic)
      endLive()
    }
  }

  private fun micLoop(rec: AudioRecord) {
    val buf = ByteArray(1280)
    while (active && audioRecord === rec) {
      var got = 0
      while (got < buf.size && active && audioRecord === rec) {
        val n = rec.read(buf, got, buf.size - got)
        if (n < 0) return
        got += n
      }
      if (got < buf.size) continue
      val sock = ws
      if (sock == null || !sock.isOpen || !setupDone) continue
      if (!bargeAllowed && player?.playing() == true) java.util.Arrays.fill(buf, 0.toByte())
      sock.send(
        "{\"realtimeInput\":{\"audio\":{\"data\":\"" + Base64.encodeToString(buf, Base64.NO_WRAP) +
          "\",\"mimeType\":\"audio/pcm;rate=16000\"}}}"
      )
    }
  }

  private fun sendFrame(jpeg: ByteArray) {
    val sock = ws
    if (sock == null || !sock.isOpen || !setupDone) return
    sock.send(
      "{\"realtimeInput\":{\"video\":{\"data\":\"" + Base64.encodeToString(jpeg, Base64.NO_WRAP) +
        "\",\"mimeType\":\"image/jpeg\"}}}"
    )
  }

  // ------------------------------------------------------------------ the tools

  private fun onToolCall(tc: JSONObject) {
    val calls = tc.optJSONArray("functionCalls") ?: return
    pool.execute {
      val answers = JSONArray()
      for (i in 0 until calls.length()) {
        val c = calls.optJSONObject(i) ?: continue
        val name = c.optString("name", "")
        val id = c.optString("id", "")
        val args = c.optJSONObject("args") ?: JSONObject()
        log("tool: " + name + " " + args)
        val result =
          try {
            runTool(name, args)
          } catch (e: Throwable) {
            JSONObject().put("error", e.toString())
          }
        log("tool result: " + name + " -> " + result.toString().take(200))
        answers.put(JSONObject().put("id", id).put("name", name).put("response", result))
      }
      ws?.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", answers)).toString())
    }
  }

  private fun ok(message: String): JSONObject =
    JSONObject()
      .put("result", message)
      .put("say_it", "Tell the person aloud, in one short sentence, what was done (for example: the torch is on, the screenshot is saved, the photo is saved, the volume is lower). Do not stay silent.")

  private fun err(message: String): JSONObject = JSONObject().put("error", message)

  /** Runs one action of the helper; also used directly by the gestures. */
  @JvmStatic
  fun runTool(name: String, args: JSONObject): JSONObject {
    val app = appContext ?: return err("not ready")
    if (name in PHONE_TOOLS && active && videoSource != "none") {
      return err("this works only in the voice mode: first turn off the camera and the screen sharing (set_camera off, set_screen_sharing off), then do it")
    }
    if (name in SCREEN_TOOLS && videoSource != "screen") {
      return err("this works only while you watch the screen: first call set_screen_sharing on")
    }
    val service = TalkBackService.getInstance()
    if (name in SCREEN_TOOLS && service == null) return err("the screen reader is not running")
    return when (name) {
      "remember_name" -> NikaAskPhone.rememberName(app, args)
      "call_person" -> NikaAskPhone.callPerson(app, args)
      "call_number" -> NikaAskPhone.callNumber(app, args)
      "send_sms" -> NikaAskPhone.sendSms(app, args)
      "open_app" -> NikaAskPhone.openApp(app, args)
      "set_alarm" -> NikaAskPhone.setAlarm(app, args)
      "show_alarms" -> NikaAskPhone.showAlarms(app)
      "set_timer" -> NikaAskPhone.setTimer(app, args)
      "add_reminder" -> NikaAskPhone.addReminder(app, args)
      "navigate" -> NikaAskPhone.navigate(app, args)
      "set_volume" -> NikaAskPhone.setVolume(app, args)
      "get_info" -> NikaAskPhone.getInfo(app, args)
      "click_element" -> NikaAskUi.clickElement(service!!, args)
      "click_at" -> NikaAskUi.clickAt(service!!, args)
      "scroll" -> NikaAskUi.scroll(service!!, args)
      "press_back" -> NikaAskUi.back(service!!)
      "press_home" -> NikaAskUi.home(service!!)
      "type_text" -> NikaAskUi.typeText(service!!, args)
      "set_camera" -> if (args.optBoolean("on", true)) cameraOn(app) else cameraOff()
      "set_flashlight" -> flashlight(app, args.optBoolean("on", true))
      "look_at_screen" -> lookAtScreen()
      "set_screen_sharing" -> if (args.optBoolean("on", true)) screenOn() else screenOff()
      "take_photo" -> takePhoto(app)
      "take_screenshot" -> saveScreenshot(app)
      "record_video" -> recordVideo(app, args.optString("action", ""))
      "get_location" -> location(app)
      "end_conversation" -> {
        scheduler.schedule({ endLive() }, 2500, TimeUnit.MILLISECONDS)
        ok("the conversation ends in a moment")
      }
      else -> err("unknown action")
    }
  }

  private val cameraListener =
    object : NikaAskCamera.Listener {
      override fun onFrame(jpeg: ByteArray) {
        if (videoSource == "camera") sendFrame(jpeg)
      }

      override fun onDark() {
        val app = appContext ?: return
        if (NikaAskSettings.autoTorch(app) && camera?.hasFlash() == true) {
          log("it is dark: the torch is on")
          camera?.setTorch(true)
        }
      }

      override fun onProblem(message: String) {
        log("camera: " + message)
      }
    }

  @Synchronized
  private fun ensureCamera(app: Context): Boolean {
    val existing = camera
    if (existing != null && existing.opened) return true
    if (!hasPermission(app, Manifest.permission.CAMERA)) return false
    val c = NikaAskCamera(app, cameraListener)
    c.autoTorch = NikaAskSettings.autoTorch(app)
    camera = c
    val latch = CountDownLatch(1)
    var good = false
    c.open {
      good = it
      latch.countDown()
    }
    latch.await(8, TimeUnit.SECONDS)
    if (!good) {
      c.close()
      camera = null
    }
    return good
  }

  @Synchronized
  private fun closeCameraIfUnused() {
    val c = camera ?: return
    if (c.recording || videoSource == "camera") return
    c.close()
    camera = null
  }

  private fun cameraOn(app: Context): JSONObject {
    if (!hasPermission(app, Manifest.permission.CAMERA)) return err("the person did not allow the camera")
    stopScreenJob()
    if (!ensureCamera(app)) return err("the camera did not open")
    videoSource = "camera"
    camera?.setFrameInterval(1000L)
    return ok("the camera is on: you receive a picture about once per second")
  }

  private fun cameraOff(): JSONObject {
    videoSource = "none"
    camera?.setFrameInterval(0L)
    closeCameraIfUnused()
    return ok("the camera is off: you see nothing now")
  }

  private fun flashlight(app: Context, on: Boolean): JSONObject {
    val c = camera
    if (c != null && c.opened) {
      c.setTorch(on)
      return ok(if (on) "the flashlight is on" else "the flashlight is off")
    }
    return if (NikaAskTorch.set(app, on)) ok(if (on) "the flashlight is on" else "the flashlight is off") else err("this phone has no flashlight or it is busy")
  }

  /** Nika 846: in a conversation there is no question about the hidden screen: it is opened only when the person has chosen "always". */
  private fun shootScreen(asked: Boolean = false): Bitmap? {
    val service = TalkBackService.getInstance() ?: return null
    val latch = CountDownLatch(1)
    var bmp: Bitmap? = null
    NikaAskScreen.shoot(service, asked && com.google.android.accessibility.talkback.nikafocus.NikaCurtain.how(service) == com.google.android.accessibility.talkback.nikafocus.NikaCurtain.ALWAYS) {
      bmp = it
      latch.countDown()
    }
    latch.await(5, TimeUnit.SECONDS)
    val b = bmp
    if (b != null) {
      NikaAskUi.lastW = b.width
      NikaAskUi.lastH = b.height
    }
    return b
  }

  private fun lookAtScreen(): JSONObject {
    val service = TalkBackService.getInstance() ?: return err("the screen reader is not running")
    val bmp = shootScreen(true) ?: return err("the screenshot failed or the program forbids it")
    sendFrame(NikaAskScreen.jpeg(bmp, 1280, 70))
    val text = NikaAskScreen.screenText(service, 3500)
    return ok("the screenshot is sent to you as a picture").put("screen_text", text)
  }

  private fun screenOn(): JSONObject {
    if (TalkBackService.getInstance() == null) return err("the screen reader is not running")
    videoSource = "screen"
    camera?.setFrameInterval(0L)
    closeCameraIfUnused()
    stopScreenJob()
    screenJob =
      scheduler.scheduleWithFixedDelay(
        {
          try {
            if (active && videoSource == "screen") {
              val b = shootScreen()
              if (b != null) sendFrame(NikaAskScreen.jpeg(b, 1024, 60))
            }
          } catch (e: Exception) {
            log("the screen picture failed: " + e)
          }
        },
        0L,
        2000L,
        TimeUnit.MILLISECONDS,
      )
    return ok("you now watch the screen: you receive a picture about every two seconds")
  }

  private fun stopScreenJob() {
    screenJob?.cancel(false)
    screenJob = null
  }

  private fun screenOff(): JSONObject {
    stopScreenJob()
    if (videoSource == "screen") videoSource = "none"
    return ok("you no longer watch the screen")
  }

  private fun takePhoto(app: Context): JSONObject {
    if (!hasPermission(app, Manifest.permission.CAMERA)) return err("the person did not allow the camera")
    val had = camera?.opened == true
    if (!ensureCamera(app)) return err("the camera did not open")
    val cam = camera ?: return err("the camera did not open")
    if (!had) Thread.sleep(1700L)
    val bytes = cam.photo(5000L)
    if (!had) closeCameraIfUnused()
    if (bytes == null) return err("the photo was not made")
    val where = NikaAskStore.saveImage(app, bytes, "image/jpeg", "photo") ?: return err("the photo could not be saved")
    NikaAskBeep.play(3)
    return ok("the photo is saved in the gallery, folder Nika").put("file", where)
  }

  private fun saveScreenshot(app: Context): JSONObject {
    val bmp = shootScreen(true) ?: return err("the screenshot failed or the program forbids it")
    val where = NikaAskStore.saveImage(app, NikaAskScreen.png(bmp), "image/png", "screenshot") ?: return err("the screenshot could not be saved")
    NikaAskBeep.play(3)
    return ok("the screenshot is saved in the gallery, folder Nika").put("file", where)
  }

  private fun recordVideo(app: Context, action: String): JSONObject {
    when (action) {
      "start" -> {
        if (!hasPermission(app, Manifest.permission.CAMERA)) return err("the person did not allow the camera")
        if (camera?.recording == true) return ok("the recording is already going")
        if (!ensureCamera(app)) return err("the camera did not open")
        val cam = camera ?: return err("the camera did not open")
        val withAudio =
          when (NikaAskSettings.videoAudio(app)) {
            "never" -> false
            "always" -> true
            else -> !active
          } && hasPermission(app, Manifest.permission.RECORD_AUDIO)
        val where = cam.startRecording(withAudio)
        if (where == null) {
          closeCameraIfUnused()
          return err("the recording did not start")
        }
        NikaAskBeep.play(1)
        return ok("the video recording started" + (if (withAudio) " with sound" else " without sound"))
      }
      "pause" -> {
        val done = camera?.pauseRecording() == true
        if (done) NikaAskBeep.play(3)
        return if (done) ok("the recording is paused") else err("there is no recording to pause")
      }
      "resume" -> {
        val done = camera?.resumeRecording() == true
        if (done) NikaAskBeep.play(3)
        return if (done) ok("the recording goes on") else err("there is no paused recording")
      }
      "stop" -> {
        val cam = camera
        if (cam == null || !cam.recording) return err("no video is being recorded")
        val where = cam.stopRecording()
        closeCameraIfUnused()
        NikaAskBeep.play(2)
        return if (where != null) ok("the recording is stopped and saved in the gallery, folder Nika").put("file", where) else err("the video could not be saved")
      }
      else -> return err("the action must be start, pause, resume or stop")
    }
  }

  private fun location(app: Context): JSONObject {
    if (NikaAskSettings.location(app) == "never") return err("the person did not allow to find the place")
    if (!NikaAskLocation.allowed(app)) return err("the phone did not give the permission for the place")
    return NikaAskLocation.read(app)
  }

  // ------------------------------------------------------------------ the end

  @Volatile private var hushed = false

  /** A touch of the screen or a volume key: Nika stops speaking at once (the rest of her answer is dropped), the conversation goes on. */
  @JvmStatic
  fun hush() {
    val p = player ?: return
    if (!active || !p.playing()) return
    hushed = true
    p.flush()
    log("Nika is hushed by a touch or a volume key")
  }

  /** Ends the conversation; the camera stays only while a video is being recorded. */
  @Synchronized
  @JvmStatic
  fun endLive() {
    val app = appContext
    val wasActive = active
    active = false
    limitJob?.cancel(false)
    limitJob = null
    stopScreenJob()
    try {
      ws?.close()
    } catch (e: Exception) {
      // skip
    }
    ws = null
    setupDone = false
    try {
      audioRecord?.stop()
      audioRecord?.release()
    } catch (e: Exception) {
      // skip
    }
    audioRecord = null
    player?.release()
    player = null
    videoSource = "none"
    camera?.setFrameInterval(0L)
    closeCameraIfUnused()
    if (app != null) {
      restoreAudio(app)
      if (wasActive) {
        NikaAskBeep.play(4)
        log("the conversation ended")
      }
      NikaAskService.stopIfIdle(app)
    }
  }

  /** Stops everything: the conversation, the recording, the camera. */
  @Synchronized
  @JvmStatic
  fun stopAll() {
    val app = appContext
    try {
      if (camera?.recording == true) camera?.stopRecording()
    } catch (e: Exception) {
      // skip
    }
    endLive()
    camera?.close()
    camera = null
    if (app != null) NikaAskService.stopIfIdle(app)
  }

  // ------------------------------------------------------------------ for the gestures without a conversation

  /** Gives the helper a context for the actions that are used without a conversation. */
  @JvmStatic
  fun attach(context: Context) {
    appContext = context.applicationContext ?: context
  }

  /** A photo outside of a conversation. Returns the answer text for the person. */
  @JvmStatic
  fun photoNow(app: Context): JSONObject {
    appContext = app
    return takePhoto(app)
  }

  @JvmStatic
  fun videoNow(app: Context, action: String): JSONObject {
    appContext = app
    return recordVideo(app, action)
  }

  /** A picture of the camera for a short answer: waits for the exposure and uses the torch in the dark. */
  @JvmStatic
  fun pictureForAnswer(app: Context): ByteArray? {
    appContext = app
    if (!hasPermission(app, Manifest.permission.CAMERA)) return null
    val had = camera?.opened == true
    if (!ensureCamera(app)) return null
    val cam = camera ?: return null
    if (!had) Thread.sleep(2300L)
    val bytes = cam.photo(5000L)
    if (!had) closeCameraIfUnused()
    return bytes
  }
}
