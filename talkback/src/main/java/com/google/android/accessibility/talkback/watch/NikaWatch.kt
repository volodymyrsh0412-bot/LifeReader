/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.watch

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.speech.SpeechRecognizer
import android.telecom.TelecomManager
import android.view.KeyEvent
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.clock.NikaClockActions
import com.google.android.accessibility.talkback.macros.NikaCallActions
import com.google.android.accessibility.talkback.macros.NikaMacroActions
import com.google.android.accessibility.talkback.macros.NikaMediaActions
import com.google.android.accessibility.talkback.macros.NikaOpenApps
import com.google.android.accessibility.talkback.macros.NikaVoiceCmds
import com.google.android.accessibility.talkback.macros.NikaVoiceEngines
import com.google.android.accessibility.talkback.permission.PermissionUtils
import com.google.android.accessibility.talkback.translate.NikaTranslatorActions
import com.google.android.accessibility.utils.FormFactorUtils
import com.google.android.accessibility.utils.NikaBeep
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika 835: Nika on a watch (Wear OS): the ready voice commands, "call ..." and "open ...", the action of the button
 * of the watch, the trial and the key. On a phone only "call ..." and "open ..." are used (see NikaReadyCmds).
 */
object NikaWatch {
  const val PREF_BUTTON = "nika_wa_button"
  private const val PREF_SEEDED = "nika_wa_seeded"
  private const val PREF_SEEDED_839 = "nika_wa_seeded_839"
  /** Nika 839: whose music the commands control: "auto", "watch" or "phone". */
  const val PREF_MUSIC = "nika_wa_music"
  private const val MUSIC_HERE_MS = 10 * 60_000L
  private const val SPEECH_ACTIVITY = "com.google.android.accessibility.talkback.watch.NikaSpeechActivity"
  private const val LICENSE_CACHE_MS = 60_000L
  private const val LICENSE_CHECK_MS = 30 * 60_000L

  private val handler = Handler(Looper.getMainLooper())
  @Volatile private var activeUntil = 0L
  private var speechDone: ((Boolean, String) -> Unit)? = null

  @JvmStatic fun isWatch(): Boolean = FormFactorUtils.isAndroidWear()

  private fun prefs(context: Context) = SharedPreferencesUtils.getSharedPreferences(context)

  // ---------------------------------------------------------------- start

