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
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.utils.NikaDiag
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * Nika: the window of a GPT-Live conversation. A hidden WebView holds the WebRTC connection (microphone, camera, voice of
 * GPT); this window has the buttons and the text of the conversation. Only one conversation at a time.
 */
class NikaGptActivity : Activity() {
  private val main = Handler(Looper.getMainLooper())
  private var web: WebView? = null
  private lateinit var status: TextView
  private lateinit var log: TextView
  private lateinit var micButton: Button
  private lateinit var camButton: Button
  private lateinit var flipButton: Button
  private lateinit var audio: AudioManager

  private var attempt = 0
  private var phase = "page" // page, offer, request, connecting, live, retry, ending
  private var phaseAt = 0L
  private var everLive = false
  private var failures = 0
  private var keysTried = 0
  private var key = ""
  private var micOn = true
  private var camWanted = false
  private var camAllowed = false
  private var camOn = false
  private var front = false
  private var videoRejected = false
  private var speakerForced = false
  private var startedAt = 0L
  private var endReason: String? = null
  private var ending = false
  private var finished = false
  private var announceCamera = false
  private val lines = ArrayList<Pair<Boolean, StringBuilder>>() // (GPT?, text)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    current?.get()?.let { old -> if (old !== this && !old.isFinishing) old.end(null) }
    current = WeakReference(this)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val mode = intent?.getStringExtra(EXTRA_MODE) ?: "camera"
    camWanted = mode == "camera" && NikaGptSettings.camera(this) != "off"
    front = NikaGptSettings.camera(this) == "front"
    buildUi()
    if (!NikaGptSettings.hasKey(this)) {
      endReason = getString(R.string.nika_gpt_no_key)
      finishNow()
      return
    }
    val need = ArrayList<String>()
    if (!has(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO)
    if (camWanted && !has(Manifest.permission.CAMERA)) need.add(Manifest.permission.CAMERA)
    if (need.isEmpty()) begin() else requestPermissions(need.toTypedArray(), 81)
  }

