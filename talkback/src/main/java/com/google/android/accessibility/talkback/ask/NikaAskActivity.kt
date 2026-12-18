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
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika: a transparent window that asks the permissions once (camera, microphone, notifications,
 * place) and then starts the service of the helper. Android allows the camera only when the app
 * has a window at the moment of the start, so the commands go through this window.
 */
class NikaAskActivity : Activity() {
  private var cmd = ""

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    cmd = intent?.getStringExtra(NikaAskService.EXTRA_CMD).orEmpty()
    val need = ArrayList<String>()
    val wantsCamera = cmd == "live" || cmd == "camera_once" || cmd == "photo" || cmd == "video_start"
    val wantsMic = cmd == "live" || cmd == "voice" || cmd == "screen_live" || cmd == "video_start"
    if (wantsCamera && !has(Manifest.permission.CAMERA)) need.add(Manifest.permission.CAMERA)
    if (wantsMic && !has(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)) need.add(Manifest.permission.POST_NOTIFICATIONS)
    val prefs = NikaAskSettings.prefs(this)
    if ((cmd == "live" || cmd == "voice") && NikaAskSettings.location(this) != "never" && !NikaAskLocation.allowed(this) && !prefs.getBoolean("nika_ask_loc_asked", false)) {
      need.add(Manifest.permission.ACCESS_FINE_LOCATION)
      need.add(Manifest.permission.ACCESS_COARSE_LOCATION)
      prefs.edit().putBoolean("nika_ask_loc_asked", true).apply()
    }
    if (cmd == "voice" && !prefs.getBoolean("nika_ask_phone_asked", false)) {
      for (p in PHONE_PERMISSIONS) if (!has(p)) need.add(p)
      prefs.edit().putBoolean("nika_ask_phone_asked", true).apply()
    }
    if (need.isEmpty()) {
      go()
    } else {
      requestPermissions(need.toTypedArray(), 77)
    }
  }

  override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    go()
  }

  private fun has(p: String): Boolean = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

  private fun go() {
    NikaDiag.log("ask", "the window starts the service: " + cmd)
    NikaAskService.start(applicationContext, cmd)
    finish()
  }

  companion object {
    /** What the voice actions of the phone need: calls, contacts, SMS, calendar. Asked once at the first voice talk. */
    val PHONE_PERMISSIONS =
      listOf(
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.SEND_SMS,
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
      )

    @JvmStatic
    fun launch(context: Context, cmd: String) {
      val i =
        Intent(context, NikaAskActivity::class.java)
          .putExtra(NikaAskService.EXTRA_CMD, cmd)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_HISTORY)
      try {
        context.startActivity(i)
      } catch (e: Exception) {
        NikaDiag.log("ask", "the window did not open: " + e)
      }
    }
  }
}
