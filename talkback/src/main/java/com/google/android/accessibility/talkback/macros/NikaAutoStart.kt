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

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import java.util.Locale

/**
 * Nika 822: Nika stays on after a restart of the phone, and the phone does not put it to sleep.
 *
 * 1. Some phones (OnePlus, OPPO, Realme with ColorOS and others) turn a screen reader off when the user unlocks the
 *    phone after a restart, unless the app is allowed to start by itself. For two minutes after a start or an unlock
 *    Nika watches the list of the turned-on services and puts itself back (this needs the permission
 *    WRITE_SECURE_SETTINGS, which the USB scripts give once).
 * 2. Once, Nika asks Android to let it work in the background without limits (the battery). With it, the phone keeps
 *    the readers (Paperback) awake while they read with the screen off.
 * 3. Once, on the phones that have their own list of the apps that start by themselves, Nika opens that list.
 * Every step goes to the diary (lines autostart).
 */
object NikaAutoStart {
  private const val TAG = "autostart"
  private const val PREFS = "nika_autostart"
  private const val WATCH_MS = 120_000L
  private val CHECKS_MS = longArrayOf(3_000L, 10_000L, 30_000L, 60_000L, 120_000L)

  private val main = Handler(Looper.getMainLooper())
  private var observing = false
  private var watchUntil = 0L
  private var watchFrom = 0L
  @Volatile private var userOff = false
  private var app: Context? = null

  private val AUTOSTART_PAGES =
    listOf(
      ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
      ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
      ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
      ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
      ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
      ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
      ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
      ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
      ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
    )

  /** Called when the service connects (also before the first unlock). */
  /** Whether Nika was on: kept in the storage that is open before the first unlock. */
  private fun state(context: Context) =
    (if (Build.VERSION.SDK_INT >= 24) context.createDeviceProtectedStorageContext() else context)
      .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  private fun setWasOn(context: Context, on: Boolean) {
    try {
      state(context).edit().putBoolean("was_on", on).apply()
    } catch (e: Throwable) {
      // skip
    }
  }

  private fun wasOn(context: Context): Boolean =
    try {
      state(context).getBoolean("was_on", false)
    } catch (e: Throwable) {
      false
    }

  const val OLD_CLASS = "com.google.android.marvin.talkback.TalkBackService"
  const val NEW_CLASS = "ua.nika.NikaService"
  private val SWITCH_MAKERS = setOf("oneplus", "oppo", "realme")

  /** The service of Nika that runs now (Nika 824: the old name or the new one). */
  @JvmStatic
  fun myComponent(context: Context): ComponentName {
    val c =
      try {
        state(context).getString("component", OLD_CLASS) ?: OLD_CLASS
      } catch (e: Throwable) {
        OLD_CLASS
      }
    return ComponentName(context.packageName, c)
  }

  @JvmStatic
  fun start(service: TalkBackService) {
    app = service.applicationContext
    userOff = false
    setWasOn(service.applicationContext, true)
    val cls = service.javaClass.name
    try {
      state(service).edit().putString("component", cls).apply()
    } catch (e: Throwable) {
      // skip
    }
    if (cls != NEW_CLASS) {
      val ctx = service.applicationContext
      val newName = ComponentName(ctx.packageName, NEW_CLASS)
      if (isListed(ctx, newName)) {
        log("the new service is on: the old one turns itself off")
        main.post { try { service.disableSelf() } catch (e: Throwable) { } }
        return
      }
      if (Build.MANUFACTURER.lowercase(Locale.ROOT).trim() in SWITCH_MAKERS) switchToNew(service)
    }
    watch(service.applicationContext, "the service is on")
    NikaUnlock.run(service) { askOnce(service) }
  }

  /** Called when the user turns Nika off on purpose: then Nika does not put itself back. */
  @JvmStatic
  fun userTurnedOff(context: Context) {
    userOff = true
    setWasOn(context.applicationContext, false)
    log("the user turns Nika off: not put back")
  }

  /** Called by the receiver of the start of the phone and of an update of Nika. */
  @JvmStatic
  fun afterBoot(context: Context, why: String) {
    app = context.applicationContext
    if (!wasOn(context.applicationContext)) return
    watch(context.applicationContext, why)
  }

