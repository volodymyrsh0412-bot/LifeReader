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
package com.google.android.accessibility.talkback.preference.base

import android.app.Activity
import android.os.Build
import android.widget.EditText
import android.widget.Toast
import com.google.android.accessibility.talkback.BuildConfig
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.material.A11yAlertDialogWrapper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Nika, version 158: the diary goes straight to the developer: the support bot (Cloudflare) sends the file to him in a
 * private Telegram chat, not to the group. The person can write a few words about what happened.
 */
object NikaLogSend {
  private const val URL_LOG = "https://nika-bot.nika-90404.workers.dev/log"
  // Not a secret (the code is public): it only keeps random requests away.
  private const val KEY = "nika-log-5Rk2pQ8w"
  private const val MAX_BYTES = 6 * 1024 * 1024

  @JvmStatic
  fun ask(activity: Activity) {
    val edit = EditText(activity)
    edit.hint = activity.getString(R.string.nika_log_note_hint)
    edit.minLines = 2
    A11yAlertDialogWrapper.materialDialogBuilder(activity)
      .setTitle(activity.getString(R.string.nika_log_note_title))
      .setView(edit)
      .setPositiveButton(activity.getString(R.string.nika_log_send_btn)) { _, _ -> send(activity, edit.text?.toString() ?: "") }
      .setNegativeButton(activity.getString(android.R.string.cancel)) { _, _ -> }
      .create()
      .show()
  }

  private fun diary(activity: Activity): ByteArray {
    val dir = activity.applicationContext.filesDir
    val parts = listOf(File(dir, "nika-diary-old.txt"), File(dir, "nika-diary.txt")).filter { it.exists() }
    var bytes = parts.fold(ByteArray(0)) { acc, f -> acc + f.readBytes() }
    if (bytes.size > MAX_BYTES) bytes = bytes.copyOfRange(bytes.size - MAX_BYTES, bytes.size)
    return bytes
  }

  private fun send(activity: Activity, note: String) {
    val app = activity.applicationContext
    Toast.makeText(app, R.string.nika_log_sending, Toast.LENGTH_SHORT).show()
    Thread {
      val error: String? =
        try {
          val body = diary(activity)
          if (body.isEmpty()) {
            app.getString(R.string.nika_log_empty)
          } else {
            val info = Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " (" +
              Build.VERSION.SDK_INT + "), Nika " + BuildConfig.COMMIT_COUNT
            val c = URL(URL_LOG).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 20000
            c.readTimeout = 60000
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            c.setRequestProperty("X-Nika-Key", KEY)
            c.setRequestProperty("X-Nika-Info", URLEncoder.encode(info, "UTF-8"))
            c.setRequestProperty("X-Nika-Note", URLEncoder.encode(note.trim().take(700), "UTF-8"))
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            c.disconnect()
            if (code == 200) null else "HTTP $code"
          }
        } catch (e: Exception) {
          e.javaClass.simpleName + ": " + (e.message ?: "")
        }
      NikaDiag.log("logsend", if (error == null) "the diary is sent to the developer" else "not sent: " + error)
      activity.runOnUiThread {
        Toast.makeText(
            app,
            if (error == null) app.getString(R.string.nika_log_sent) else app.getString(R.string.nika_log_failed, error),
            Toast.LENGTH_LONG,
          )
          .show()
      }
    }.start()
  }
}
