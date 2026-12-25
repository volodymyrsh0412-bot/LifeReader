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

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.SwitchPreferenceCompat
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.ask.NikaAiKeys
import com.google.android.accessibility.talkback.ask.NikaKeys
import com.google.android.accessibility.talkback.preference.TalkBackPreferencesActivity.TalkBackSubSettings
import com.google.android.accessibility.utils.preference.PreferencesActivity.FRAGMENT_ARGS
import com.google.android.accessibility.utils.preference.PreferencesActivity.FRAGMENT_NAME

/** Nika 843: "AI keys": the list of the services, or (with the argument) one service: its keys and what it is used for. */
class NikaAiKeysFragment : NikaKeysBaseFragment(R.xml.nika_list_preferences) {
  override val collapseSections: Boolean = false

  private val service: NikaAiKeys.Service?
    get() = arguments?.getString(ARG_SERVICE)?.let { NikaAiKeys.service(it) }

  override fun getTitle(): CharSequence =
    context?.let { ctx -> service?.let { nameOf(ctx, it) } ?: ctx.getString(R.string.nika_ak_title) }.orEmpty()

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    rebuild()
  }

  override fun onResume() {
    super.onResume()
    rebuild()
  }

  private fun rebuild() {
    val ctx = context ?: return
    val group: PreferenceGroup = preferenceScreen ?: return
    group.removeAll()
    val s = service
    if (s == null) services(ctx, group) else page(ctx, group, s)
  }

  // ------------------------------------------------------------------ the list

  private fun services(ctx: Context, group: PreferenceGroup) {
    note(group, getString(R.string.nika_ak_note))
    for (s in NikaAiKeys.SERVICES) {
      val uses = NikaAiKeys.USES.filter { it in s.uses && NikaAiKeys.isMarked(ctx, s.id, it) }.joinToString(", ") { useName(ctx, it) }
      val text =
        when {
          !NikaAiKeys.hasKey(ctx, s.id) -> getString(R.string.nika_ak_none)
          uses.isEmpty() -> keysText(ctx, s) + ". " + getString(R.string.nika_ak_unused)
          else -> keysText(ctx, s) + ". " + getString(R.string.nika_ak_for, uses)
        }
      row(group, nameOf(ctx, s), text) { open(ctx, s.id) }
    }
    val ordered = NikaAiKeys.USES.filter { it != NikaAiKeys.TALK && NikaAiKeys.order(ctx, it).isNotEmpty() }
    if (ordered.isEmpty()) return
    heading(group, getString(R.string.nika_ak_order))
    for (u in ordered) row(group, useName(ctx, u), useSummary(ctx, u)) { chooseFirst(u) }
  }

  private fun chooseFirst(use: String) {
    val act = activity ?: return
    val list = NikaAiKeys.order(act, use)
    if (list.size < 2) {
      Toast.makeText(act, R.string.nika_ak_only_one, Toast.LENGTH_LONG).show()
      return
    }
    AlertDialog.Builder(act)
      .setTitle(getString(R.string.nika_ak_first, useName(act, use)))
      .setSingleChoiceItems(list.map { nameOf(act, it) }.toTypedArray(), 0) { d, which ->
        NikaAiKeys.makeFirst(act, use, list[which])
        d.dismiss()
        rebuild()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  // ------------------------------------------------------------------ one service

  private fun page(ctx: Context, group: PreferenceGroup, s: NikaAiKeys.Service) {
    if (s.id == "custom") {
      val base = NikaAiKeys.prefs(ctx).getString(NikaAiKeys.CUSTOM_BASE, null).orEmpty()
      row(group, getString(R.string.nika_tr_custom_base_title), base.ifEmpty { getString(R.string.nika_ak_empty) }) {
        ask(getString(R.string.nika_tr_custom_base_title), null, base) { NikaAiKeys.setExtra(ctx, s.id, NikaAiKeys.CUSTOM_BASE, it) }
      }
    }
    if (s.id == "vivo") {
      for ((name, title) in listOf(NikaAiKeys.VIVO_USER to R.string.nika_tr_nvdacn_user_title, NikaAiKeys.VIVO_PASS to R.string.nika_tr_nvdacn_pass_title)) {
        val now = NikaAiKeys.prefs(ctx).getString(name, null).orEmpty()
        row(group, getString(title), getString(if (now.isEmpty()) R.string.nika_ak_empty else R.string.nika_ak_set)) {
          ask(getString(title), null, now) { NikaAiKeys.setExtra(ctx, s.id, name, it) }
        }
      }
    } else {
      val raw = NikaAiKeys.raw(ctx, s.id)
      row(group, getString(R.string.nika_ak_keys), keysText(ctx, s)) {
        ask(getString(R.string.nika_ak_keys), getString(R.string.nika_ak_several), raw) { NikaAiKeys.setKeys(ctx, s.id, it) }
      }
      if (NikaKeys.count(raw) > 0) checkRow(group, s)
    }
    if (s.keyUrl.isNotEmpty()) {
      row(group, getString(R.string.nika_ak_get), s.keyUrl.removePrefix("https://")) {
        try {
          startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.keyUrl)))
        } catch (e: RuntimeException) {
          Toast.makeText(ctx, R.string.nika_ka_cannot_open, Toast.LENGTH_LONG).show()
        }
      }
    }
    heading(group, getString(R.string.nika_ak_uses))
    for (u in NikaAiKeys.USES.filter { it in s.uses }) {
      val sw = SwitchPreferenceCompat(group.context)
      sw.isPersistent = false
      sw.isIconSpaceReserved = false
      sw.title = useName(ctx, u)
      sw.isChecked = NikaAiKeys.isMarked(ctx, s.id, u)
      sw.setOnPreferenceChangeListener { _, value ->
        NikaAiKeys.mark(ctx, s.id, u, value as Boolean)
        true
      }
      group.addPreference(sw)
    }
  }

  private fun checkRow(group: PreferenceGroup, s: NikaAiKeys.Service) {
    val p = Preference(group.context)
    p.title = getString(R.string.nika_ak_check)
    p.summary = getString(R.string.nika_ak_check_note)
    p.isPersistent = false
    p.isIconSpaceReserved = false
    p.setOnPreferenceClickListener {
      val app = requireContext().applicationContext
      Toast.makeText(app, R.string.nika_ak_checking, Toast.LENGTH_SHORT).show()
      Thread {
          val r = NikaAiKeys.check(app, s.id)
          view?.post {
            val act = activity
            if (act != null && isAdded) {
              val lines = arrayListOf(getString(R.string.nika_ask_keys_some, r.good + r.limited, r.all))
              if (r.limited > 0) lines.add(getString(R.string.nika_ak_limited, r.limited))
              if (r.bad > 0) lines.add(getString(R.string.nika_ak_bad, r.bad))
              if (r.unknown > 0) lines.add(getString(R.string.nika_ak_unknown, r.unknown))
              AlertDialog.Builder(act)
                .setTitle(nameOf(act, s))
                .setMessage(lines.joinToString("\n"))
                .setPositiveButton(android.R.string.ok, null)
                .show()
            }
          }
        }
        .start()
      true
    }
    group.addPreference(p)
  }

  private fun ask(title: String, message: String?, current: String, save: (String) -> Unit) {
    val act = activity ?: return
    val field = EditText(act)
    // The keyboard does not learn the key, but the key can be read back after it is pasted.
    field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    field.setText(current)
    if (message != null) field.hint = message
    AlertDialog.Builder(act)
      .setTitle(title)
      .setMessage(message)
      .setView(field)
      .setPositiveButton(android.R.string.ok) { _, _ ->
        save(field.text.toString())
        rebuild()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  // ------------------------------------------------------------------ rows

  private fun keysText(ctx: Context, s: NikaAiKeys.Service): String =
    if (s.id == "vivo") getString(R.string.nika_ak_set)
    else NikaKeys.count(NikaAiKeys.raw(ctx, s.id)).let { if (it == 0) getString(R.string.nika_ak_none) else getString(R.string.nika_gpt_keys_count, it) }

  private fun note(group: PreferenceGroup, text: String) {
    val p = Preference(group.context)
    p.title = text
    p.isPersistent = false
    p.isSelectable = false
    p.isIconSpaceReserved = false
    group.addPreference(p)
  }

  private fun heading(group: PreferenceGroup, text: String) {
    val h = NikaHeadingPreference(group.context)
    h.title = text
    h.isSelectable = false
    h.isPersistent = false
    group.addPreference(h)
  }

  private fun row(group: PreferenceGroup, title: String, summary: String, click: () -> Unit) {
    val p = Preference(group.context)
    p.title = title
    p.summary = summary
    p.isPersistent = false
    p.isIconSpaceReserved = false
    p.setOnPreferenceClickListener {
      click()
      true
    }
    group.addPreference(p)
  }

  companion object {
    private const val ARG_SERVICE = "service"

    /** Opens the list, or the page of one service. */
    @JvmStatic
    @JvmOverloads
    fun open(context: Context, service: String? = null) {
      val intent = Intent(context, TalkBackSubSettings::class.java)
      intent.putExtra(FRAGMENT_NAME, NikaAiKeysFragment::class.java.name)
      val args = Bundle()
      if (service != null) args.putString(ARG_SERVICE, service)
      intent.putExtra(FRAGMENT_ARGS, args)
      context.startActivity(intent)
    }

    fun nameOf(context: Context, service: NikaAiKeys.Service): String =
      when (service.id) {
        "grok" -> context.getString(R.string.nika_ak_grok)
        "custom" -> context.getString(R.string.nika_ak_custom)
        else -> service.name
      }

    private fun nameOf(context: Context, id: String): String = NikaAiKeys.service(id)?.let { nameOf(context, it) } ?: id

    fun useName(context: Context, use: String): String =
      context.getString(
        when (use) {
          NikaAiKeys.VISION -> R.string.nika_ak_use_vision
          NikaAiKeys.TRANSLATE -> R.string.nika_ak_use_translate
          NikaAiKeys.SMART -> R.string.nika_ak_use_smart
          NikaAiKeys.COMMANDS -> R.string.nika_ak_use_commands
          NikaAiKeys.SCRIPTS -> R.string.nika_ak_use_scripts
          else -> R.string.nika_ak_use_talk
        }
      )

    /** The services of a use in their order, for a row of the settings. */
    fun useSummary(context: Context, use: String): String =
      NikaAiKeys.order(context, use).joinToString(", ") { nameOf(context, it) }.ifEmpty { context.getString(R.string.nika_ak_nobody) }
  }
}
