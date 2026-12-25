/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.preference.base

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.preference.Preference
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.clock.NikaClockActions
import com.google.android.accessibility.talkback.macros.NikaMacroActions
import com.google.android.accessibility.talkback.macros.NikaMacros
import com.google.android.accessibility.talkback.macros.NikaMediaActions
import com.google.android.accessibility.talkback.macros.NikaVoiceCmds
import com.google.android.accessibility.talkback.permission.PermissionUtils
import com.google.android.accessibility.talkback.watch.NikaWatch
import com.google.android.accessibility.talkback.watch.NikaWatchLicense
import com.google.android.accessibility.utils.SharedPreferencesUtils

/** Nika 835: the page "Nika on a watch": the key, the action of the button and the ready voice commands. */
class NikaWatchFragment : NikaKeysBaseFragment(R.xml.nika_list_preferences) {
  override val collapseSections: Boolean = false

  override fun getTitle(): CharSequence = getText(R.string.nika_wa_title)

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    rebuild()
  }

  override fun onResume() {
    super.onResume()
    rebuild()
    val ctx = context?.applicationContext ?: return
    if (NikaWatchLicense.pending(ctx) || !NikaWatchLicense.trialKnown(ctx)) check(false)
  }

  private fun rebuild() {
    val ctx = context ?: return
    val screen = preferenceScreen ?: return
    screen.removeAll()
    row(NikaWatchLicense.status(ctx), getString(R.string.nika_wa_note)) { check(true) }
    row(getString(R.string.nika_wa_code), NikaWatchLicense.code(ctx)) {
      ctx.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("nika", NikaWatchLicense.code(ctx)))
      toast(getString(R.string.nika_wa_code_copied))
    }
    if (NikaWatchLicense.pending(ctx)) {
      row(getString(R.string.nika_wa_ask_sent), getString(R.string.nika_wa_ask_sent_note)) { check(true) }
    } else {
      row(getString(R.string.nika_wa_ask), getString(R.string.nika_wa_ask_note)) { askTerm() }
    }
    row(getString(R.string.nika_wa_enter), null) { enterKey() }
    row(getString(R.string.nika_wa_button), actionName(NikaWatch.buttonAction(ctx))) { chooseButton() }
    row(getString(R.string.nika_wa_button_how), getString(R.string.nika_wa_button_how_text)) {}
    row(getString(R.string.nika_wa_say), getString(R.string.nika_wa_say_text)) {}
    row(getString(R.string.nika_wa_allow), getString(R.string.nika_wa_allow_note)) {
      PermissionUtils.requestPermissions(
        requireContext(),
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.ANSWER_PHONE_CALLS,
      )
    }
    row(getString(R.string.nika_wa_restore), null) {
      NikaWatch.restoreCommands(requireContext())
      toast(getString(R.string.nika_wa_restored))
    }
  }

  private fun row(title: String, summary: String?, click: () -> Unit) {
    val screen = preferenceScreen ?: return
    val p = Preference(screen.context)
    p.title = title
    p.summary = summary
    p.isPersistent = false
    p.setOnPreferenceClickListener {
      click()
      true
    }
    screen.addPreference(p)
  }

  private fun toast(text: String) {
    context?.let { Toast.makeText(it, text, Toast.LENGTH_LONG).show() }
  }

  /** The network is never used on the main thread. [show] says the result; without it the page is only refreshed. */
  private fun background(work: (android.content.Context) -> String?, show: Boolean) {
    val ctx = context?.applicationContext ?: return
    Thread {
        val text =
          try {
            work(ctx)
          } catch (e: RuntimeException) {
            e.toString()
          }
        activity?.runOnUiThread {
          if (!isAdded) return@runOnUiThread
          if (show && !text.isNullOrEmpty()) toast(text)
          rebuild()
        }
      }
      .start()
  }

  private fun check(show: Boolean) {
    background(
      { ctx ->
        if (!NikaWatchLicense.trialKnown(ctx) && !NikaWatchLicense.hasKey(ctx)) NikaWatchLicense.trial(ctx)
        // The answer to a request is said aloud by NikaWatch.
        val answer = if (NikaWatchLicense.pending(ctx)) NikaWatch.poll(ctx) else ""
        if (answer.isEmpty()) NikaWatchLicense.status(ctx) else ""
      },
      show,
    )
  }

  private fun askTerm() {
    val act = activity ?: return
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_wa_term)
      .setItems(NikaWatchLicense.TERM_NAMES.map { getString(it) }.toTypedArray()) { _, which ->
        val term = NikaWatchLicense.TERM_IDS[which]
        background(
          { ctx ->
            // The name is not typed on the small screen: the developer sees the model and the code.
            NikaWatchLicense.ask(ctx, "Годинник " + android.os.Build.MODEL, "", term)
              ?: ctx.getString(R.string.nika_wa_ask_sent)
          },
          true,
        )
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  private fun enterKey() {
    val act = activity ?: return
    val edit = EditText(act)
    edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_wa_enter)
      .setView(edit)
      .setPositiveButton(android.R.string.ok) { _, _ ->
        toast(NikaWatchLicense.enter(act, edit.text.toString()) ?: getString(R.string.nika_wa_got_key))
        rebuild()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  private fun actionName(value: String): String {
    val ctx = context ?: return ""
    if (value == NikaVoiceCmds.ACTION_LISTEN) return getString(R.string.nika_act_vc_listen)
    return NikaMacroActions.label(ctx, value) ?: NikaClockActions.label(ctx, value) ?: value
  }

  private fun chooseButton() {
    val act = activity ?: return
    val values = ArrayList<String>()
    values.add(NikaVoiceCmds.ACTION_LISTEN)
    for (a in NikaMediaActions.ACTIONS) values.add(a.value)
    values.add("nika_clock_say")
    for (c in NikaMacroActions.CALLS) values.add(c.value)
    for (m in NikaMacros.load(act)) values.add(NikaMacroActions.actionOf(m.id))
    AlertDialog.Builder(act)
      .setTitle(R.string.nika_wa_button)
      .setItems(values.map { actionName(it) }.toTypedArray()) { _, which ->
        SharedPreferencesUtils.getSharedPreferences(act).edit().putString(NikaWatch.PREF_BUTTON, values[which]).apply()
        rebuild()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }
}
