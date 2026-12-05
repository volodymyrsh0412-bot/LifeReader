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

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika: turns its own accessibility service on again when the system has turned it off (after a restart of the phone or a
 * failure). It works only after the permission WRITE_SECURE_SETTINGS was given once with adb. The check runs after the
 * start of the phone, after an update and every 15 minutes.
 */
object NikaSelfEnable {
  const val PREF = "nika_selfenable"
  private const val JOB_ID = 4711

  @JvmStatic
  fun enabled(context: Context): Boolean =
    SharedPreferencesUtils.getSharedPreferences(context).getBoolean(PREF, true)

  /** Adds the service to the list of the enabled ones when it is missing. Gives true when the service is listed. */
  @JvmStatic
  fun ensure(context: Context, why: String): Boolean {
    try {
      if (!enabled(context)) return false
      if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) {
        NikaDiag.log("selfenable", "$why: no permission WRITE_SECURE_SETTINGS (give it with adb)")
        return false
      }
      val me = ComponentName(context, TalkBackService::class.java)
      val resolver = context.contentResolver
      val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
      val parts = current.split(':').filter { it.isNotEmpty() }
      val listed = parts.any { ComponentName.unflattenFromString(it) == me }
      val globalOn = Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
      if (listed && globalOn) return true
      if (!listed) {
        Settings.Secure.putString(
          resolver,
          Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
          (parts + me.flattenToString()).joinToString(":"),
        )
      }
      if (!globalOn) Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
      NikaDiag.log("selfenable", "$why: the service was off, it is turned on again")
      return true
    } catch (e: Throwable) {
      NikaDiag.log("selfenable", "$why failed: $e")
      return false
    }
  }

  /** Plans the check every 15 minutes; the plan stays after a restart of the phone. */
  @JvmStatic
  fun schedule(context: Context) {
    try {
      val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
      if (!enabled(context)) {
        scheduler.cancel(JOB_ID)
        return
      }
      if (scheduler.getPendingJob(JOB_ID) != null) return
      scheduler.schedule(
        JobInfo.Builder(JOB_ID, ComponentName(context, NikaSelfEnableJob::class.java))
          .setPeriodic(15 * 60 * 1000L)
          .setPersisted(true)
          .build()
      )
    } catch (e: Throwable) {
      NikaDiag.log("selfenable", "schedule failed: $e")
    }
  }
}

class NikaSelfEnableReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent?) {
    NikaSelfEnable.ensure(context, intent?.action ?: "receiver")
    NikaSelfEnable.schedule(context)
  }
}

class NikaSelfEnableJob : JobService() {
  override fun onStartJob(params: JobParameters?): Boolean {
    NikaSelfEnable.ensure(this, "job")
    return false
  }

  override fun onStopJob(params: JobParameters?): Boolean = false
}
