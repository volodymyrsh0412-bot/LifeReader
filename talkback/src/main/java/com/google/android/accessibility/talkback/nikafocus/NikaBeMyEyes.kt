/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.nikafocus

import android.accessibilityservice.AccessibilityService
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.screencapture.NikaShot
import com.google.android.accessibility.utils.widget.DialogUtils

/**
 * Nika 843: Be My Eyes by a gesture. A picture of the item in focus or of the screen goes to it without the list "Share"; the
 * call to a volunteer is started and ended by the same action: Nika presses the buttons of the app itself.
 */
object NikaBeMyEyes {
  const val ITEM = "nika_bme_item"
  const val SCREEN = "nika_bme_screen"
  const val CALL = "nika_bme_call"
  const val PREF_ASK = "nika_bme_ask"
  const val PACKAGE = "com.bemyeyes.bemyeyes"

  private const val STEP_MS = 400L
  private val handler = Handler(Looper.getMainLooper())
  private val ALL = setOf(ITEM, SCREEN, CALL)

  // The app speaks the language of the phone, so the buttons are known by the roots of words.
  private val VOLUNTEER = Regex("волонт|валанц|volunt|volont|freiwillig|wolont|ochotn", RegexOption.IGNORE_CASE)
  private val SUPPORT = Regex("^(поддержка|підтримка|падтрымка|support|get support|pomoc|wsparcie)(?!\\p{L})", RegexOption.IGNORE_CASE)
  private val END =
    Regex(
      "(?<!\\p{L})(заверш|закінч|законч|скончы|end|hang|zako[nń]cz|roz[lł][aą]cz).{0,12}(вызов|звон|дзвін|розмов|разговор|виклик|выклік|званок|размов|call|up|po[lł][aą]cz|rozm)",
      RegexOption.IGNORE_CASE,
    )

  // What is being done now: the next press of the same key must not start it for the second time.
  private var busyUntil = 0L
  // The app where the person was before the call; empty when the call was started not by Nika.
  private var from = ""

  @JvmStatic fun isAction(value: String?): Boolean = value != null && value in ALL

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    NikaDiag.log("bme", value)
    try {
      if (service.packageManager.getLaunchIntentForPackage(PACKAGE) == null) {
        offerInstall(service)
        return true
      }
      when (value) {
        ITEM -> picture(service, true)
        SCREEN -> picture(service, false)
        CALL -> call(service)
        else -> return false
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("bme", "$value failed: $e")
      busyUntil = 0L
    }
    return true
  }

  private fun say(service: TalkBackService, text: Int) = NikaQuickActions.say(service, service.getString(text))

  // ------------------------------------------------------------------ the pictures

  private fun picture(service: TalkBackService, item: Boolean) {
    val node = if (item) NikaQuickActions.focused(service) else null
    if (item && node == null) {
      say(service, R.string.nika_share_no_item)
      return
    }
    val bounds = node?.let { Rect().also(it::getBoundsInScreen) }
    NikaShot.take(service, node?.windowId ?: -1, service.mainExecutor) { whole, state ->
      if (whole == null) {
        say(service, noPicture(state))
        return@take
      }
      val part = NikaShareShot.crop(whole, bounds)
      if (part == null || !NikaQuickActions.share(service, part, PACKAGE)) say(service, R.string.nika_share_failed)
    }
  }

  /** Why there is no picture, in words for the person. */
  fun noPicture(state: Int): Int =
    when (state) {
      NikaShot.SECURE -> R.string.nika_shot_secure
      NikaShot.CURTAIN -> R.string.nika_shot_curtain
      NikaShot.REFUSED -> R.string.nika_co_cancelled // Nika 846
      else -> R.string.nika_share_failed
    }

  // ------------------------------------------------------------------ the call

