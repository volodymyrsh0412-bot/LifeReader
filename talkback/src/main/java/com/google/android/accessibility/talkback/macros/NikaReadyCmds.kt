/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.macros

import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.watch.NikaWatch
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils

/**
 * Nika 836: the ready voice commands of the phone. They are off until the person turns them on. They are not in the
 * list of the commands of the person, each can be turned off, and own words can be added to it. The commands of the
 * person win. On a watch the ready commands are in the list itself (see [NikaWatch]), so here they are always off.
 */
object NikaReadyCmds {
  const val PREF_ON = "nika_vc_ready_on"
  private const val PREF_OFF = "nika_vc_ready_off"
  private const val PREF_WORDS = "nika_vc_ready_words_"
  private const val GLOBAL = "global"
  const val CALL = "call"
  const val OPEN = "open"

  /** [words] are the phrases divided by semicolons. */
  class Ready(val id: String, val label: String, val kind: String, val value: String, val words: String)

  private fun prefs(context: Context) = SharedPreferencesUtils.getSharedPreferences(context)

  @JvmStatic fun on(context: Context): Boolean = !NikaWatch.isWatch() && prefs(context).getBoolean(PREF_ON, false)

  fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(PREF_ON, on).apply()

  fun enabled(context: Context, id: String): Boolean =
    id !in (prefs(context).getStringSet(PREF_OFF, emptySet()) ?: emptySet<String>())

  fun setEnabled(context: Context, id: String, on: Boolean) {
    val off = HashSet(prefs(context).getStringSet(PREF_OFF, emptySet()) ?: emptySet<String>())
    if (on) off.remove(id) else off.add(id)
    prefs(context).edit().putStringSet(PREF_OFF, off).apply()
  }

  fun ownWords(context: Context, id: String): String = prefs(context).getString(PREF_WORDS + id, "") ?: ""

  fun setOwnWords(context: Context, id: String, words: String) {
    prefs(context).edit().putString(PREF_WORDS + id, words.trim()).apply()
  }

  fun split(words: String): List<String> = words.split(";", "\n").map { it.trim() }.filter { it.isNotEmpty() }

  fun phrases(context: Context, ready: Ready): List<String> = split(ready.words) + split(ownWords(context, ready.id))

  fun all(context: Context): List<Ready> {
    fun s(id: Int) = context.getString(id)
    fun act(id: String, label: Int, value: String, words: String) =
      Ready(id, s(label), NikaVoiceCmds.KIND_ACTION, value, words)
    fun global(id: String, label: Int, action: Int, words: String) = Ready(id, s(label), GLOBAL, action.toString(), words)
    return listOf(
      act("play", R.string.nika_act_media_play, NikaMediaActions.PLAY, "пауза; грай; грай музику; стоп музика; играй; включи музыку; останови музыку; pause; play"),
      act("next", R.string.nika_act_media_next, NikaMediaActions.NEXT, "наступна пісня; наступна; следующая песня; следующая; next song"),
      act("prev", R.string.nika_act_media_previous, NikaMediaActions.PREVIOUS, "попередня пісня; попередня; предыдущая песня; предыдущая; previous song"),
      act("up", R.string.nika_act_media_up, NikaMediaActions.UP, "голосніше; гучніше; музика голосніше; громче; сделай громче; volume up"),
      act("down", R.string.nika_act_media_down, NikaMediaActions.DOWN, "тихіше; музика тихіше; тише; сделай тише; volume down"),
      Ready(CALL, s(R.string.nika_rc_call), CALL, "", s(R.string.nika_rc_call_words)),
      act("answer", R.string.nika_act_call, NikaCallActions.ACTION, "відповісти; прийняти дзвінок; прийняти виклик; ответить; принять вызов; answer"),
      act("decline", R.string.nika_act_call_decline, NikaCallActions.DECLINE, "відхилити; відхилити дзвінок; отклонить; отклонить вызов; decline"),
      act("hangup", R.string.nika_act_call_hangup, NikaCallActions.HANGUP, "закінчити дзвінок; завершити дзвінок; покласти трубку; завершить звонок; положить трубку; hang up"),
      Ready(OPEN, s(R.string.nika_rc_open), OPEN, "", s(R.string.nika_rc_open_words)),
      act("home", R.string.shortcut_home, s(R.string.shortcut_value_home), "додому; на головний екран; головний екран; домой; на главный экран; главный экран; go home"),
      act("back", R.string.shortcut_back, s(R.string.shortcut_value_back), "назад; go back"),
      act("recents", R.string.shortcut_overview, s(R.string.shortcut_value_overview), "останні програми; нещодавні програми; последние приложения; недавние приложения; recent apps"),
      act("notifications", R.string.shortcut_notifications, s(R.string.shortcut_value_notifications), "сповіщення; уведомления; notifications"),
      act("quick", R.string.shortcut_quick_settings, s(R.string.shortcut_value_quick_settings), "швидкі налаштування; быстрые настройки; quick settings"),
      global("screenshot", R.string.nika_rc_screenshot, AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, "знімок екрана; зроби знімок екрана; скріншот; снимок экрана; сделай снимок экрана; скриншот; screenshot"),
      global("lock", R.string.nika_rc_lock, AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "заблокуй екран; заблокувати екран; заблокируй экран; заблокировать экран; lock the screen"),
      act("time", R.string.nika_act_clock_say, "nika_clock_say", "котра година; яка година; скільки часу; который час; сколько времени; what time is it"),
      act("battery", R.string.shortcut_announce_battery_state, s(R.string.shortcut_value_announce_battery_state), "заряд; батарея; скільки заряду; сколько заряда; battery"),
      act("top", R.string.shortcut_read_from_top, s(R.string.shortcut_value_read_from_top), "читай з початку; читати з початку; читай спочатку; читай с начала; читать с начала; read from top"),
      act("on", R.string.shortcut_read_from_current, s(R.string.shortcut_value_read_from_current), "читай далі; читати далі; читай дальше; читать дальше; keep reading"),
      act("repeat", R.string.title_repeat_last_spoken_phrase, s(R.string.shortcut_value_repeat_last_spoken_phrase), "повтори; повторити; повтори ще раз; повтори еще раз; повторить; repeat"),
    )
  }