  /** Called when the service starts and the storage is open. */
  @JvmStatic
  fun start(service: TalkBackService) {
    if (!isWatch()) return
    try {
      NikaDiag.log(
        "watch",
        android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE + ", speech recognizer: " +
          SpeechRecognizer.isRecognitionAvailable(service),
      )
      if (!prefs(service).getBoolean(PREF_SEEDED, false)) {
        restoreCommands(service)
        prefs(service).edit().putBoolean(PREF_SEEDED, true).putBoolean(PREF_SEEDED_839, true).apply()
      } else if (!prefs(service).getBoolean(PREF_SEEDED_839, false)) {
        // Only the new command: the ones that the person removed do not come back.
        restoreCommands(service, setOf("wa_screen"))
        prefs(service).edit().putBoolean(PREF_SEEDED_839, true).apply()
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("watch", "start: $e")
    }
    handler.removeCallbacksAndMessages(LICENSE_TOKEN)
    licenseLoop(service)
  }

  private val LICENSE_TOKEN = Any()

  private fun later(ms: Long, run: () -> Unit) {
    handler.postAtTime(Runnable { run() }, LICENSE_TOKEN, SystemClock.uptimeMillis() + ms)
  }

  /** Asks the bot for the trial once, and for the answer to a request while there is one. */
  private fun licenseLoop(service: TalkBackService) {
    if (TalkBackService.getInstance() !== service && TalkBackService.getInstance() != null) return
    Thread {
        try {
          if (!NikaWatchLicense.trialKnown(service) && !NikaWatchLicense.hasKey(service)) NikaWatchLicense.trial(service)
          if (NikaWatchLicense.pending(service)) poll(service)
          activeUntil = 0L
        } catch (e: RuntimeException) {
          NikaDiag.log("license", "check: $e")
        }
      }
      .start()
    later(LICENSE_CHECK_MS) { licenseLoop(service) }
  }

  /** Takes the answer of the developer. Not on the main thread. Says it aloud when there is one. */
  fun poll(context: Context): String {
    val answer = NikaWatchLicense.poll(context)
    val text =
      when {
        answer == "ok" -> context.getString(R.string.nika_wa_got_key)
        answer == "no" -> context.getString(R.string.nika_wa_ask_no)
        answer.startsWith("err:") -> answer.removePrefix("err:")
        else -> ""
      }
    activeUntil = 0L
    if (text.isNotEmpty()) {
      handler.post { TalkBackService.getInstance()?.let { NikaVoiceCmds.say(it, text) } }
    }
    return text
  }

  // ---------------------------------------------------------------- what needs the key

  /** True on a watch whose 10 days are over and that has no key. */
  @JvmStatic
  fun locked(context: Context): Boolean {
    if (!isWatch()) return false
    val now = SystemClock.elapsedRealtime()
    if (now < activeUntil) return false
    return try {
      val active = NikaWatchLicense.active(context)
      if (active) activeUntil = now + LICENSE_CACHE_MS
      !active
    } catch (e: RuntimeException) {
      NikaDiag.log("license", "state: $e")
      false
    }
  }

  /** The same, and says why nothing happens. */
  @JvmStatic
  fun lockedAloud(service: TalkBackService): Boolean {
    if (!locked(service)) return false
    NikaVoiceCmds.say(service, service.getString(R.string.nika_wa_locked))
    return true
  }

  /** The gestures and the keys: reading the screen, moving, the music and the calls always work. */
  @JvmStatic
  fun blocked(service: TalkBackService, action: String): Boolean {
    if (!isWatch()) return false
    val paid =
      action == NikaVoiceCmds.ACTION_LISTEN ||
        action.startsWith(NikaMacroActions.actionOf("")) ||
        NikaVoiceCmds.isCmdAction(action) ||
        NikaTranslatorActions.isAction(action) ||
        action == com.google.android.accessibility.talkback.nikafocus.NikaOcr.PICTURE ||
        action == com.google.android.accessibility.talkback.nikafocus.NikaOcr.DESCRIBE ||
        NikaClockActions.isAction(action)
    return paid && lockedAloud(service)
  }

  // ---------------------------------------------------------------- the keys and the button

  /** Every key that the watch gives to a screen reader is written to the diary. */
  @JvmStatic
  fun onKey(event: KeyEvent) {
    if (!isWatch() || event.repeatCount > 0) return
    NikaDiag.log(
      "key",
      "watch: " + KeyEvent.keyCodeToString(event.keyCode) + (if (event.action == KeyEvent.ACTION_DOWN) " down" else " up"),
    )
  }

  /** Nika 839: there are three programs "Nika: button", so that every way to press can have its own action. */
  @JvmStatic
  fun buttonPref(number: Int): String = if (number <= 1) PREF_BUTTON else PREF_BUTTON + number

  @JvmStatic
  fun buttonAction(context: Context, number: Int): String {
    val usual =
      when (number) {
        2 -> NikaMediaActions.UP
        3 -> NikaMediaActions.DOWN
        else -> NikaVoiceCmds.ACTION_LISTEN
      }
    return prefs(context).getString(buttonPref(number), usual) ?: usual
  }

  /** The program "Nika: button": the watch opens it by a press of its button. */
  @JvmStatic
  fun button(number: Int): Boolean {
    val service = TalkBackService.getInstance() ?: return false
    val action = buttonAction(service, number)
    NikaDiag.log("watch", "button $number: $action")
    // The window of the button closes first, so that the action goes to the screen below it.
    handler.postDelayed({ service.performNikaKeyAction(action) }, 400)
    return true
  }

  // ---------------------------------------------------------------- the music and the notifications (Nika 839)

  private var musicHereAt = 0L

  /** Whether a command for the music goes to the phone. Never on a phone. */
  @JvmStatic
  fun musicOnPhone(context: Context): Boolean {
    if (!isWatch()) return false
    return when (prefs(context).getString(PREF_MUSIC, "auto")) {
      "watch" -> false
      "phone" -> true
      else -> {
        val now = SystemClock.elapsedRealtime()
        val active = context.getSystemService(android.media.AudioManager::class.java)?.isMusicActive == true
        if (active) musicHereAt = now
        // The music of the watch that was just paused is still the music of the watch.
        !active && (musicHereAt == 0L || now - musicHereAt > MUSIC_HERE_MS)
      }
    }
  }

  /**
   * A watch has no action "Notifications" for a screen reader. With the access Nika reads them; without it she opens the
   * list as a finger does, and says so if nothing changed. False on a phone: there the usual action works.
   */
  @JvmStatic
  fun notifications(): Boolean {
    if (!isWatch()) return false
    val service = TalkBackService.getInstance() ?: return false
    if (com.google.android.accessibility.talkback.notificationlist.NotificationList.isAccessGranted(service)) {
      com.google.android.accessibility.talkback.nikafocus.NikaReadNotifs.perform(service)
      return true
    }
    service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
    handler.postDelayed(
      {
        val before = screen(service)
        swipeToNotifications(service)
        handler.postDelayed(
          {
            val same = screen(service) == before
            NikaDiag.log("watch", "notifications by a swipe, the screen changed: " + !same)
            if (same) NikaVoiceCmds.say(service, service.getString(R.string.nika_wa_notif_fail))
          },
          1500L,
        )
      },
      1000L,
    )
    return true
  }

  private fun screen(service: TalkBackService): String {
    val root = service.rootInActiveWindow ?: return ""
    return root.packageName.toString() + root.windowId +
      com.google.android.accessibility.talkback.nikafocus.NikaQuickActions.nodes(root).joinToString("|") {
        (it.contentDescription ?: it.text ?: "").toString()
      }
  }

  /** On a Galaxy Watch the notifications are to the left of the face, on the others below it. */
  private fun swipeToNotifications(service: TalkBackService) {
    val size = service.resources.displayMetrics
    val w = size.widthPixels.toFloat()
    val h = size.heightPixels.toFloat()
    val path = android.graphics.Path()
    if (android.os.Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
      path.moveTo(w * 0.15f, h * 0.5f)
      path.lineTo(w * 0.9f, h * 0.5f)
    } else {
      path.moveTo(w * 0.5f, h * 0.95f)
      path.lineTo(w * 0.5f, h * 0.2f)
    }
    val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, 250L)
    service.dispatchGesture(android.accessibilityservice.GestureDescription.Builder().addStroke(stroke).build(), null, null)
  }