  private fun call(service: TalkBackService) {
    val now = SystemClock.uptimeMillis()
    if (now < busyUntil) return
    if (find(service) { END.containsMatchIn(name(it)) } != null) {
      hangUp(service)
      return
    }
    if ((service.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true) {
      say(service, R.string.nika_switch_locked)
      return
    }
    val audio = service.getSystemService(android.media.AudioManager::class.java)
    if (from.isNotEmpty() && audio?.mode == android.media.AudioManager.MODE_IN_COMMUNICATION) {
      // The call goes on, but its window is not on the screen.
      busyUntil = now + 8000L
      launch(service)
      waitFor(service, 12, { end(service) }) { if (it == null) giveUp(service) else hangUp(service) }
      return
    }
    if (SharedPreferencesUtils.getSharedPreferences(service).getBoolean(PREF_ASK, false)) ask(service) else dial(service)
  }

  private fun ask(service: TalkBackService) =
    dialog(service, R.string.nika_bme_ask_now, R.string.nika_bme_call_yes) { handler.postDelayed({ dial(service) }, 300L) }

  private fun offerInstall(service: TalkBackService) =
    dialog(service, R.string.nika_bme_none, R.string.nika_bme_open_store) {
      try {
        service.startActivity(
          Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$PACKAGE")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
      } catch (e: RuntimeException) {
        NikaDiag.log("bme", "no store: $e")
      }
    }

  /** A question with the focus on the first button. */
  private fun dialog(service: TalkBackService, question: Int, yes: Int, action: () -> Unit) {
    val d =
      AlertDialog.Builder(ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert))
        .setTitle(question)
        .setPositiveButton(yes) { _, _ -> action() }
        .setNegativeButton(android.R.string.cancel, null)
        .create()
    d.window?.let { DialogUtils.setWindowTypeToDialog(it) }
    DialogUtils.nikaHide(d.window)
    d.show()
    handler.postDelayed(
      {
        if (d.isShowing) {
          d.getButton(AlertDialog.BUTTON_POSITIVE)?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
      },
      900L,
    )
  }

  private fun launch(service: TalkBackService) {
    service.packageManager.getLaunchIntentForPackage(PACKAGE)?.let { service.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
  }

  private fun dial(service: TalkBackService) {
    busyUntil = SystemClock.uptimeMillis() + 12_000L
    from = service.rootInActiveWindow?.packageName?.toString().orEmpty().ifEmpty { "home" }
    say(service, R.string.nika_bme_calling)
    launch(service)
    waitFor(service, 24, { end(service) ?: button(service) ?: tab(service) }) { node -> press(service, node, true) }
  }

  /** Presses the button of the call; when another page of the app is open, first goes to the page with this button. */
  private fun press(service: TalkBackService, node: AccessibilityNodeInfo?, first: Boolean) {
    if (node == null) {
      giveUp(service)
      return
    }
    if (END.containsMatchIn(name(node))) {
      busyUntil = 0L
      return
    }
    val isButton = VOLUNTEER.containsMatchIn(name(node))
    val ok = NikaQuickActions.press(service, node)
    NikaDiag.log("bme", (if (isButton) "the button of the call" else "the page of the call") + ": \"" + name(node) + "\", pressed: $ok")
    when {
      !ok -> giveUp(service)
      isButton ->
        waitFor(service, 20, { end(service) }) {
          busyUntil = 0L
          NikaDiag.log("bme", "the window of the call: " + (it != null))
          // The phone may ask about the camera for the first time: this question is for the person.
        }
      first -> handler.postDelayed({ waitFor(service, 12, { button(service) }) { press(service, it, false) } }, 500L)
      else -> giveUp(service)
    }
  }

  private fun giveUp(service: TalkBackService) {
    busyUntil = 0L
    val seen = roots(service).flatMap { NikaQuickActions.nodes(it) }.map { name(it) }.filter { it.isNotEmpty() }.distinct().take(20)
    NikaDiag.log("bme", "the button is not found, on the screen: " + seen.joinToString(" | ").take(500))
    say(service, R.string.nika_bme_by_hand)
  }

  /** The button of the end, then the same words in the question of the app, until the call is over. */
  private fun hangUp(service: TalkBackService) {
    val node = end(service)
    if (node == null) {
      giveUp(service)
      return
    }
    busyUntil = SystemClock.uptimeMillis() + 10_000L
    NikaDiag.log("bme", "the end of the call: \"" + name(node) + "\", pressed: " + NikaQuickActions.press(service, node))
    handler.postDelayed({ confirmEnd(service, node, 14, 0) }, STEP_MS)
  }

  private fun confirmEnd(service: TalkBackService, first: AccessibilityNodeInfo, tries: Int, pressed: Int) {
    // The question is a new item: the first button stays under it.
    val question = find(service) { END.containsMatchIn(name(it)) && it != first && it.windowId != first.windowId }
      ?: find(service) { END.containsMatchIn(name(it)) && it != first && it.className?.endsWith("ImageButton") != true }
    val open = end(service) != null
    when {
      question != null && pressed < 3 -> {
        NikaDiag.log("bme", "the question about the end, pressed: " + NikaQuickActions.press(service, question))
        handler.postDelayed({ confirmEnd(service, first, tries - 1, pressed + 1) }, 600L)
      }
      // The window of the call is gone, and the app shows something else.
      !open && roots(service).isNotEmpty() || !open && tries < 8 -> ended(service)
      tries > 0 -> handler.postDelayed({ confirmEnd(service, first, tries - 1, pressed) }, STEP_MS)
      else -> giveUp(service)
    }
  }

  private fun ended(service: TalkBackService) {
    val back = from.isNotEmpty() && from != PACKAGE
    from = ""
    busyUntil = 0L
    say(service, R.string.nika_bme_ended)
    // Back to where the person was before the call.
    if (back) {
      handler.postDelayed(
        { if (roots(service).any { button(it) != null }) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) },
        1300L,
      )
    }
  }

  // ------------------------------------------------------------------ the windows of the app

  private fun name(n: AccessibilityNodeInfo): String = (n.contentDescription ?: n.text ?: "").toString().trim()

  private fun roots(service: TalkBackService): List<AccessibilityNodeInfo> =
    service.windows.mapNotNull { it.root }.filter { it.packageName == PACKAGE }

  private fun find(service: TalkBackService, wanted: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
    roots(service).firstNotNullOfOrNull { root -> NikaQuickActions.nodes(root).firstOrNull(wanted) }

  private fun end(service: TalkBackService): AccessibilityNodeInfo? = find(service) { END.containsMatchIn(name(it)) }

  private fun button(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    val all = NikaQuickActions.nodes(root).filter { VOLUNTEER.containsMatchIn(name(it)) && name(it).length < 60 }
    return all.firstOrNull { it.className?.endsWith("Button") == true && it.isEnabled }
  }

  private fun button(service: TalkBackService): AccessibilityNodeInfo? = roots(service).firstNotNullOfOrNull { button(it) }

  private fun tab(service: TalkBackService): AccessibilityNodeInfo? = find(service) { SUPPORT.containsMatchIn(name(it)) && !it.isSelected }

  private fun waitFor(
    service: TalkBackService,
    tries: Int,
    look: () -> AccessibilityNodeInfo?,
    done: (AccessibilityNodeInfo?) -> Unit,
  ) {
    val node =
      try {
        look()
      } catch (e: RuntimeException) {
        null
      }
    if (node != null || tries <= 0) done(node) else handler.postDelayed({ waitFor(service, tries - 1, look, done) }, STEP_MS)
  }
}
