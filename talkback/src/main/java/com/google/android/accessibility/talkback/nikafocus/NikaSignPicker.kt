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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.TextView
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import org.json.JSONArray

/**
 * Nika 839: the lists "Emoji" and "Signs" of Nika itself: they do not depend on the keyboard. The first row is the button
 * of the automatic mode, then the signs that are used most often, then the sections. In the automatic mode (version 840)
 * Nika goes through the rows herself: a double tap anywhere takes the row, a swipe to the left turns her back, a swipe to
 * the right turns her forward again. The gestures come from [onAction], so the focus never moves.
 */
object NikaSignPicker {
  private const val PREF_AUTO = "nika_sign_auto"
  private const val PREF_PAUSE = "nika_sign_pause_s"
  private const val OFTEN = 10
  private const val KEPT = 100
  private const val FOUND = 60
  private const val LATE_MS = 800L

  /** What is shown while the person has not used ten signs of their own yet. */
  private const val POPULAR_EMOJI = "\uD83D\uDE02 \u2764\uFE0F \uD83D\uDC4D \uD83D\uDE0A \uD83D\uDE4F \uD83D\uDE0D \uD83D\uDE18 \uD83D\uDC4B \uD83C\uDF89 \uD83D\uDE22"
  private const val POPULAR_SIGNS = "\u2116 \u20AC $ \u20B4 @ # % \u00AB \u00BB \u2014"

  /** A row: a sign that is typed, a section with rows of its own, or something that opens. */
  private class Row(val name: String, val sign: String? = null, val items: List<Row>? = null, val open: (() -> Unit)? = null)

  private val handler = Handler(Looper.getMainLooper())
  private var field: AccessibilityNodeInfo? = null
  private var dialog: Dialog? = null
  private var auto: Auto? = null

  /** The gestures while Nika goes through the rows. Returns true when the gesture was for the list. */
  @JvmStatic
  fun onAction(service: TalkBackService, action: String): Boolean {
    val a = auto ?: return false
    if (dialog?.isShowing != true) {
      auto = null
      return false
    }
    when (action) {
      service.getString(R.string.shortcut_value_next) -> a.hand(1)
      service.getString(R.string.shortcut_value_previous) -> a.hand(-1)
      service.getString(R.string.shortcut_value_back) -> a.back()
      service.getString(R.string.shortcut_value_action_setting_activate_current_action),
      service.getString(R.string.shortcut_value_perform_click_action) -> a.take()
      else -> return false
    }
    return true
  }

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

  private fun oftenKey(emoji: Boolean) = if (emoji) "nika_sign_often_emoji" else "nika_sign_often_signs"

  /** The used signs, the last one first, with the number of uses. */
  private fun used(service: TalkBackService, emoji: Boolean): List<Pair<String, Int>> =
    try {
      val a = JSONArray(prefs(service).getString(oftenKey(emoji), "[]"))
      (0 until a.length()).map { a.getJSONArray(it) }.map { Pair(it.getString(0), it.getInt(1)) }
    } catch (e: org.json.JSONException) {
      emptyList()
    }

  /** Often used signs first; of those used equally often, the last used. The popular ones fill the empty places. */
  internal fun often(used: List<Pair<String, Int>>, popular: List<String>): List<String> =
    (used.sortedByDescending { it.second }.map { it.first } + popular).distinct().take(OFTEN)

  private fun remember(service: TalkBackService, emoji: Boolean, sign: String) {
    val old = used(service, emoji)
    val count = (old.firstOrNull { it.first == sign }?.second ?: 0) + 1
    val list = JSONArray()
    for ((s, n) in (listOf(Pair(sign, count)) + old.filter { it.first != sign }).take(KEPT)) list.put(JSONArray().put(s).put(n))
    prefs(service).edit().putString(oftenKey(emoji), list.toString()).apply()
  }

  private fun title(service: TalkBackService, emoji: Boolean) =
    service.getString(if (emoji) R.string.nika_act_kb_emoji else R.string.nika_act_kb_symbols)

  /** The rows are always in the same order: the button of the mode, the often used signs, the sections. */
  private fun root(service: TalkBackService, emoji: Boolean, sections: List<NikaSigns.Section>) {
    val on = prefs(service).getBoolean(PREF_AUTO, false)
    val again = { root(service, emoji, sections) }
    val names = HashMap<String, String>()
    for (s in sections) for (i in s.items) names[i.text] = i.name
    val rows = ArrayList<Row>()
    rows.add(
      Row(service.getString(if (on) R.string.nika_sg_auto_on else R.string.nika_sg_auto_off)) {
        prefs(service).edit().putBoolean(PREF_AUTO, !on).apply()
        NikaDiag.log("quick", "the automatic mode of the list: " + !on)
        if (on) NikaQuickActions.say(service, service.getString(R.string.nika_sg_auto_off))
        again()
      }
    )
    val popular = (if (emoji) POPULAR_EMOJI else POPULAR_SIGNS).split(' ')
    for (o in often(used(service, emoji), popular)) names[o]?.let { rows.add(Row(it, o)) }
    for (s in sections) rows.add(Row(s.title, items = s.items.map { Row(it.name, it.text) }))
    if (on) {
      Auto(service, emoji, rows).start()
      return
    }
    rows.add(Row(service.getString(R.string.nika_sg_search)) { search(service, emoji, sections, again) })
    show(service, emoji, title(service, emoji), rows, null, again)
  }

