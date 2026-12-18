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

import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Nika: a small WebSocket client (RFC 6455) over TLS, written without libraries so that the build
 * needs nothing new. It is used only for the live conversation with the AI helper. [run] blocks
 * until the connection ends, so it must be called from its own thread.
 */
class NikaAskWs(
  private val host: String,
  private val path: String,
  private val listener: Listener,
  private val extraHeaders: Map<String, String> = emptyMap(),
) {
  interface Listener {
    fun onOpen()

    fun onMessage(text: String)

    fun onClosed(code: Int, reason: String)
  }

  @Volatile private var socket: SSLSocket? = null
  @Volatile private var out: OutputStream? = null
  @Volatile private var notified = false

  @Volatile
  var isOpen: Boolean = false
    private set

  private val writeLock = Any()
  private val random = SecureRandom()

  fun run() {
    var code = 1006
    var reason = ""
    try {
      val raw = Socket()
      raw.connect(InetSocketAddress(host, 443), 15000)
      val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
      val ssl = factory.createSocket(raw, host, 443, true) as SSLSocket
      socket = ssl
      ssl.soTimeout = 20000
      ssl.startHandshake()
      if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
        throw IOException("the certificate is for another host")
      }
      val input = BufferedInputStream(ssl.inputStream, 16384)
      out = ssl.outputStream
      val keyBytes = ByteArray(16)
      random.nextBytes(keyBytes)
      val key = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
      val request =
        "GET " + path + " HTTP/1.1\r\n" +
          "Host: " + host + "\r\n" +
          "Upgrade: websocket\r\n" +
          "Connection: Upgrade\r\n" +
          "Sec-WebSocket-Key: " + key + "\r\n" +
          "Sec-WebSocket-Version: 13\r\n" +
          extraHeaders.entries.joinToString("") { it.key + ": " + it.value + "\r\n" } +
          "\r\n"
      synchronized(writeLock) {
        out?.write(request.toByteArray(Charsets.US_ASCII))
        out?.flush()
      }
      val head = readHeaders(input)
      val status = head.lineSequence().firstOrNull().orEmpty()
      if (!status.contains(" 101")) {
        throw IOException(status + " " + readSnippet(input))
      }
      ssl.soTimeout = 0
      isOpen = true
      listener.onOpen()
      val end = readLoop(input)
      code = end.first
      reason = end.second
    } catch (e: Throwable) {
      reason = e.javaClass.simpleName + ": " + (e.message ?: "")
    } finally {
      isOpen = false
      closeQuietly()
      if (!notified) {
        notified = true
        listener.onClosed(code, reason)
      }
    }
  }

  fun send(text: String) {
    if (isOpen) sendFrame(1, text.toByteArray(Charsets.UTF_8))
  }

  fun close() {
    if (isOpen) {
      try {
        sendFrame(8, byteArrayOf(0x03, 0xE8.toByte()))
      } catch (e: Exception) {
        // closing anyway
      }
    }
    isOpen = false
    closeQuietly()
  }

  private fun closeQuietly() {
    try {
      socket?.close()
    } catch (e: Exception) {
      // skip
    }
  }

  private fun readHeaders(input: InputStream): String {
    val sb = StringBuilder()
    while (sb.length < 16384) {
      val b = input.read()
      if (b < 0) throw IOException("the server closed the connection")
      sb.append(b.toChar())
      if (sb.length >= 4 && sb.endsWith("\r\n\r\n")) break
    }
    return sb.toString()
  }

  /** The beginning of the body of an error answer, to show why the connection was refused. */
  private fun readSnippet(input: InputStream): String {
    val bytes = ByteArrayOutputStream()
    try {
      socket?.soTimeout = 2500
      val buf = ByteArray(512)
      val n = input.read(buf)
      if (n > 0) bytes.write(buf, 0, n)
    } catch (e: Exception) {
      // the beginning is enough
    }
    return String(bytes.toByteArray(), Charsets.UTF_8).replace('\n', ' ').take(400)
  }

  private fun readByte(input: InputStream): Int {
    val b = input.read()
    if (b < 0) throw IOException("end of the stream")
    return b
  }

  private fun readFully(input: InputStream, target: ByteArray, count: Int) {
    var done = 0
    while (done < count) {
      val n = input.read(target, done, count - done)
      if (n < 0) throw IOException("end of the stream")
      done += n
    }
  }

  private fun readLoop(input: InputStream): Pair<Int, String> {
    val message = ByteArrayOutputStream()
    while (true) {
      val b0 = input.read()
      if (b0 < 0) return Pair(1006, "the server closed the connection")
      val b1 = readByte(input)
      val fin = (b0 and 0x80) != 0
      val op = b0 and 0x0F
      var len = (b1 and 0x7F).toLong()
      if (len == 126L) {
        len = ((readByte(input) shl 8) or readByte(input)).toLong()
      } else if (len == 127L) {
        len = 0L
        for (i in 0 until 8) len = (len shl 8) or readByte(input).toLong()
      }
      val masked = (b1 and 0x80) != 0
      val mask = ByteArray(4)
      if (masked) readFully(input, mask, 4)
      if (len > 32L * 1024L * 1024L) return Pair(1009, "the message is too big")
      val payload = ByteArray(len.toInt())
      readFully(input, payload, len.toInt())
      if (masked) {
        for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
      }
      when (op) {
        0,
        1,
        2 -> {
          message.write(payload)
          if (fin) {
            val text = String(message.toByteArray(), Charsets.UTF_8)
            message.reset()
            listener.onMessage(text)
          }
        }
        8 -> {
          var code = 1005
          var reason = ""
          if (payload.size >= 2) {
            code = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
            reason = String(payload, 2, payload.size - 2, Charsets.UTF_8)
          }
          try {
            sendFrame(8, byteArrayOf(0x03, 0xE8.toByte()))
          } catch (e: Exception) {
            // the server is closing anyway
          }
          return Pair(code, reason)
        }
        9 -> sendFrame(10, payload)
        else -> {}
      }
    }
  }

  private fun sendFrame(op: Int, payload: ByteArray) {
    val o = out ?: return
    val len = payload.size
    val header = ByteArrayOutputStream(14)
    header.write(0x80 or op)
    when {
      len < 126 -> header.write(0x80 or len)
      len < 65536 -> {
        header.write(0x80 or 126)
        header.write(len shr 8)
        header.write(len and 0xFF)
      }
      else -> {
        header.write(0x80 or 127)
        for (i in 7 downTo 0) header.write(((len.toLong() shr (8 * i)) and 0xFF).toInt())
      }
    }
    val mask = ByteArray(4)
    random.nextBytes(mask)
    header.write(mask)
    val body = ByteArray(len)
    for (i in 0 until len) body[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
    synchronized(writeLock) {
      try {
        o.write(header.toByteArray())
        o.write(body)
        o.flush()
      } catch (e: IOException) {
        isOpen = false
        closeQuietly()
      }
    }
  }
}
