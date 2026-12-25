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
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import org.json.JSONArray

/**
 * Nika 839: the lists "Emoji" and "Signs" of Nika itself: they do not depend on the keyboard. The usual way is a list;
 * in the automatic way Nika says the names one after another and a double tap anywhere takes the one that was said.
 */
object NikaSignPicker {
  private const val PREF_AUTO = "nika_sign_auto"
  private const val PREF_PAUSE = "nika_sign_pause"
  private const val RECENT = 10
  private const val FOUND = 60
  private const val LATE_MS = 800L

  /** A row: a sign that is typed, or something that opens. */
  private class Row(val name: String, val sign: String?, val open: (() -> Unit)?)

  private val handler = Handler(Looper.getMainLooper())
  private var field: AccessibilityNodeInfo? = null
  private var dialog: Dialog? = null

  private fun prefs(service: TalkBackService) = SharedPreferencesUtils.getSharedPreferences(service)

  fun open(service: TalkBackService, emoji: Boolean) {
    if (dialog?.isShowing == true) {
      dialog?.dismiss()
      return
    }
    field = NikaQuickActions.field(service)
    if (field == null) {
      NikaQuickActions.say(service, service.getString(R.string.nika_dict_nofield))
      return
    }
    Thread {
        val sections =
          try {
            if (emoji) NikaSigns.emoji(service) else NikaSigns.signs(service)
          } catch (e: Exception) {
            NikaDiag.log("quick", "the list was not read: $e")
            emptyList()
          }
        handler.post { if (sections.isNotEmpty()) root(service, emoji, sections) }
      }
      .start()
  }

  // ------------------------------------------------------------ the rows

  private fun recentKey(emoji: Boolean) = if (emoji) "nika_sign_recent_emoji" else "nika_sign_recent_signs"

  private fun recent(service: TalkBackService, emoji: Boolean): List<String> =
    try {
      val a = JSONArray(prefs(service).getString(recentKey(emoji), "[]"))
      (0 until a.length()).map { a.getString(it) }
    } catch (e: org.json.JSONException) {
      emptyList()
    }

  private fun remember(service: TalkBackService, emoji: Boolean, sign: String) {
    val list = (listOf(sign) + recent(service, emoji).filter { it != sign }).take(RECENT)
    prefs(service).edit().putString(recentKey(emoji), JSONArray(list).toString()).apply()
  }

  private fun title(service: TalkBackService, emoji: Boolean) =
    service.getString(if (emoji) R.string.nika_act_kb_emoji else R.string.nika_act_kb_symbols)

  private fun root(service: TalkBackService, emoji: Boolean, sections: List<NikaSigns.Section>) {
    val auto = prefs(service).getBoolean(PREF_AUTO, false)
    val again = { root(service, emoji, sections) }
    val names = HashMap<String, String>()
    for (s in sections) for (i in s.items) names[i.text] = i.name
    val rows = ArrayList<Row>()
    for (r in recent(service, emoji)) names[r]?.let { rows.add(Row(it, r, null)) }
    if (!auto) rows.add(Row(service.getString(R.string.nika_sg_search), null) { search(service, emoji, sections, again) })
    for (s in sections) {
      val items = s.items.map { Row(it.name, it.text, null) }
      rows.add(Row(s.title, null) { show(service, emoji, s.title, items, again) })
    }
    rows.add(
      Row(service.getString(if (auto) R.string.nika_sg_to_list else R.string.nika_sg_to_auto), null) {
        prefs(service).edit().putBoolean(PREF_AUTO, !auto).apply()
        again()
      }
    )
    if (auto) {
      val pause = pauseOf(service)
      rows.add(
        Row(service.getString(R.string.nika_sg_pause, pause), null) {
          prefs(service).edit().putInt(PREF_PAUSE, if (pause >= 5) 1 else pause + 1).apply()
          again()
        }
      )
    }
    show(service, emoji, title(service, emoji), rows, null)
  }

  private fun pauseOf(service: TalkBackService) = prefs(service).getInt(PREF_PAUSE, 2).coerceIn(1, 5)