  private val OPENABLE = setOf("notifications", "quick", "recents", "home")

  /** The label of the ready command that has one of [phrases], if the ready commands are on. */
  fun sameWords(context: Context, phrases: List<String>): String? {
    if (!on(context)) return null
    val mine = phrases.map { NikaVoiceCmds.norm(it) }
    return all(context)
      .filter { it.id != CALL && it.id != OPEN && enabled(context, it.id) }
      .firstOrNull { ready -> phrases(context, ready).any { NikaVoiceCmds.norm(it) in mine } }
      ?.label
  }

  fun run(service: TalkBackService, ready: Ready) {
    NikaDiag.log("voicecmd", "ready " + ready.id)
    when (ready.kind) {
      GLOBAL -> if (!service.performGlobalAction(ready.value.toInt())) NikaVoiceCmds.say(service, service.getString(R.string.nika_vc_failed))
      NikaVoiceCmds.KIND_ACTION ->
        NikaVoiceCmds.run(service, NikaVoiceCmds.Cmd(ready.id, split(ready.words), ready.kind, ready.value, ready.label))
    }
  }

  /** Runs what was said. Returns false if nothing fits. */
  fun handle(service: TalkBackService, said: String): Boolean {
    val own = NikaVoiceCmds.load(service)
    val list = all(service).filter { it.id != CALL && it.id != OPEN && enabled(service, it.id) }
    val calls = enabled(service, CALL)
    val target = if (enabled(service, OPEN)) NikaWatch.openTarget(said) else null
    val choice =
      NikaReadyMatch.choose(
        NikaVoiceCmds.norm(said),
        own.map { c -> c.phrases.map { NikaVoiceCmds.norm(it) } },
        list.map { r -> phrases(service, r).map { NikaVoiceCmds.norm(it) } },
        { calls && NikaWatch.callTarget(it) != null },
        target,
        list.indices.filter { list[it].id in OPENABLE }.toSet(),
        NikaVoiceCmds::scoreFor,
      )
    NikaDiag.log("voicecmd", "choice " + choice.kind)
    when (choice.kind) {
      NikaReadyMatch.Kind.OWN -> NikaVoiceCmds.run(service, own[choice.index])
      NikaReadyMatch.Kind.READY -> run(service, list[choice.index])
      NikaReadyMatch.Kind.CALL -> NikaWatch.call(service, NikaWatch.callTarget(said).orEmpty(), said.contains('+'))
      NikaReadyMatch.Kind.OPEN ->
        if (!NikaWatch.openApp(service, target.orEmpty())) {
          if (choice.own >= 0) {
            NikaVoiceCmds.run(service, own[choice.own])
          } else {
            NikaVoiceCmds.say(service, service.getString(R.string.nika_wa_no_app, target))
          }
        }
      NikaReadyMatch.Kind.NONE -> {
        NikaVoiceCmds.say(service, service.getString(R.string.nika_vc_unknown, said))
        return false
      }
    }
    return true
  }
}