  // ---------------------------------------------------------------- the ready commands

  /** Adds the ready commands that are not in the list. The commands of the person stay. */
  fun restoreCommands(context: Context, only: Set<String>? = null) {
    val list = NikaVoiceCmds.load(context)
    val have = list.map { it.id }.toSet()
    fun s(id: Int) = context.getString(id)
    val ready =
      listOf(
        Triple("wa_up", NikaMediaActions.UP, "голосніше; гучніше; музика голосніше; громче; сделай громче; volume up"),
        Triple("wa_down", NikaMediaActions.DOWN, "тихіше; музика тихіше; тише; сделай тише; volume down"),
        Triple("wa_next", NikaMediaActions.NEXT, "наступна пісня; наступна; следующая песня; следующая; next song"),
        Triple("wa_prev", NikaMediaActions.PREVIOUS, "попередня пісня; попередня; предыдущая песня; предыдущая; previous song"),
        Triple("wa_play", NikaMediaActions.PLAY, "пауза; грай; грай музику; стоп музика; играй; включи музыку; pause; play"),
        Triple("wa_time", "nika_clock_say", "котра година; яка година; скільки часу; который час; сколько времени; what time is it"),
        Triple("wa_batt", s(R.string.shortcut_value_announce_battery_state), "заряд; батарея; скільки заряду; сколько заряда; battery"),
        Triple("wa_home", s(R.string.shortcut_value_home), "додому; на головний екран; домой; на главный экран; go home"),
        Triple("wa_back", s(R.string.shortcut_value_back), "назад; go back"),
        Triple("wa_notif", s(R.string.shortcut_value_notifications), "сповіщення; уведомления; notifications"),
        Triple("wa_quick", s(R.string.shortcut_value_quick_settings), "швидкі налаштування; быстрые настройки; quick settings"),
        Triple("wa_screen", "nika_ocr_screen", "що на екрані; опиши екран; прочитай екран; візуальний помічник; что на экране; опиши экран; прочитай экран; what is on the screen; describe the screen"),
        Triple("wa_answer", NikaCallActions.ACTION, "відповісти; прийняти дзвінок; прийняти виклик; ответить; принять вызов; answer"),
        Triple("wa_decline", NikaCallActions.DECLINE, "відхилити; відхилити дзвінок; отклонить; отклонить вызов; decline"),
        Triple("wa_end", NikaCallActions.HANGUP, "закінчити дзвінок; завершити дзвінок; покласти трубку; завершить звонок; положить трубку; hang up"),
      )
    for ((id, action, phrases) in ready) {
      if (id in have || (only != null && id !in only)) continue
      val words = phrases.split(";").map { it.trim() }
      list.add(NikaVoiceCmds.Cmd(id, words, NikaVoiceCmds.KIND_ACTION, action, label(context, action) ?: words[0]))
    }
    NikaVoiceCmds.save(context, list)
  }