  private fun pauseOf(service: TalkBackService): Long =
    (prefs(service).getString(PREF_PAUSE, "2")?.toLongOrNull() ?: 2L).coerceIn(1L, 5L) * 1000L

  /** The list for scrolling by hand. [again] opens the first page. */
  private fun show(
    service: TalkBackService,
    emoji: Boolean,
    title: String,
    rows: List<Row>,
    back: (() -> Unit)?,
    again: () -> Unit,
  ) {
    try {
      list(service, emoji, title, rows, back, again)
    } catch (e: RuntimeException) {
      NikaDiag.log("quick", "the list was not shown: $e")
    }
  }

  // ------------------------------------------------------------ typing

  /** Puts the sign into the field where the list was opened. */
  private fun type(service: TalkBackService, emoji: Boolean, row: Row, quiet: Boolean = false): Boolean {
    val sign = row.sign ?: return false
    val node = field
    node?.refresh()
    val target = if (node != null && node.isEditable) node else NikaQuickActions.field(service)
    val ok = target != null && NikaQuickActions.insertText(target, sign)
    NikaDiag.log("quick", "a sign from the list: $ok")
    if (ok) remember(service, emoji, sign)
    val text = if (ok) service.getString(R.string.nika_sg_typed, row.name) else service.getString(R.string.nika_sg_not_typed)
    // A little later: the field itself says its new text first, and would cut this off.
    if (ok || !quiet) handler.postDelayed({ NikaQuickActions.say(service, text) }, 200L)
    return ok
  }

  /** The window closes first; then the field is on the screen again. */
  private fun closeAndType(service: TalkBackService, emoji: Boolean, row: Row) {
    dialog?.dismiss()
    handler.postDelayed({ type(service, emoji, row) }, 500L)
  }

  // ------------------------------------------------------------ the usual list

