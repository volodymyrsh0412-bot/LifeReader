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

import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.actor.ImageCaptioner
import com.google.android.accessibility.talkback.actor.gemini.GeminiConfiguration
import com.google.android.accessibility.talkback.watch.NikaWatch
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.widget.DialogUtils

/**
 * Nika 844: two actions, "Describe the picture" and "Describe the screen", and one setting that says how: fast by voice, in
 * detail in a window, with Be My Eyes, or ask each time. The older actions for each of these ways still work where the
 * person has put them on a gesture or a key, but they are not in the lists any more.
 */
object NikaDescribe {
  const val PREF = "nika_describe_how"
  const val FAST = "fast"
  const val DETAILED = "detailed"
  const val EYES = "bme"
  const val ASK = "ask"

  private val handler = Handler(Looper.getMainLooper())
  private var dialog: AlertDialog? = null

  @JvmStatic fun isAction(value: String?): Boolean = value == NikaOcr.PICTURE || value == NikaOcr.DESCRIBE

  /** True for the older actions and for the spare ones of Nika AI (846): they are shown only where they are chosen already. */
  @JvmStatic
  fun isOld(value: String?): Boolean =
    value == NikaBeMyEyes.ITEM || value == NikaBeMyEyes.SCREEN || value == "DESCRIBE_IMAGE" || value == "SCREEN_OVERVIEW" ||
      com.google.android.accessibility.talkback.macros.NikaScriptCmds.isSpare(value)

  @JvmStatic
  fun how(context: Context): String =
    SharedPreferencesUtils.getSharedPreferences(context).getString(PREF, FAST).let { if (it == DETAILED || it == EYES || it == ASK) it else FAST }

  @JvmStatic
  fun setHow(context: Context, value: String) = SharedPreferencesUtils.getSharedPreferences(context).edit().putString(PREF, value).apply()

  private fun hasEyes(context: Context): Boolean = context.packageManager.getLaunchIntentForPackage(NikaBeMyEyes.PACKAGE) != null

  /** The ways that this phone has; "ask each time" is not among them. */
  private fun ways(context: Context): List<String> =
    listOfNotNull(FAST, DETAILED.takeIf { ImageCaptioner.supportsImageCaption(context) }, EYES.takeIf { hasEyes(context) })

  /** The rows of the setting. */
  @JvmStatic fun choices(context: Context): List<String> = ways(context) + ASK

  @JvmStatic
  fun nameOf(context: Context, way: String): String =
    context.getString(
      when (way) {
        DETAILED -> R.string.nika_dh_detailed
        EYES -> R.string.nika_bme_title
        ASK -> R.string.nika_dh_ask
        else -> R.string.nika_dh_fast
      }
    )

  /** The name for the row of the settings: when the chosen way has gone from the phone, the one that works. */
  @JvmStatic fun currentName(context: Context): String = nameOf(context, how(context).takeIf { it in choices(context) } ?: FAST)

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    if (NikaWatch.isWatch()) return NikaOcr.perform(service, value)
    val item = value == NikaOcr.PICTURE
    val chosen = how(service)
    val ways = ways(service)
    if (chosen == ASK && ways.size > 1) {
      ask(service, value, ways, if (item) NikaQuickActions.focused(service) else null)
      return true
    }
    return run(service, value, if (chosen in ways) chosen else FAST)
  }

  private fun run(service: TalkBackService, value: String, way: String): Boolean {
    val item = value == NikaOcr.PICTURE
    // The window with details is not made for a hidden screen, and the overview does not know all the languages.
    val possible = !DialogUtils.nikaCurtain && (item || GeminiConfiguration.screenOverviewEnabled(service))
    NikaDiag.log("describe", "$value, way=$way, the screen is hidden=" + DialogUtils.nikaCurtain)
    return when {
      way == EYES -> NikaBeMyEyes.perform(service, if (item) NikaBeMyEyes.ITEM else NikaBeMyEyes.SCREEN)
      way == DETAILED && possible -> {
        service.performNikaKeyAction(service.getString(if (item) R.string.shortcut_value_describe_image else R.string.shortcut_value_screen_overview))
        true
      }
      else -> NikaOcr.perform(service, value)
    }
  }

  private fun ask(service: TalkBackService, value: String, ways: List<String>, focus: AccessibilityNodeInfo?) {
    try {
      dialog?.dismiss()
      val d =
        AlertDialog.Builder(ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert))
          .setTitle(R.string.nika_dh_title)
          .setItems(ways.map { nameOf(service, it) }.toTypedArray()) { _, which -> later(service, value, ways[which], focus, 6) }
          .setNegativeButton(android.R.string.cancel, null)
          .create()
      dialog = d
      d.setOnDismissListener { if (dialog === d) dialog = null }
      d.window?.let { DialogUtils.setWindowTypeToDialog(it) }
      DialogUtils.nikaHide(d.window)
      d.show()
    } catch (e: RuntimeException) {
      NikaDiag.log("describe", "the question was not shown: $e")
      run(service, value, FAST)
    }
  }

  /** The list closes first, so that it is not in the picture; then the focus is on the same item as before. */
  private fun later(service: TalkBackService, value: String, way: String, focus: AccessibilityNodeInfo?, tries: Int) {
    handler.postDelayed(
      {
        val now = if (focus == null) null else NikaQuickActions.focused(service)
        if (focus == null || focus == now) {
          run(service, value, way)
        } else if (tries > 0) {
          if (focus.refresh()) focus.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
          later(service, value, way, focus, tries - 1)
        } else {
          // The item has gone: what is in focus now would be another picture.
          NikaDiag.log("describe", "the item is not on the screen any more")
          NikaQuickActions.say(service, service.getString(if (now == null) R.string.nika_ocr_nothing else R.string.nika_dh_gone))
        }
      },
      if (tries == 6) 500L else 250L,
    )
  }
}