  private fun label(context: Context, action: String): String? =
    NikaMacroActions.label(context, action) ?: NikaClockActions.label(context, action)

  // ---------------------------------------------------------------- the speech recognizer of the watch

  /**
   * Some watches have no speech recognizer for services, only its window. Then the window is opened. Returns false when
   * the usual way must be used.
   */
  fun systemSpeech(service: TalkBackService, engine: String, seconds: Int, done: (Boolean, String) -> Unit): Boolean {
    if (!isWatch() || engine != NikaVoiceEngines.ANDROID || SpeechRecognizer.isRecognitionAvailable(service)) return false
    NikaDiag.log("watch", "opening the window of the speech recognizer")
    speechDone = done
    return try {
      service.startActivity(
        Intent()
          .setClassName(service, SPEECH_ACTIVITY)
          .putExtra("lang", NikaVoiceCmds.language(service))
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
      )
      handler.postDelayed({ if (speechDone === done) speechResult(true, "") }, seconds * 1000L + 25_000L)
      true
    } catch (e: RuntimeException) {
      NikaDiag.log("watch", "no window of the recognizer: $e")
      speechDone = null
      false
    }
  }

  /** The window of the recognizer answered. */
  @JvmStatic
  fun speechResult(ok: Boolean, text: String) {
    handler.post {
      val done = speechDone ?: return@post
      speechDone = null
      done(ok, if (ok) text else TalkBackService.getInstance()?.getString(R.string.nika_wa_no_speech) ?: "")
    }
  }

  /** The microphone must be allowed before the first command. True: the person is asked now. */
  @JvmStatic
  fun askMicrophone(service: TalkBackService): Boolean {
    if (!isWatch() || granted(service, Manifest.permission.RECORD_AUDIO)) return false
    askPermissions(service, Manifest.permission.RECORD_AUDIO)
    return true
  }

  private fun granted(context: Context, permission: String) =
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

  private fun askPermissions(service: TalkBackService, vararg permissions: String) {
    NikaVoiceCmds.say(service, service.getString(R.string.nika_wa_permission))
    PermissionUtils.requestPermissions(service, *permissions)
  }

  // ---------------------------------------------------------------- "call ..." and "open ..."

  private val CALL =
    Regex("^(?:будь ласка |пожалуйста )?(?:подзвони|подзвонити|дзвони|зателефонуй|зателефонувати|набери|набрати|позвони|позвонить|набрать|call|dial) (?:до |на номер |на |к |номер |to )?(.+)$")
  private val OPEN =
    Regex("^(?:будь ласка |пожалуйста )?(?:відкрий|відкрити|відкрийте|запусти|запустити|открой|открыть|запустить|open|launch) (?:програму |додаток |приложение |программу |app )?(.+)$")
  private val YES = setOf("так", "да", "ага", "угу", "дзвони", "подзвони", "звони", "позвони", "yes", "ok", "окей", "ок", "добре", "хорошо", "call")

  /** Whether [said] is a request to call: it wins over a command that only looks like it. */
  fun wantsCall(said: String): Boolean = isWatch() && callTarget(said) != null

  /** The name or the number after "call", or null. */
  internal fun callTarget(said: String): String? = CALL.find(NikaVoiceCmds.norm(said))?.groupValues?.get(1)?.trim()

  /** The program after "open", or null. */
  internal fun openTarget(said: String): String? = OPEN.find(NikaVoiceCmds.norm(said))?.groupValues?.get(1)?.trim()