  private fun themed(service: TalkBackService) =
    ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)

  private fun list(service: TalkBackService, emoji: Boolean, title: String, rows: List<Row>, back: (() -> Unit)?, again: () -> Unit) {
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
          when {
            row.sign != null -> closeAndType(service, emoji, row)
            row.items != null -> handler.postDelayed({ show(service, emoji, row.name, row.items, again, again) }, 300L)
            else -> handler.postDelayed({ row.open?.invoke() }, 300L)
          }
        }
        .setNegativeButton(if (back == null) android.R.string.cancel else R.string.nika_mm_back) { d, _ -> d.cancel() }
        // The gesture "Back" does the same as the button: from a section to the first page.
        .setOnCancelListener { if (back != null) handler.postDelayed({ back() }, 300L) }
        .create()
    d.setCanceledOnTouchOutside(false)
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
    auto = null
    // With the hidden screen the window keeps it dark; otherwise the screen lights up.
    d.window?.let { com.google.android.accessibility.utils.widget.DialogUtils.setWindowTypeToDialog(it) }
    com.google.android.accessibility.utils.widget.DialogUtils.nikaHide(d.window) // Nika 843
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
                show(service, emoji, said, found.map { Row(it.name, it.text) }, back, back)
              }
            },
            300L,
          )
        }
        .setNegativeButton(R.string.nika_mm_back) { d, _ -> d.cancel() }
        .setOnCancelListener { handler.postDelayed({ back() }, 300L) }
        .create()
    d.setCanceledOnTouchOutside(false)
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

  // ------------------------------------------------------------ the automatic mode

  /** A page of the automatic mode: the first page or a section, and the place on it. */
  private class Page(val title: String, val rows: List<Row>, var at: Int)

  private class Auto(val service: TalkBackService, val emoji: Boolean, first: List<Row>) {
    private val pages = ArrayDeque<Page>().apply { add(Page("", first, 0)) }
    private var direction = 1
    private var turns = 0
    /** What was said before the row that is said now, when Nika went on herself. */
    private var before: Row? = null
    private var saidAt = 0L
    private var takenAt = 0L
    /** Every new word makes the waiting for the old one void. */
    private var token = 0
    private lateinit var window: Dialog
    private lateinit var label: TextView

    private val page: Page
      get() = pages.last()

    /** The button of the mode is the first row of the first page. Nika herself does not come back to it. */
    private val start: Int
      get() = if (pages.size == 1) 1 else 0

    fun start() {
      val context = themed(service)
      val box = android.widget.FrameLayout(context)
      label = TextView(context)
      // Nobody must see the text while the screen is hidden.
      label.setTextColor(if (com.google.android.accessibility.utils.widget.DialogUtils.nikaDimBrightness >= 0f) Color.BLACK else Color.WHITE)
      label.textSize = 28f
      label.gravity = android.view.Gravity.CENTER
      // The text changes all the time; Nika must not read it once more by herself.
      label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
      box.addView(label, android.widget.FrameLayout.LayoutParams(-1, -1))
      box.isFocusable = true
      box.setOnClickListener { take() }
      box.accessibilityDelegate =
        object : View.AccessibilityDelegate() {
          override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.contentDescription = name()
          }
        }
      window = Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
      window.setContentView(box)
      window.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
      window.setCanceledOnTouchOutside(false)
      window.setOnKeyListener { _, code, event ->
        if (code != android.view.KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
        if (event.action == android.view.KeyEvent.ACTION_UP) back()
        true
      }
      window.setOnDismissListener {
        token++
        if (auto === this) auto = null
      }
      present(window)
      auto = this
      window.window?.setLayout(-1, -1)
      draw()
      handler.postDelayed(
        { if (window.isShowing) box.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) },
        600L,
      )
      // The phone says first that the keyboard is hidden.
      val mine = ++token
      handler.postDelayed({ if (mine == token) speak(name(), true) }, 1200L)
    }

    private fun name(): String = page.rows.getOrNull(page.at)?.name ?: page.title

    private fun draw() {
      val row = page.rows.getOrNull(page.at)
      label.text = if (row?.sign == null) name() else row.sign + "\n" + row.name
    }

    /** Says [text]; with [goOn] the next row is said after the pause. */
    private fun speak(text: String, goOn: Boolean) {
      val mine = ++token
      saidAt = SystemClock.uptimeMillis()
      draw()
      NikaQuickActions.say(service, text)
      if (goOn) handler.postDelayed({ wait(mine) }, 400L)
    }

    /** The pause is counted after the name is said, so a long name is not cut. */
    private fun wait(mine: Int) {
      if (mine != token || !window.isShowing) return
      val long = SystemClock.uptimeMillis() - saidAt > 10_000L
      if (service.speechController.isSpeaking && !long) handler.postDelayed({ wait(mine) }, 150L)
      else handler.postDelayed({ if (mine == token && window.isShowing) go(true) }, pauseOf(service))
    }

    private fun go(herself: Boolean) {
      val rows = page.rows
      val old = rows.getOrNull(page.at)
      var next = page.at + direction
      if (next >= rows.size || next < (if (herself) start else 0)) {
        next = if (direction > 0) start else rows.size - 1
        turns++
        // Nobody answers: the list stays open and quiet until a swipe.
        if (herself && turns >= 2) {
          speak(service.getString(R.string.nika_sg_end), false)
          return
        }
      }
      before = if (herself) old else null
      page.at = next
      // On the button of the mode Nika waits: the person came to it by hand.
      speak(name(), rows[next].open == null)
    }

    /** A swipe: the next row at once, and from there Nika goes on in that direction. */
    fun hand(d: Int) {
      direction = d
      turns = 0
      go(false)
    }

    fun take() {
      val now = SystemClock.uptimeMillis()
      // One double tap can come both as a gesture and as a click.
      if (now - takenAt < 500L) return
      takenAt = now
      // A little late: the next name has only begun, so the person means the one before.
      val late = before?.takeIf { now - saidAt < LATE_MS }
      val row = late ?: page.rows.getOrNull(page.at) ?: return
      if (late != null) page.at = page.rows.indexOf(late)
      before = null
      turns = 0
      token++
      when {
        row.sign != null -> {
          draw()
          // The list stays open and quiet; a swipe goes on from this place.
          if (!type(service, emoji, row, quiet = true)) closeAndType(service, emoji, row)
        }
        row.items != null -> {
          pages.add(Page(row.name, row.items, -1))
          direction = 1
          speak(row.name, true)
        }
        else -> {
          window.dismiss()
          handler.postDelayed({ row.open?.invoke() }, 300L)
        }
      }
    }

    /** From a section to the first page, from the first page out of the list. */
    fun back() {
      token++
      if (pages.size == 1) {
        window.dismiss()
        return
      }
      pages.removeLast()
      direction = 1
      turns = 0
      before = null
      speak(name(), true)
    }
  }
}