  private fun show(service: TalkBackService, emoji: Boolean, title: String, rows: List<Row>, back: (() -> Unit)?) {
    try {
      if (prefs(service).getBoolean(PREF_AUTO, false)) Auto(service, emoji, title, rows).start()
      else list(service, emoji, title, rows, back)
    } catch (e: RuntimeException) {
      NikaDiag.log("quick", "the list was not shown: $e")
    }
  }

  // ------------------------------------------------------------ typing

  /** Puts the sign into the field where the list was opened. */
  private fun type(service: TalkBackService, emoji: Boolean, row: Row) {
    val sign = row.sign ?: return
    val node = field
    node?.refresh()
    val target = if (node != null && node.isEditable) node else NikaQuickActions.field(service)
    val ok = target != null && NikaQuickActions.insertText(target, sign)
    NikaDiag.log("quick", "a sign from the list: $ok")
    if (ok) remember(service, emoji, sign)
    NikaQuickActions.say(
      service,
      if (ok) service.getString(R.string.nika_sg_typed, row.name) else service.getString(R.string.nika_sg_not_typed),
    )
  }

  /** The window closes first; then the field is on the screen again. */
  private fun closeAndType(service: TalkBackService, emoji: Boolean, row: Row) {
    dialog?.dismiss()
    handler.postDelayed({ type(service, emoji, row) }, 500L)
  }

  // ------------------------------------------------------------ the usual list

