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

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import androidx.annotation.StringRes
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika 835: the music. Actions for gestures, keys, macros and voice commands: the volume of the media (the actions
 * "increase volume" and "decrease volume" of TalkBack change the volume of the speech), play or pause, next, previous.
 */
object NikaMediaActions {
  const val UP = "nika_media_up"
  const val DOWN = "nika_media_down"
  const val PLAY = "nika_media_play"
  const val NEXT = "nika_media_next"
  const val PREVIOUS = "nika_media_previous"

  /** [value] is saved in the settings of the gestures, so it must never change once released. */
  class Action(val value: String, @StringRes val labelRes: Int)

  @JvmField
  val ACTIONS: List<Action> =
    listOf(
      Action(UP, R.string.nika_act_media_up),
      Action(DOWN, R.string.nika_act_media_down),
      Action(PLAY, R.string.nika_act_media_play),
      Action(NEXT, R.string.nika_act_media_next),
      Action(PREVIOUS, R.string.nika_act_media_previous),
    )

  private fun find(value: String?): Action? = ACTIONS.firstOrNull { it.value == value }

  @JvmStatic fun isAction(value: String?): Boolean = find(value) != null

  @JvmStatic fun label(context: Context, value: String?): String? = find(value)?.let { context.getString(it.labelRes) }

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    val audio = service.getSystemService(AudioManager::class.java) ?: return false
    when (value) {
      UP -> volume(service, audio, AudioManager.ADJUST_RAISE)
      DOWN -> volume(service, audio, AudioManager.ADJUST_LOWER)
      PLAY -> key(audio, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
      NEXT -> key(audio, KeyEvent.KEYCODE_MEDIA_NEXT)
      PREVIOUS -> key(audio, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
      else -> return false
    }
    return true
  }

  private fun volume(service: TalkBackService, audio: AudioManager, direction: Int) {
    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    NikaDiag.log("media", "volume $now of $max")
    NikaVoiceCmds.say(service, (now * 100 / max).toString() + "%")
  }

  private fun key(audio: AudioManager, code: Int) {
    NikaDiag.log("media", KeyEvent.keyCodeToString(code) + ", music active: " + audio.isMusicActive)
    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
  }
}