  /** Handles words that no command fits. Returns false if they are not understood. */
  fun understand(service: TalkBackService, said: String): Boolean {
    if (!isWatch()) return false
    callTarget(said)?.let {
      call(service, it, said.contains('+'))
      return true
    }
    openTarget(said)?.let {
      if (!openApp(service, it)) NikaVoiceCmds.say(service, service.getString(R.string.nika_wa_no_app, it))
      return true
    }
    return false
  }

  /** Opens the program with this name. Returns false if there is none. */
  internal fun openApp(service: TalkBackService, name: String): Boolean {
    val best =
      NikaOpenApps.apps(service)
        .map { Pair(it, NikaVoiceCmds.scoreFor(name, NikaVoiceCmds.norm(it.label))) }
        .maxByOrNull { it.second }
    if (best == null || best.second < 0.72) return false
    NikaDiag.log("watch", "open " + best.first.pkg + ", " + best.second)
    service.packageManager.getLaunchIntentForPackage(best.first.pkg)?.let {
      service.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    return true
  }

  class Contact(val name: String, val number: String)

  internal fun call(service: TalkBackService, target: String, plus: Boolean) {
    val digits = target.replace(" ", "")
    if (digits.length >= 3 && digits.all { it.isDigit() }) {
      if (!granted(service, Manifest.permission.CALL_PHONE)) {
        askPermissions(service, Manifest.permission.CALL_PHONE)
        return
      }
      confirm(service, digits.toList().joinToString(" "), (if (plus) "+" else "") + digits)
      return
    }
    if (!granted(service, Manifest.permission.CALL_PHONE) || !granted(service, Manifest.permission.READ_CONTACTS)) {
      askPermissions(service, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS)
      return
    }
    Thread {
        val found = NikaContactNames.best(target, contacts(service))
        NikaDiag.log("watch", "contacts that fit: " + found.size)
        handler.post {
          when {
            found.isEmpty() -> NikaVoiceCmds.say(service, service.getString(R.string.nika_wa_no_contact, target))
            found.size > 1 ->
              NikaVoiceCmds.say(service, service.getString(R.string.nika_wa_many_contacts, found.take(4).joinToString(", ") { it.name }))
            else -> confirm(service, found[0].name, found[0].number)
          }
        }
      }
      .start()
  }

  private fun contacts(context: Context): List<Contact> {
    val out = ArrayList<Contact>()
    try {
      context.contentResolver
        .query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, Phone.IS_SUPER_PRIMARY + " DESC")
        ?.use {
          while (it.moveToNext()) {
            out.add(Contact(it.getString(0) ?: continue, it.getString(1) ?: continue))
          }
        }
    } catch (e: RuntimeException) {
      NikaDiag.log("watch", "contacts: $e")
    }
    NikaDiag.log("watch", "numbers in the contacts: " + out.size)
    return out
  }

  /** A call is always confirmed by voice, so that a word heard wrong does not call somebody. */
  private fun confirm(service: TalkBackService, name: String, number: String) {
    val question = service.getString(R.string.nika_wa_call_ask, name)
    NikaVoiceCmds.say(service, question)
    handler.postDelayed(
      {
        NikaBeep.play(service, NikaBeep.START)
        NikaVoiceCmds.recognize(service, 5) { ok, text ->
          NikaBeep.play(service, NikaBeep.STOP)
          if (ok && NikaVoiceCmds.norm(text).split(' ').any { it in YES }) {
            place(service, number)
          } else {
            NikaVoiceCmds.say(service, service.getString(R.string.nika_wa_call_no))
          }
        }
      },
      1100L + question.length * 70L,
    )
  }

  private fun place(service: TalkBackService, number: String) {
    val uri = Uri.fromParts("tel", number, null)
    try {
      val telecom = service.getSystemService(TelecomManager::class.java)
      if (telecom != null) {
        telecom.placeCall(uri, Bundle())
        return
      }
    } catch (e: SecurityException) {
      NikaDiag.log("watch", "call: $e")
    } catch (e: IllegalStateException) {
      NikaDiag.log("watch", "call: $e")
    }
    try {
      service.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: RuntimeException) {
      NikaVoiceCmds.say(service, service.getString(R.string.nika_vc_failed))
    }
  }
}
