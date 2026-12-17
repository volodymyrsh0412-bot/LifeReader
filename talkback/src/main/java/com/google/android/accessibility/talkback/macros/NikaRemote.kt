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
package com.google.android.accessibility.talkback.macros

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nika version 190: remote access in the way of NVDA Remote. The phone connects to an NVDA Remote server
 * as the controlled computer (a "slave"): everything that Nika says goes to the NVDA of the other
 * person, and the keys that NVDA sends move Nika (arrows, Enter, Escape and others).
 */
object NikaRemote {
  const val PREF_ON = "nika_nvr_on"
  const val PREF_HOST = "nika_nvr_host"
  const val PREF_PORT = "nika_nvr_port"
  const val PREF_KEY = "nika_nvr_key"
  private const val TAG = "remote"

  private val main = Handler(Looper.getMainLooper())
  private var service: TalkBackService? = null
  private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
  @Volatile private var want = false
  @Volatile private var thread: Thread? = null
  @Volatile private var socket: Socket? = null
  @Volatile private var out: OutputStream? = null
  @Volatile private var joined = false
  private var shift = false
  private var ctrl = false
  private var caps = false
  private var clip = ""
  private var lastKeyAt = 0L

  /** Called for every accessibility event: starts or stops the connection when the switch changes. */
  @JvmStatic
  fun onEvent(svc: TalkBackService) {
    if (service == null) {
      service = svc
      val prefs = SharedPreferencesUtils.getSharedPreferences(svc)
      val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && key.startsWith("nika_nvr_")) main.post { refresh() }
      }
      prefsListener = l
      prefs.registerOnSharedPreferenceChangeListener(l)
      refresh()
    }
  }

  private fun refresh() {
    val svc = service ?: return
    val prefs = SharedPreferencesUtils.getSharedPreferences(svc)
    val on = prefs.getBoolean(PREF_ON, false) && !prefs.getString(PREF_HOST, "").isNullOrBlank() && !prefs.getString(PREF_KEY, "").isNullOrBlank()
    if (on) {
      if (thread == null) start(svc)
    } else {
      stop(svc)
    }
  }

  private fun say(svc: TalkBackService, text: String) {
    try {
      svc.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_QUEUE,
        FeedbackItem.FLAG_NO_HISTORY,
        null,
        Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun start(svc: TalkBackService) {
    want = true
    val t = Thread({ loop(svc) }, "nika-remote")
    t.isDaemon = true
    thread = t
    t.start()
  }

  private fun stop(svc: TalkBackService) {
    if (thread == null && !want) return
    want = false
    joined = false
    try { socket?.close() } catch (e: Exception) { /* skip */ }
    thread = null
    try { svc.speechController.setSpeechListener(null) } catch (e: RuntimeException) { /* skip */ }
  }

  private fun loop(svc: TalkBackService) {
    var first = true
    while (want) {
      try {
        val prefs = SharedPreferencesUtils.getSharedPreferences(svc)
        val host = prefs.getString(PREF_HOST, "")!!.trim()
        val port = (prefs.getString(PREF_PORT, "6837") ?: "6837").trim().toIntOrNull() ?: 6837
        val key = prefs.getString(PREF_KEY, "")!!.trim()
        connect(svc, host, port, key, first)
      } catch (e: Exception) {
        NikaDiag.log(TAG, "connection: " + e)
      }
      first = false
      joined = false
      try { socket?.close() } catch (e: Exception) { /* skip */ }
      try { svc.speechController.setSpeechListener(null) } catch (e: RuntimeException) { /* skip */ }
      if (!want) break
      try { Thread.sleep(6000) } catch (e: InterruptedException) { break }
    }
  }

  private fun sendJson(o: JSONObject) {
    val s = out ?: return
    try {
      synchronized(this) {
        s.write((o.toString() + "\n").toByteArray(Charsets.UTF_8))
        s.flush()
      }
    } catch (e: Exception) {
      try { socket?.close() } catch (x: Exception) { /* skip */ }
    }
  }

  private fun connect(svc: TalkBackService, host: String, port: Int, key: String, first: Boolean) {
    // NVDA Remote servers use their own certificates, so the certificate is not checked, as in NVDA Remote itself.
    val tm = arrayOf<TrustManager>(object : X509TrustManager {
      override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
      override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
      override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    })
    val ctx = SSLContext.getInstance("TLS")
    ctx.init(null, tm, SecureRandom())
    val plain = Socket()
    plain.connect(InetSocketAddress(host, port), 15000)
    val ssl = ctx.socketFactory.createSocket(plain, host, port, true) as SSLSocket
    ssl.keepAlive = true
    ssl.startHandshake()
    socket = ssl
    out = ssl.outputStream
    sendJson(JSONObject().put("type", "protocol_version").put("version", 2))
    sendJson(JSONObject().put("type", "join").put("channel", key).put("connection_type", "slave"))
    val reader = BufferedReader(InputStreamReader(ssl.inputStream, Charsets.UTF_8))
    while (want) {
      val line = reader.readLine() ?: break
      if (line.isBlank()) continue
      val msg = try { JSONObject(line) } catch (e: Exception) { continue }
      when (msg.optString("type")) {
        "channel_joined" -> {
          if (!joined) {
            joined = true
            main.post {
              say(svc, svc.getString(R.string.nika_nvr_connected))
              try {
                svc.speechController.setSpeechListener(
                  object : SpeechController.SpeechControllerListener {
                    override fun onUtteranceQueued(utterance: FeedbackItem) {}
                    override fun onUtteranceStarted(utterance: FeedbackItem) {
                      val text = utterance.aggregateText?.toString() ?: return
                      if (text.isBlank() || !joined) return
                      Thread { sendJson(JSONObject().put("type", "speak").put("sequence", JSONArray().put(text))) }.start()
                    }
                    override fun onUtteranceCompleted(utteranceIndex: Int, status: Int) {}
                  }
                )
              } catch (e: RuntimeException) {
                // skip
              }
            }
          }
        }
        "key" -> onKey(svc, msg.optInt("vk_code", 0), msg.optBoolean("pressed", false))
        "set_clipboard_text" -> clip = msg.optString("text", "")
        "error" -> NikaDiag.log(TAG, "server: " + msg)
      }
    }
    if (first && !joined) {
      main.post { say(svc, svc.getString(R.string.nika_nvr_failed)) }
    }
  }

  // Keys of the physical US layout, in the order of the layout strings below.
  private const val KEYS = "qwertyuiop[]asdfghjkl;'zxcvbnm,./`\\"
  private const val UK = "йцукенгшщзхїфівапролджєячсмитьбю.ʼґ"
  private const val RU = "йцукенгшщзхъфывапролджэячсмитьбю.ё\\"
  private const val DIGITS_SHIFT_EN = ")!@#\$%^&*("
  private const val DIGITS_SHIFT_CYR = ")!\"№;%:?*("

  private fun layout(svc: TalkBackService): String =
    SharedPreferencesUtils.getSharedPreferences(svc).getString("nika_nvr_layout", "uk") ?: "uk"

  /** The text that a key types in the layout, or null when the key types nothing. */
  private fun charFor(svc: TalkBackService, vk: Int): String? {
    val lay = layout(svc)
    val cyr = lay != "en"
    val sh = shift
    if (vk in 0x30..0x39 || vk in 0x60..0x69) {
      val d = if (vk >= 0x60) vk - 0x60 else vk - 0x30
      if (vk >= 0x60 || !sh) return d.toString()
      return (if (cyr) DIGITS_SHIFT_CYR else DIGITS_SHIFT_EN)[d].toString()
    }
    if (vk == 0x20) return " "
    val us =
      when (vk) {
        in 0x41..0x5A -> ('a' + (vk - 0x41))
        0xBA -> ';'
        0xBB -> '='
        0xBC -> ','
        0xBD -> '-'
        0xBE -> '.'
        0xBF -> '/'
        0xC0 -> '`'
        0xDB -> '['
        0xDC -> '\\'
        0xDD -> ']'
        0xDE -> '\''
        else -> return null
      }
    if (!cyr) {
      if (us in 'a'..'z') return (if (sh != caps) us.uppercaseChar() else us).toString()
      if (!sh) return us.toString()
      return when (us) {
        ';' -> ":"; '=' -> "+"; ',' -> "<"; '-' -> "_"; '.' -> ">"; '/' -> "?"; '`' -> "~"
        '[' -> "{"; '\\' -> "|"; ']' -> "}"; '\'' -> "\""
        else -> us.toString()
      }
    }
    val idx = KEYS.indexOf(us)
    if (idx < 0) return us.toString()
    val c = (if (lay == "ru") RU else UK)[idx]
    if (us == '/' && sh) return ","
    val isLetter = c.isLetter()
    return (if (isLetter && (sh != caps)) c.uppercaseChar() else c).toString()
  }

  private fun focusedEditable(svc: TalkBackService): AccessibilityNodeInfo? {
    val n = svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
    return if (n.isEditable) n else null
  }

  private fun curText(n: AccessibilityNodeInfo): String {
    if (Build.VERSION.SDK_INT >= 26 && n.isShowingHintText) return ""
    return n.text?.toString() ?: ""
  }

  private fun setTextAndCursor(n: AccessibilityNodeInfo, text: String, cursor: Int) {
    val b = Bundle()
    b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
    n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    val s = Bundle()
    s.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
    s.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
    n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, s)
  }

  private fun moveCursor(n: AccessibilityNodeInfo, pos: Int) {
    val s = Bundle()
    s.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, pos)
    s.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, pos)
    n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, s)
  }

  /** Typing and editing keys while a text field has the input focus. Returns true if the key was used. */
  private fun editKey(svc: TalkBackService, vk: Int): Boolean {
    val n = focusedEditable(svc) ?: return false
    val cur = curText(n)
    var a = n.textSelectionStart
    var b = n.textSelectionEnd
    if (a < 0 || b < 0) { a = cur.length; b = cur.length }
    if (a > b) { val x = a; a = b; b = x }
    a = a.coerceIn(0, cur.length)
    b = b.coerceIn(0, cur.length)
    if (ctrl) {
      when (vk) {
        0x56 -> { // Ctrl+V
          if (clip.isNotEmpty()) {
            val ins = clip
            setTextAndCursor(n, cur.substring(0, a) + ins + cur.substring(b), a + ins.length)
          }
          return true
        }
        0x41 -> { // Ctrl+A
          val s = Bundle()
          s.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
          s.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cur.length)
          n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, s)
          return true
        }
        0x43 -> { n.performAction(AccessibilityNodeInfo.ACTION_COPY); return true }
        0x58 -> { n.performAction(AccessibilityNodeInfo.ACTION_CUT); return true }
      }
      return false
    }
    when (vk) {
      0x08 -> { // Backspace
        if (a != b) setTextAndCursor(n, cur.substring(0, a) + cur.substring(b), a)
        else if (a > 0) setTextAndCursor(n, cur.substring(0, a - 1) + cur.substring(a), a - 1)
        return true
      }
      0x2E -> { // Delete
        if (a != b) setTextAndCursor(n, cur.substring(0, a) + cur.substring(b), a)
        else if (a < cur.length) setTextAndCursor(n, cur.substring(0, a) + cur.substring(a + 1), a)
        return true
      }
      0x25 -> { moveCursor(n, if (a != b) a else maxOf(0, a - 1)); return true }
      0x27 -> { moveCursor(n, if (a != b) b else minOf(cur.length, b + 1)); return true }
      0x24 -> { moveCursor(n, cur.lastIndexOf('\n', maxOf(0, a - 1)) + 1); return true }
      0x23 -> {
        val e = cur.indexOf('\n', b)
        moveCursor(n, if (e < 0) cur.length else e)
        return true
      }
      0x0D -> {
        if (Build.VERSION.SDK_INT >= 30 && !n.isMultiLine) {
          n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        } else {
          setTextAndCursor(n, cur.substring(0, a) + "\n" + cur.substring(b), a + 1)
        }
        return true
      }
    }
    val ch = charFor(svc, vk) ?: return false
    setTextAndCursor(n, cur.substring(0, a) + ch + cur.substring(b), a + ch.length)
    return true
  }

  private fun layoutName(svc: TalkBackService, lay: String): String =
    svc.getString(
      when (lay) {
        "en" -> R.string.nika_nvr_lay_en
        "ru" -> R.string.nika_nvr_lay_ru
        else -> R.string.nika_nvr_lay_uk
      }
    )

  private fun onKey(svc: TalkBackService, vk: Int, pressed: Boolean) {
    if (vk == 0x10 || vk == 0xA0 || vk == 0xA1) {
      shift = pressed
      return
    }
    if (vk == 0x11 || vk == 0xA2 || vk == 0xA3) {
      ctrl = pressed
      return
    }
    if (!pressed) return
    if (vk == 0x14) {
      caps = !caps
      return
    }
    if (vk == 0x79) { // F10: the next layout for typing
      main.post {
        val next = when (layout(svc)) { "uk" -> "ru"; "ru" -> "en"; else -> "uk" }
        SharedPreferencesUtils.getSharedPreferences(svc).edit().putString("nika_nvr_layout", next).apply()
        say(svc, layoutName(svc, next))
      }
      return
    }
    val sh = shift
    main.post {
      try {
        if (editKey(svc, vk)) return@post
        val action =
          when (vk) {
            0x28, 0x27 -> "NEXT"
            0x26, 0x25 -> "PREVIOUS"
            0x0D, 0x20 -> "PERFORM_CLICK_ACTION"
            0x5D -> "PERFORM_LONG_CLICK_ACTION"
            0x1B -> "BACK"
            0x24 -> "FIRST_IN_SCREEN"
            0x23 -> "LAST_IN_SCREEN"
            0x22 -> "SCROLL_FORWARD"
            0x21 -> "SCROLL_BACK"
            0x09 -> if (sh) "PREVIOUS" else "NEXT"
            0x70 -> "HOME"
            0x71 -> "NOTIFICATIONS"
            0x72 -> "OVERVIEW"
            0x73 -> "QUICK_SETTINGS"
            0x74 -> "READ_FROM_TOP"
            0x75 -> "READ_FROM_CURRENT"
            0x76 -> "SHOW_CUSTOM_ACTIONS"
            0x77 -> "NEXT_GRANULARITY"
            0x78 -> "PREVIOUS_GRANULARITY"
            else -> return@post
          }
        svc.performNikaKeyAction(action)
      } catch (e: RuntimeException) {
        NikaDiag.log(TAG, "key " + vk + ": " + e)
      }
    }
  }
}