  override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    if (!has(Manifest.permission.RECORD_AUDIO)) {
      endReason = getString(R.string.nika_gpt_no_mic)
      finishNow()
      return
    }
    begin()
  }

  private fun has(p: String): Boolean = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

  // ------------------------------------------------------------------ the window

  private fun button(root: LinearLayout, text: Int, onClick: () -> Unit): Button {
    val b = Button(this)
    b.setText(text)
    b.isAllCaps = false
    b.textSize = 22f
    b.setOnClickListener { onClick() }
    root.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    return b
  }

  private fun buildUi() {
    setTitle(R.string.nika_gpt_title)
    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    root.setPadding(24, 24, 24, 24)
    status = TextView(this)
    status.textSize = 18f
    status.setText(R.string.nika_gpt_connecting)
    root.addView(status)
    micButton = button(root, R.string.nika_gpt_mic_off) {
      micOn = !micOn
      js("gpt.mic(" + micOn + ")")
      NikaAskSpeak.say(this, if (micOn) R.string.nika_gpt_mic_is_on else R.string.nika_gpt_mic_is_off)
      showState()
    }
    camButton = button(root, R.string.nika_gpt_cam_off) {
      camWanted = !camWanted
      announceCamera = true
      js("gpt.camera(" + camWanted + ")")
      showState()
    }
    flipButton = button(root, R.string.nika_gpt_flip) {
      announceCamera = true
      js("gpt.flip()")
    }
    button(root, R.string.nika_gpt_hush) {
      js("gpt.hush()")
      NikaAskSpeak.say(this, R.string.nika_gpt_hushed)
    }
    button(root, R.string.nika_gpt_end) { end(null) }
    val head = TextView(this)
    head.textSize = 18f
    head.setText(R.string.nika_gpt_log_title)
    head.setPadding(0, 24, 0, 8)
    root.addView(head)
    log = TextView(this)
    log.textSize = 17f
    log.setTextIsSelectable(true)
    log.setText(R.string.nika_gpt_log_empty)
    val scroll = ScrollView(this)
    scroll.addView(log)
    root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    setContentView(root)
    showState()
  }

  private fun showState() {
    micButton.setText(if (micOn) R.string.nika_gpt_mic_off else R.string.nika_gpt_mic_on)
    camButton.setText(if (camWanted) R.string.nika_gpt_cam_off else R.string.nika_gpt_cam_on)
    camButton.visibility = if (camAllowed && !videoRejected) View.VISIBLE else View.GONE
    flipButton.setText(if (front) R.string.nika_gpt_flip_back else R.string.nika_gpt_flip_front)
    flipButton.visibility = if (camAllowed && camWanted && !videoRejected) View.VISIBLE else View.GONE
    if (phase != "live") return
    val sb = StringBuilder(getString(R.string.nika_gpt_live))
    sb.append(' ').append(getString(if (micOn) R.string.nika_gpt_mic_is_on else R.string.nika_gpt_mic_is_off)).append('.')
    when {
      videoRejected -> sb.append(' ').append(getString(R.string.nika_gpt_video_rejected_short))
      camOn -> sb.append(' ').append(getString(if (front) R.string.nika_gpt_cam_front else R.string.nika_gpt_cam_back))
      else -> sb.append(' ').append(getString(R.string.nika_gpt_cam_is_off))
    }
    status.text = sb.toString()
  }

  private fun addLine(gpt: Boolean, text: String, newTurn: Boolean) {
    if (text.isEmpty()) return
    val last = lines.lastOrNull()
    if (last != null && last.first == gpt && !newTurn) last.second.append(text) else lines.add(Pair(gpt, StringBuilder(text)))
    while (lines.size > 30) lines.removeAt(0)
    val sb = StringBuilder()
    for ((who, t) in lines) {
      if (sb.isNotEmpty()) sb.append('\n')
      sb.append(getString(if (who) R.string.nika_gpt_who_gpt else R.string.nika_gpt_who_me)).append(": ").append(t)
    }
    log.text = sb.toString()
  }

  // ------------------------------------------------------------------ the page

  @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
  private fun begin() {
    camAllowed = has(Manifest.permission.CAMERA)
    if (!camAllowed) camWanted = false
    showState()
    key = NikaKeys.pick(NikaGptSettings.keysRaw(this))
    NikaAskSpeak.say(this, R.string.nika_gpt_connecting)
    val w = WebView(this)
    web = w
    w.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    w.settings.javaScriptEnabled = true
    w.settings.mediaPlaybackRequiresUserGesture = false
    w.settings.allowFileAccess = false
    w.settings.allowContentAccess = false
    w.webViewClient =
      object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true
      }
    w.webChromeClient =
      object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
          val ok = ArrayList<String>()
          for (r in request.resources) {
            if (r == PermissionRequest.RESOURCE_AUDIO_CAPTURE && has(Manifest.permission.RECORD_AUDIO)) ok.add(r)
            if (r == PermissionRequest.RESOURCE_VIDEO_CAPTURE && has(Manifest.permission.CAMERA)) ok.add(r)
          }
          main.post { if (ok.isEmpty()) request.deny() else request.grant(ok.toTypedArray()) }
        }
      }
    w.addJavascriptInterface(Bridge(this), "nika")
    // The page is tiny and hidden: it only holds the connection.
    (window.decorView as? android.view.ViewGroup)?.addView(w, android.view.ViewGroup.LayoutParams(1, 1))
    phase = "page"
    phaseAt = now()
    w.loadDataWithBaseURL(NikaGptPage.BASE_URL, NikaGptPage.HTML, "text/html", "utf-8", null)
    main.postDelayed(tick, 500)
  }

  private class Bridge(owner: NikaGptActivity) {
    private val ref = WeakReference(owner)

    @JavascriptInterface
    fun post(text: String) {
      val a = ref.get() ?: return
      a.main.post { a.onPage(text) }
    }
  }

  private fun js(code: String) {
    try {
      web?.evaluateJavascript("window.gpt && " + code, null)
    } catch (e: RuntimeException) {
      NikaDiag.log("gpt", "js: " + e)
    }
  }

  private fun now(): Long = android.os.SystemClock.elapsedRealtime()

  private fun startAttempt() {
    attempt++
    phase = "offer"
    phaseAt = now()
    val size = NikaGptSettings.video(this).split('x')
    val o =
      JSONObject()
        .put("attempt", attempt)
        .put("camera", camWanted)
        .put("front", front)
        .put("width", size.getOrNull(0)?.toIntOrNull() ?: 1280)
        .put("height", size.getOrNull(1)?.toIntOrNull() ?: 720)
        .put("fps", NikaGptSettings.fps(this))
        .put("micOn", micOn)
    js("gpt.start(" + o + ")")
  }

  private fun onPage(text: String) {
    if (finished) return
    val m =
      try {
        JSONObject(text)
      } catch (e: Exception) {
        return
      }
    val type = m.optString("type")
    val perAttempt = type in setOf("offer", "started", "connection", "channel", "closed", "start.error", "answer.error", "video.rejected")
    if (perAttempt && m.optInt("attempt") != attempt) return
    when (type) {
      "ready" ->
        if (!m.optBoolean("webrtc") || !m.optBoolean("media")) end(getString(R.string.nika_gpt_no_webrtc)) else startAttempt()
      "mic.error" -> end(getString(R.string.nika_gpt_no_mic))
      "start.error", "answer.error" -> failed(getString(R.string.nika_gpt_net), false)
      "offer" ->
        if (phase == "offer") {
          phase = "request"
          phaseAt = now()
          val sdp = m.optString("sdp")
          val my = attempt
          Thread { request(my, sdp) }.start()
        }
      "started" -> if (phase == "connecting") live()
      "connection" ->
        when (m.optString("state")) {
          "connected" -> if (phase == "connecting") main.postDelayed({ if (phase == "connecting" && m.optInt("attempt") == attempt) live() }, 4000)
          "failed" -> failed(getString(R.string.nika_gpt_lost), false)
        }
      "channel" -> if (!m.optBoolean("open") && phase == "live") failed(getString(R.string.nika_gpt_lost), false)
      "closed" -> {
        val reason = m.optString("reason")
        NikaDiag.log("gpt", "closed: " + reason)
        if (ending) return
        when (reason) {
          "expired" -> {
            NikaAskSpeak.say(this, R.string.nika_gpt_new_session)
            js("gpt.halt()")
            startAttempt()
          }
          "close_requested", "remote_hangup" -> end(getString(R.string.nika_gpt_closed))
          "content" -> end(getString(R.string.nika_gpt_closed_content))
          else -> failed(getString(R.string.nika_gpt_lost), false)
        }
      }
      "heard" -> addLine(false, m.optString("text"), false)
      "said" -> {
        val newTurn = lines.lastOrNull()?.first == false
        addLine(true, m.optString("text"), newTurn)
      }
      "camera" -> {
        camOn = m.optBoolean("on")
        front = m.optString("facing") == "user"
        val err = m.optString("error")
        if (err.isNotEmpty()) {
          NikaAskSpeak.say(getString(R.string.nika_gpt_cam_problem, cameraProblem(err)))
        } else if (announceCamera) {
          NikaAskSpeak.say(this, if (!camOn) R.string.nika_gpt_cam_is_off else if (front) R.string.nika_gpt_cam_front else R.string.nika_gpt_cam_back)
        }
        announceCamera = false
        showState()
      }
      "video.rejected" -> {
        videoRejected = true
        NikaAskSpeak.say(this, R.string.nika_gpt_video_rejected)
        showState()
      }
      "error" -> NikaDiag.log("gpt", "error: " + m.optString("code") + " " + m.optString("message"))
      "stopped" -> finishNow()
    }
  }

  private fun cameraProblem(text: String): String =
    when {
      text == "ended" -> getString(R.string.nika_gpt_cam_ended)
      text.contains("NotAllowedError") -> getString(R.string.nika_gpt_cam_denied)
      text.contains("NotReadableError") -> getString(R.string.nika_gpt_cam_busy)
      else -> text
    }

  /** Sends the offer of the page to OpenAI and gives the page the answer. On a key problem, the next key is tried. */
  private fun request(my: Int, sdp: String) {
    while (true) {
      var code = 0
      var body = ""
      try {
        val session = JSONObject().put("model", NikaGptSettings.model(this)).put("instructions", NikaAskPrompts.gptSystem(this))
        val eager = NikaGptSettings.eagerness(this)
        if (eager != "medium") session.put("speech_eagerness", eager)
        val voice = NikaGptSettings.voice(this)
        if (voice.isNotEmpty()) session.put("audio", JSONObject().put("output", JSONObject().put("voice", voice)))
        val payload = JSONObject().put("session", session).put("transport", JSONObject().put("type", "webrtc").put("sdp", sdp))
        val c = URL(NikaGptSettings.API_URL).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.doOutput = true
        c.setRequestProperty("Authorization", "Bearer " + key)
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        body = stream?.use { s -> ByteArrayOutputStream().also { s.copyTo(it) }.toString("UTF-8") }.orEmpty()
        c.disconnect()
      } catch (e: Exception) {
        NikaDiag.log("gpt", "request: " + e)
        main.post { if (my == attempt) failed(getString(R.string.nika_gpt_net), false) }
        return
      }
      if (my != attempt || finished) return
      if (code in 200..299) {
        val answer =
          try {
            JSONObject(body).getJSONObject("transport").getString("sdp")
          } catch (e: Exception) {
            ""
          }
        main.post {
          if (my != attempt) return@post
          if (answer.isEmpty()) {
            failed(getString(R.string.nika_gpt_strange), false)
          } else {
            NikaKeys.clearAside(key)
            phase = "connecting"
            phaseAt = now()
            js("gpt.answer(" + JSONObject.quote(answer) + ")")
          }
        }
        return
      }
      NikaDiag.log("gpt", "OpenAI " + code + ": " + body.take(300))
      val keyFault = code == 401 || code == 403 || code == 429
      if (keyFault) {
        NikaKeys.putAside(key, code == 429)
        keysTried++
        val next = NikaKeys.other(NikaGptSettings.keysRaw(this), key)
        if (next != null && keysTried < NikaKeys.count(NikaGptSettings.keysRaw(this))) {
          key = next
          main.post { NikaAskSpeak.say(this, R.string.nika_gpt_next_key) }
          continue
        }
      }
      val say =
        when (code) {
          401 -> getString(R.string.nika_gpt_err_401)
          403 -> getString(R.string.nika_gpt_err_403)
          404 -> getString(R.string.nika_gpt_err_404)
          429 -> getString(R.string.nika_gpt_err_429)
          else -> getString(R.string.nika_gpt_err_other, code)
        }
      main.post { if (my == attempt) failed(say, code in 400..499) }
      return
    }
  }

  private fun live() {
    phase = "live"
    failures = 0
    if (!everLive) {
      everLive = true
      startedAt = now()
      NikaAskBeep.play(1)
      NikaAskSpeak.say(this, R.string.nika_gpt_listening)
    } else {
      NikaAskSpeak.say(this, R.string.nika_gpt_back)
    }
    showState()
  }

  private fun failed(say: String, fatal: Boolean) {
    if (ending) return
    attempt++ // what the old attempt still sends is not counted
    NikaDiag.log("gpt", "attempt failed: " + say)
    if (fatal || !everLive) {
      end(say)
      return
    }
    failures++
    if (failures > 3) {
      end(say)
      return
    }
    js("gpt.halt()")
    phase = "retry"
    phaseAt = now() + 1000L * (1 shl (failures - 1))
    status.setText(R.string.nika_gpt_reconnect)
    if (failures == 1) NikaAskSpeak.say(this, R.string.nika_gpt_reconnect)
  }

  /** Every half second: time limits of each step, the limit of the conversation, the speaker. */
  private val tick: Runnable =
    object : Runnable {
      override fun run() {
        if (finished) return
        val t = now()
        when (phase) {
          "page" -> if (t - phaseAt > 15000) end(getString(R.string.nika_gpt_no_webrtc))
          "offer", "connecting" -> if (t - phaseAt > 20000) failed(getString(R.string.nika_gpt_net), false)
          "retry" -> if (t >= phaseAt) startAttempt()
          "live" -> {
            guardSpeaker()
            val limit = NikaAskSettings.limitMinutes(this@NikaGptActivity)
            if (limit > 0 && t - startedAt > limit * 60_000L) end(getString(R.string.nika_gpt_limit, limit))
          }
        }
        main.postDelayed(this, 500)
      }
    }

  // ------------------------------------------------------------------ the speaker

  private fun headphones(): Boolean {
    for (d in audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
      when (d.type) {
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET -> return true
      }
      if (Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) return true
    }
    return false
  }

  /** WebView puts the phone into the call mode: without headphones the voice must go to the loudspeaker, not the earpiece. */
  @Suppress("DEPRECATION")
  private fun guardSpeaker() {
    try {
      if (headphones() || audio.mode != AudioManager.MODE_IN_COMMUNICATION) return
      if (Build.VERSION.SDK_INT >= 31) {
        val cur = audio.communicationDevice
        if (cur == null || cur.type != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) return
        for (d in audio.availableCommunicationDevices) {
          if (d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
            if (audio.setCommunicationDevice(d)) speakerForced = true
            return
          }
        }
      } else if (!audio.isSpeakerphoneOn) {
        audio.isSpeakerphoneOn = true
        speakerForced = true
      }
    } catch (e: RuntimeException) {
      // not important
    }
  }

  @Suppress("DEPRECATION")
  private fun releaseSpeaker() {
    if (!speakerForced) return
    speakerForced = false
    try {
      if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice() else audio.isSpeakerphoneOn = false
    } catch (e: RuntimeException) {
      // not important
    }
  }

  // ------------------------------------------------------------------ the end

  /** Ends the conversation: the page says goodbye to OpenAI, then the window closes. */
  fun end(reason: String?) {
    if (ending || finished) return
    ending = true
    endReason = reason
    phase = "ending"
    if (web != null) {
      js("gpt.stop()")
      main.postDelayed({ finishNow() }, 1500)
    } else {
      finishNow()
    }
  }

  private fun finishNow() {
    if (finished) return
    finished = true
    main.removeCallbacksAndMessages(null)
    try {
      web?.let {
        it.removeJavascriptInterface("nika")
        (it.parent as? android.view.ViewGroup)?.removeView(it)
        it.destroy()
      }
    } catch (e: RuntimeException) {
      // closing anyway
    }
    web = null
    releaseSpeaker()
    if (everLive) NikaAskBeep.play(4)
    val r = endReason
    NikaAskSpeak.say(if (r.isNullOrEmpty()) getString(R.string.nika_gpt_ended) else getString(R.string.nika_gpt_ended) + ". " + r)
    if (current?.get() === this) current = null
    if (!isFinishing) finish()
  }

  override fun onBackPressed() {
    end(null)
  }

  override fun onDestroy() {
    if (!finished) {
      ending = true
      finishNow()
    }
    super.onDestroy()
  }

  companion object {
    const val EXTRA_MODE = "nika_gpt_mode" // camera or voice

    private var current: WeakReference<NikaGptActivity>? = null

    @JvmStatic val active: Boolean get() = current?.get()?.let { !it.finished } ?: false

    /** Ends a running conversation. Returns false when there is none. */
    @JvmStatic
    fun endIfActive(): Boolean {
      val a = current?.get() ?: return false
      if (a.finished) return false
      a.end(null)
      return true
    }

    @JvmStatic
    fun launch(context: Context, mode: String) {
      val i =
        Intent(context, NikaGptActivity::class.java)
          .putExtra(EXTRA_MODE, mode)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
      try {
        context.startActivity(i)
      } catch (e: Exception) {
        NikaDiag.log("gpt", "the window did not open: " + e)
      }
    }
  }
}
