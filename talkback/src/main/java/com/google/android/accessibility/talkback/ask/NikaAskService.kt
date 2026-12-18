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
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.utils.NikaDiag
import org.json.JSONObject

/**
 * Nika: the service that keeps the camera and the microphone of the helper alive while the screen
 * is off or other apps are in front. It is started from NikaAskActivity, so Android allows the camera.
 */
class NikaAskService : Service() {
  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val cmd = intent?.getStringExtra(EXTRA_CMD).orEmpty()
    goForeground()
    NikaAskSession.attach(this)
    NikaDiag.log("ask", "the service gets: " + cmd)
    NikaAskOnce.runAsync {
      try {
        execute(this, cmd)
      } finally {
        stopIfIdle(this)
      }
    }
    return START_NOT_STICKY
  }

  private fun goForeground() {
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= 26) {
      nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.nika_ask_channel), NotificationManager.IMPORTANCE_LOW))
    }
    val n =
      (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setContentTitle(getString(R.string.nika_ask_notification))
        .setOngoing(true)
        .build()
    try {
      if (Build.VERSION.SDK_INT >= 30) {
        var type = 0
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (type == 0) type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        startForeground(NOTIFICATION_ID, n, type)
      } else {
        startForeground(NOTIFICATION_ID, n)
      }
    } catch (e: Exception) {
      NikaDiag.log("ask", "the foreground start failed: " + e)
    }
  }

  companion object {
    const val EXTRA_CMD = "nika_ask_cmd"
    private const val CHANNEL = "nika_ask"
    private const val NOTIFICATION_ID = 7421

    @JvmStatic
    fun start(context: Context, cmd: String) {
      val i = Intent(context, NikaAskService::class.java).putExtra(EXTRA_CMD, cmd)
      try {
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
      } catch (e: Exception) {
        NikaDiag.log("ask", "the service did not start: " + e)
        NikaAskSpeak.say(context, R.string.nika_ask_failed)
      }
    }

    @JvmStatic
    fun stopIfIdle(context: Context) {
      if (NikaAskSession.idle() && !NikaAskOnce.busy && !NikaAskFallback.Phrases.running) {
        try {
          context.stopService(Intent(context, NikaAskService::class.java))
        } catch (e: Exception) {
          // skip
        }
      }
    }

    /** The commands that need the camera or the microphone and so go through the service. */
    @JvmStatic
    fun execute(app: Context, cmd: String) {
      when (cmd) {
        "live" -> NikaAskSession.startLive(app, NikaAskSettings.startVideo(app))
        "voice" -> NikaAskSession.startLive(app, "none")
        "screen_live" -> NikaAskSession.startLive(app, "screen")
        "camera_once" -> NikaAskOnce.cameraOnce(app)
        "watch" -> NikaAskOnce.watchScreen(app, true)
        "photo" -> {
          val r = NikaAskSession.photoNow(app)
          NikaAskSpeak.say(if (r.has("error")) r.optString("error") else app.getString(R.string.nika_ask_photo_ok))
        }
        "video_start" -> {
          val r = NikaAskSession.videoNow(app, "start")
          if (r.has("error")) NikaAskSpeak.say(r.optString("error")) else NikaAskSpeak.say(app, R.string.nika_ask_video_started)
        }
        else -> NikaDiag.log("ask", "unknown command " + cmd)
      }
    }
  }
}