  private fun watch(context: Context, why: String) {
    watchFrom = SystemClock.elapsedRealtime()
    watchUntil = watchFrom + WATCH_MS
    log(why + ": watching for two minutes; may put itself back " + canWrite(context))
    if (!observing) {
      observing = true
      try {
        val observer =
          object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
              check(context, "the list of the services changed")
            }
          }
        val r = context.contentResolver
        r.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
        r.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED), false, observer)
      } catch (e: Throwable) {
        log("cannot watch the settings: $e")
      }
      try {
        val r =
          object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
              watch(context, "the phone is unlocked")
            }
          }
        val f = IntentFilter(Intent.ACTION_USER_UNLOCKED)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
        else context.registerReceiver(r, f)
      } catch (e: Throwable) {
        log("cannot watch the unlock: $e")
      }
    }
    for (d in CHECKS_MS) main.postDelayed({ check(context, "check after " + d / 1000 + " s") }, d)
  }

  private fun me(context: Context): ComponentName = myComponent(context)

  private fun isListed(context: Context, c: ComponentName): Boolean {
    val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
    return list.split(':').any { it.equals(c.flattenToString(), true) || it.equals(c.flattenToShortString(), true) }
  }

  /**
   * Nika 824: on the phones that turn the old service off after a restart, Nika moves to the service with its own name.
   * With the permission from the cable it does it itself; otherwise it asks once and opens the accessibility settings.
   */
  private fun switchToNew(service: TalkBackService) {
    val ctx = service.applicationContext
    val oldName = ComponentName(ctx.packageName, OLD_CLASS).flattenToString()
    val newName = ComponentName(ctx.packageName, NEW_CLASS).flattenToString()
    if (canWrite(ctx)) {
      try {
        val r = ctx.contentResolver
        for (key in listOf(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "accessibility_shortcut_target_service", "accessibility_button_targets")) {
          val v = Settings.Secure.getString(r, key) ?: continue
          val parts = v.split(':').filter { it.isNotBlank() }
          if (parts.none { it.equals(oldName, true) || it.equals(ComponentName(ctx.packageName, OLD_CLASS).flattenToShortString(), true) }) continue
          val nv = parts.map { if (it.equals(oldName, true) || it.equals(ComponentName(ctx.packageName, OLD_CLASS).flattenToShortString(), true)) newName else it }.distinct().joinToString(":")
          Settings.Secure.putString(r, key, nv)
        }
        log("moved to the service with its own name (" + NEW_CLASS + ")")
      } catch (e: Throwable) {
        log("cannot move to the new service: $e")
      }
      return
    }
    val p = service.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    if (p.getBoolean("switch_asked", false)) return
    p.edit().putBoolean("switch_asked", true).apply()
    NikaUnlock.run(service) {
      main.postDelayed(
        {
          say(service, text("switch"))
          try {
            service.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            log("asked to turn on the new service " + NEW_CLASS)
          } catch (e: Throwable) {
            log("cannot open the accessibility settings: $e")
          }
        },
        15_000L,
      )
    }
  }

  private fun canWrite(context: Context): Boolean =
    context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

  private fun listed(context: Context): Boolean {
    val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
    val me = me(context)
    return list.split(':').any { it.equals(me.flattenToString(), true) || it.equals(me.flattenToShortString(), true) }
  }

  private fun check(context: Context, why: String) {
    val now = SystemClock.elapsedRealtime()
    // Nika 824: while moving to the new service, the old one is not put back.
    if (myComponent(context).className == OLD_CLASS && isListed(context, ComponentName(context.packageName, NEW_CLASS))) return
    val on = listed(context)
    val running = TalkBackService.getInstance() != null
    if (now > watchUntil) {
      // Outside the two minutes after a start or an unlock, Nika leaving the list is the user's choice.
      if (!on && why.startsWith("the list")) {
        setWasOn(context, false)
        log("Nika was turned off in the settings: not put back")
      }
      return
    }
    if (userOff || !wasOn(context)) return
    if (on && running) return
    // Just after the start of the phone Android may still be binding the service: wait a little.
    if (on && now - watchFrom < 8_000L) return
    log("$why: in the list $on, working $running")
    if (!canWrite(context)) {
      log("cannot put itself back: no WRITE_SECURE_SETTINGS (run the USB script once)")
      return
    }
    try {
      val r = context.contentResolver
      val me = me(context).flattenToString()
      val list = (Settings.Secure.getString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
        .split(':').filter { it.isNotBlank() && !it.equals(me, true) && !it.startsWith(context.packageName + "/") }
      if (on && !running) {
        // In the list but not bound: take it out and put it back, so Android binds it again.
        Settings.Secure.putString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
        main.postDelayed({ putBack(context, list) }, 600)
      } else {
        putBack(context, list)
      }
    } catch (e: Throwable) {
      log("cannot put itself back: $e")
    }
  }

  private fun putBack(context: Context, others: List<String>) {
    try {
      val r = context.contentResolver
      Settings.Secure.putString(
        r,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        (others + me(context).flattenToString()).joinToString(":"),
      )
      Settings.Secure.putInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
      log("Nika put itself back on")
    } catch (e: Throwable) {
      log("cannot put itself back: $e")
    }
  }

  /** Once: the battery without limits; then (at the next start) the list of the apps that start by themselves. */
  @SuppressLint("BatteryLife")
  private fun askOnce(service: TalkBackService) {
    val p = service.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val pm = service.getSystemService(PowerManager::class.java)
    val free = pm == null || pm.isIgnoringBatteryOptimizations(service.packageName)
    log("works in the background without limits: $free")
    if (!free && !p.getBoolean("battery_asked", false)) {
      p.edit().putBoolean("battery_asked", true).apply()
      main.postDelayed(
        {
          say(service, text("battery"))
          try {
            service.startActivity(
              Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + service.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            log("asked: the battery without limits")
          } catch (e: Throwable) {
            log("cannot ask for the battery: $e")
          }
        },
        8_000L,
      )
      return
    }
    if (p.getBoolean("autostart_asked", false)) return
    val page = AUTOSTART_PAGES.firstOrNull { has(service, it) }
    if (page == null) {
      p.edit().putBoolean("autostart_asked", true).apply()
      return
    }
    p.edit().putBoolean("autostart_asked", true).apply()
    main.postDelayed(
      {
        say(service, text("autostart"))
        try {
          service.startActivity(Intent().setComponent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
          log("opened the list of autostart: " + page.packageName)
        } catch (e: Throwable) {
          log("cannot open the list of autostart: $e")
          try {
            service.startActivity(
              Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + service.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
          } catch (e2: Throwable) {
            // skip
          }
        }
      },
      8_000L,
    )
  }

  private fun has(context: Context, c: ComponentName): Boolean =
    try {
      context.packageManager.getActivityInfo(c, 0)
      true
    } catch (e: Throwable) {
      false
    }

  private fun text(key: String): String {
    val lang = Locale.getDefault().language
    return when (key) {
      "switch" ->
        when (lang) {
          "uk" -> "Щоб Ніка не вимикалася після перезавантаження, увімкніть службу Nika 2 у спеціальних можливостях і натисніть Дозволити. Стара Ніка вимкнеться сама. Відкриваю спеціальні можливості."
          "ru" -> "Чтобы Ника не выключалась после перезагрузки, включите службу Nika 2 в специальных возможностях и нажмите Разрешить. Старая Ника выключится сама. Открываю специальные возможности."
          else -> "So that Nika stays on after a restart, turn on the service Nika 2 in the accessibility settings and tap Allow. The old Nika turns itself off. Opening the accessibility settings."
        }
      "battery" ->
        when (lang) {
          "uk" -> "Ніка просить дозвіл працювати у фоні без обмежень, щоб книги й плеєри не замовкали при вимкненому екрані. Натисніть Дозволити."
          "ru" -> "Ника просит разрешение работать в фоне без ограничений, чтобы книги и плееры не замолкали при выключенном экране. Нажмите Разрешить."
          else -> "Nika asks to work in the background without limits, so books and players do not stop with the screen off. Tap Allow."
        }
      else ->
        when (lang) {
          "uk" -> "Щоб Ніка не вимикалася після перезавантаження, увімкніть для Ніки автозапуск. Відкриваю список."
          "ru" -> "Чтобы Ника не выключалась после перезагрузки, включите для Ники автозапуск. Открываю список."
          else -> "So that Nika stays on after a restart, turn on autostart for Nika. Opening the list."
        }
    }
  }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: Throwable) {
      // skip
    }
  }

  private fun log(text: String) {
    try {
      NikaDiag.log(TAG, text)
    } catch (e: Throwable) {
      // skip
    }
  }
}

/** Nika 822: after the start of the phone or an update of Nika, watch that Nika stays on. */
class NikaAutoStartReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent?) {
    val a = intent?.action ?: return
    if (a == Intent.ACTION_BOOT_COMPLETED || a == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
      a == Intent.ACTION_MY_PACKAGE_REPLACED || a == "android.intent.action.QUICKBOOT_POWERON") {
      NikaAutoStart.afterBoot(context, a.substringAfterLast('.'))
    }
  }
}