  private fun themed(service: TalkBackService) =
    ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)

  private fun list(service: TalkBackService, emoji: Boolean, title: String, rows: List<Row>, back: (() -> Unit)?) {
    val context = themed(service)
    val adapter =
      object : ArrayAdapter<Row>(context, android.R.layout.simple_list_item_1, rows) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
          val view = super.getView(position, convertView, parent) as TextView
          val row = rows[position]
          view.text = if (row.sign == null) row.name else row.sign + "   " + row.name
          // Only the name is read, or the emoji would be said twice.
          view.contentDescription = row.name
          return view
        }
      }
    val d =
      AlertDialog.Builder(context)
        .setTitle(title)
        .setAdapter(adapter) { _, which ->
          val row = rows[which]
          if (row.sign != null) closeAndType(service, emoji, row) else handler.postDelayed({ row.open?.invoke() }, 300L)
        }
        .setNegativeButton(if (back == null) android.R.string.cancel else R.string.nika_mm_back) { _, _ ->
          if (back != null) handler.postDelayed({ back() }, 300L)
        }
        .create()
    // A long press types the sign and leaves the list open.
    d.listView.setOnItemLongClickListener { _, _, which, _ ->
      val row = rows[which]
      if (row.sign == null) false
      else {
        type(service, emoji, row)
        true
      }
    }
    present(d)
  }

  private fun present(d: Dialog) {
    dialog = d
    d.window?.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
    d.show()
  }

  private fun search(service: TalkBackService, emoji: Boolean, sections: List<NikaSigns.Section>, back: () -> Unit) {
    val context = themed(service)
    val edit = EditText(context)
    edit.inputType = InputType.TYPE_CLASS_TEXT
    edit.hint = service.getString(R.string.nika_sg_search_hint)
    val d =
      AlertDialog.Builder(context)
        .setTitle(R.string.nika_sg_search)
        .setView(edit)
        .setPositiveButton(android.R.string.ok) { _, _ ->
          val said = edit.text.toString().trim()
          val found = find(sections, said)
          handler.postDelayed(
            {
              if (found.isEmpty()) {
                NikaQuickActions.say(service, service.getString(R.string.nika_sg_nothing, said))
                handler.postDelayed({ back() }, 1500L)
              } else {
                show(service, emoji, said, found.map { Row(it.name, it.text, null) }, back)
              }
            },
            300L,
          )
        }
        .setNegativeButton(R.string.nika_mm_back) { _, _ -> handler.postDelayed({ back() }, 300L) }
        .create()
    present(d)
    edit.requestFocus()
  }

  internal fun find(sections: List<NikaSigns.Section>, said: String): List<NikaSigns.Sign> {
    val words = said.lowercase().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return sections.flatMap { it.items }
      .filter { s -> s.text == said || words.all { s.name.lowercase().contains(it) } }
      .sortedBy { it.name.length }
      .take(FOUND)
  }

  // ------------------------------------------------------------ the automatic way

  /** Says the rows one after another. A double tap takes the row, a swipe goes to the next or the previous one by hand. */
  private class Auto(val service: TalkBackService, val emoji: Boolean, val title: String, val rows: List<Row>) {
    private var at = -1
    private var saidAt = 0L
    private var before = -1
    private var rounds = 0
    private var byHand = false
    private val next = Runnable { step(1) }
    private lateinit var window: Dialog
    private lateinit var main: View

    fun start() {
      val context = themed(service)
      val box = LinearLayout(context)
      box.orientation = LinearLayout.VERTICAL
      main = area(context, title) { take() }
      // Nika moves the focus here on a swipe; the focus does not come, the row changes instead.
      val previous = area(context, service.getString(R.string.nika_sg_previous)) { hand(-1) }
      val following = area(context, service.getString(R.string.nika_sg_next)) { hand(1) }
      previous.accessibilityDelegate = steal { hand(-1) }
      following.accessibilityDelegate = steal { hand(1) }
      box.addView(previous, LinearLayout.LayoutParams(-1, 0, 1f))
      box.addView(main, LinearLayout.LayoutParams(-1, 0, 20f))
      box.addView(following, LinearLayout.LayoutParams(-1, 0, 1f))
      window = Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
      window.setContentView(box)
      window.setTitle(title)
      window.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
      window.setOnDismissListener { handler.removeCallbacks(next) }
      present(window)
      window.window?.setLayout(-1, -1)
      handler.postDelayed({ focus() }, 500L)
      handler.postDelayed(next, 1500L)
    }

    private fun area(context: android.content.Context, text: String, click: () -> Unit): View {
      val view = TextView(context)
      view.text = text
      view.setTextColor(Color.WHITE)
      view.textSize = 28f
      view.gravity = android.view.Gravity.CENTER
      view.isFocusable = true
      view.setOnClickListener { click() }
      return view
    }

    private fun steal(run: () -> Unit) =
      object : View.AccessibilityDelegate() {
        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
          if (action != AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) return super.performAccessibilityAction(host, action, args)
          run()
          return true
        }
      }

    private fun focus() {
      if (window.isShowing) main.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
    }

    private fun hand(d: Int) {
      byHand = true
      step(d)
    }

    private fun step(d: Int) {
      handler.removeCallbacks(next)
      if (!window.isShowing || rows.isEmpty()) return
      before = at
      at += d
      if (at >= rows.size) {
        at = 0
        rounds++
        if (rounds >= 2 && !byHand) {
          window.dismiss()
          NikaQuickActions.say(service, service.getString(R.string.nika_sg_closed))
          return
        }
      }
      if (at < 0) at = rows.size - 1
      val row = rows[at]
      (main as TextView).text = if (row.sign == null) row.name else row.sign + "\n" + row.name
      main.contentDescription = title
      saidAt = SystemClock.uptimeMillis()
      NikaQuickActions.say(service, row.name)
      if (!byHand) handler.postDelayed({ waitForSpeech(at) }, 400L)
    }

    /** The pause is counted after the name is said, so a long name is not cut. */
    private fun waitForSpeech(row: Int) {
      if (!window.isShowing || row != at || byHand) return
      val long = SystemClock.uptimeMillis() - saidAt > 10_000L
      if (service.speechController.isSpeaking && !long) handler.postDelayed({ waitForSpeech(row) }, 150L)
      else handler.postDelayed(next, pauseOf(service) * 1000L)
    }

    private fun take() {
      if (at < 0) return
      // A little late: the name of the next one has only begun, so the person means the one before.
      val late = !byHand && before >= 0 && SystemClock.uptimeMillis() - saidAt < LATE_MS
      val row = rows[if (late) before else at]
      handler.removeCallbacks(next)
      if (row.sign != null) {
        closeAndType(service, emoji, row)
      } else {
        window.dismiss()
        handler.postDelayed({ row.open?.invoke() }, 300L)
      }
    }
  }
}
