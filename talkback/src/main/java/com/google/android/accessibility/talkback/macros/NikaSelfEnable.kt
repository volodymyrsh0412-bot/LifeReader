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
import android.os.Handler
import android.os.Looper
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika: turns its own accessibility service on again when the system has turned it off or has left it dead (after a restart
 * of the phone or a failure). It works only after the permission WRITE_SECURE_SETTINGS was given once with adb. The check
 * runs after the start of the phone (and again a minute later), after an update and every 15 minutes.
 */
object NikaSelfEnable {
  const val PREF = "nika_selfenable"
  private const val JOB_ID = 4711
  private const val JOB_LATE_ID = 4712
  private const val LOG_PREF = "nika_selfenable_log"
  private const val RESTART_PREF = "nika_selfenable_restart"

  @JvmStatic
  fun enabled(context: Context): Boolean =
    SharedPreferencesUtils.getSharedPreferences(context).getBoolean(PREF, false)

  /** The line goes to the diary and is also kept, because after a start of the phone the diary may be off. */
  private fun note(context: Context, text: String) {
    NikaDiag.log("selfenable", text)
    try {
      val p = context.getSharedPreferences(LOG_PREF, Context.MODE_PRIVATE)
      val old = (p.getString("lines", "") ?: "").split('\n').filter { it.isNotEmpty() }.takeLast(19)
      val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
      p.edit().putString("lines", (old + "$stamp $text").joinToString("\n")).apply()
    } catch (e: Throwable) {
      // skip
    }
  }

  /** Puts the kept lines into the diary (called when the service itself starts). */
  @JvmStatic
  fun flushLog(context: Context) {
    try {
      val p = context.getSharedPreferences(LOG_PREF, Context.MODE_PRIVATE)
      val lines = (p.getString("lines", "") ?: "").split('\n').filter { it.isNotEmpty() }
      for (l in lines) NikaDiag.log("selfenable-earlier", l)
      p.edit().remove("lines").apply()
    } catch (e: Throwable) {
      // skip
    }
  }

  /**
   * Adds the service to the list of the enabled ones when it is missing. When it is listed but is not running (the system
   * left it dead after a restart), the entry is taken out and put back, so that the system starts the service again.
   * Gives true when the service is listed.
   */
  @JvmStatic
  fun ensure(context: Context, why: String, allowRestart: Boolean = false): Boolean {
    try {
      if (!enabled(context)) return false
      if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) {
        note(context, "$why: no permission WRITE_SECURE_SETTINGS (give it with adb)")
        return false
      }
      // The service in the manifest is com.google.android.marvin.talkback.TalkBackService (not the class of the code).
      val me = ComponentName(context.packageName, "com.google.android.marvin.talkback.TalkBackService")
      val alt = ComponentName(context, TalkBackService::class.java)
      val resolver = context.contentResolver
      val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
      val parts = current.split(':').filter { it.isNotEmpty() }
      val listed = parts.any { val c = ComponentName.unflattenFromString(it); c == me || c == alt }
      val globalOn = Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
      val running = TalkBackService.getInstance() != null
      if (listed && globalOn) {
        if (running || !allowRestart) {
          if (!running) note(context, "$why: listed, but not running yet")
          return true
        }
        val p = context.getSharedPreferences(LOG_PREF, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - p.getLong(RESTART_PREF, 0L) < 5 * 60 * 1000L) return true
        p.edit().putLong(RESTART_PREF, now).apply()
        note(context, "$why: listed, but the service is not running: switching it off and on")
        val others = parts.filter { val c = ComponentName.unflattenFromString(it); c != me && c != alt }
        Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
        try {
          Thread.sleep(1500)
        } catch (e: InterruptedException) {
          // go on
        }
        Settings.Secure.putString(
          resolver,
          Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
          (others + me.flattenToString()).joinToString(":"),
        )
        Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        return true
      }
      if (!listed) {
        Settings.Secure.putString(
          resolver,
          Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
          (parts + me.flattenToString()).joinToString(":"),
        )
      }
      if (!globalOn) Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
      note(context, "$why: the service was off (listed: $listed, accessibility on: $globalOn, running: $running), it is turned on again")
      return true
    } catch (e: Throwable) {
      note(context, "$why failed: $e")
      return false
    }
  }

  /** Plans the check every 15 minutes; the plan stays after a restart of the phone. */
  @JvmStatic
  fun schedule(context: Context) {
    try {
      if (context is TalkBackService) flushLog(context)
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

  /** One more check a minute after the start of the phone: the service has had time to start by itself. */
  @JvmStatic
  fun scheduleLate(context: Context) {
    try {
      val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
      scheduler.schedule(
        JobInfo.Builder(JOB_LATE_ID, ComponentName(context, NikaSelfEnableJob::class.java))
          .setMinimumLatency(60 * 1000L)
          .setOverrideDeadline(3 * 60 * 1000L)
          .setPersisted(true)
          .build()
      )
    } catch (e: Throwable) {
      NikaDiag.log("selfenable", "late check failed: $e")
    }
  }
}

class NikaSelfEnableReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent?) {
    val why = intent?.action ?: "receiver"
    NikaSelfEnable.ensure(context, why)
    NikaSelfEnable.schedule(context)
    NikaSelfEnable.scheduleLate(context)
  }
}

class NikaSelfEnableJob : JobService() {
  override fun onStartJob(params: JobParameters?): Boolean {
    Thread {
      NikaSelfEnable.ensure(this, "job", true)
      try {
        jobFinished(params, false)
      } catch (e: Throwable) {
        // skip
      }
    }.start()
    return true
  }

  override fun onStopJob(params: JobParameters?): Boolean = false
}
