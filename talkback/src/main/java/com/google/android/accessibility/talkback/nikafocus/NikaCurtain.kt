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
import android.widget.CheckBox
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.actor.DimScreenActor
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.screencapture.NikaShot
import com.google.android.accessibility.utils.widget.DialogUtils
import java.util.function.IntConsumer

/**
 * Nika 846: some phones cannot photograph what is under the hidden screen. The screen is opened for the moment of the
 * picture and hidden again: after a question, always, or never, as the person has chosen.
 */
class NikaCurtain(private val service: TalkBackService, private val screen: DimScreenActor) : NikaShot.Opener {
  companion object {
    const val PREF = "nika_shot_open"
    const val ASK = "ask"
    const val ALWAYS = "always"
    const val NEVER = "never"
    /** The rows of the setting. */
    @JvmField val CHOICES = listOf(ASK, ALWAYS, NEVER)

    @JvmStatic
    fun how(context: Context): String =
      SharedPreferencesUtils.getSharedPreferences(context).getString(PREF, ASK).let { if (it in CHOICES) it!! else ASK }

    @JvmStatic
    fun setHow(context: Context, value: String) = SharedPreferencesUtils.getSharedPreferences(context).edit().putString(PREF, value).apply()

    @JvmStatic
    fun nameOf(context: Context, value: String): String =
      context.getString(
        when (value) {
          ALWAYS -> R.string.nika_co_always
          NEVER -> R.string.nika_co_never
          else -> R.string.nika_co_ask
        }
      )
  }

  private val handler = Handler(Looper.getMainLooper())
  private var dialog: AlertDialog? = null

  override fun open(ready: Runnable, refused: IntConsumer) {
    // The person may have shown the screen in the meantime.
    if (!DialogUtils.nikaCurtain) {
      ready.run()
      return
    }
    when (how(service)) {
      ALWAYS -> start(ready, refused)
      NEVER -> refused.accept(NikaShot.CURTAIN)
      else -> ask(ready, refused)
    }
  }

  override fun close() = screen.nikaCloseCurtain()

  private fun start(ready: Runnable, refused: IntConsumer) {
    val ok =
      try {
        !DialogUtils.nikaCurtain || screen.nikaOpenCurtain()
      } catch (e: RuntimeException) {
        NikaDiag.log("shot", "the hidden screen did not open: $e")
        false
      }
    if (!ok) {
      refused.accept(NikaShot.CURTAIN)
      return
    }
    NikaDiag.log("shot", "the hidden screen is open for a picture")
    // The screen is drawn again without the black window.
    handler.postDelayed(ready, 350L)
  }

  private fun ask(ready: Runnable, refused: IntConsumer) {
    try {
      dialog?.dismiss()
      val context = ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)
      val always = CheckBox(context)
      always.setText(R.string.nika_co_remember)
      var agreed = false
      val d =
        AlertDialog.Builder(context)
          .setTitle(R.string.nika_co_question)
          .setView(always)
          .setPositiveButton(R.string.nika_co_open) { _, _ ->
            agreed = true
            if (always.isChecked) setHow(service, ALWAYS)
          }
          .setNegativeButton(android.R.string.cancel, null)
          .create()
      dialog = d
      d.setOnDismissListener {
        if (dialog === d) dialog = null
        NikaDiag.log("shot", "may the hidden screen be opened: $agreed")
        // The question goes first, so that it is not in the picture.
        if (agreed) handler.postDelayed({ start(ready, refused) }, 300L) else refused.accept(NikaShot.REFUSED)
      }
      d.window?.let { DialogUtils.setWindowTypeToDialog(it) }
      DialogUtils.nikaHide(d.window)
      d.show()
    } catch (e: RuntimeException) {
      NikaDiag.log("shot", "the question was not shown: $e")
      dialog = null
      refused.accept(NikaShot.CURTAIN)
    }
  }
}
