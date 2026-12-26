/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

package com.google.android.accessibility.talkback.nikafocus

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika (version 144): "Smart editing" of a text field: the words (or sentences) of the field are check boxes; the marked
 * ones can be deleted, moved to the start, the end, before or after another one, replaced, copied; text from the history
 * of the clipboard can be put in. "Done" writes the text back into the field. And "Paste from the clipboard history".
 */
object NikaSmartEdit {
  const val ACTION = "nika_smart_edit"
  const val CLIP_PASTE = "nika_clip_paste"
  /** Version 166: "Clear the text field" for gestures, keys and macros (the menu "Editing" has it too). */
  const val CLEAR_FIELD = "nika_clear_field"

  /** Placeholders that some apps give as the text of an empty field. */
  @JvmField
  val HINTS =
    setOf(
      "повідомлення", "написати повідомлення", "сообщение", "написать сообщение", "message", "type a message",
      "write a message", "wiadomość", "napisz wiadomość", "паведамленне", "текст", "text", "search", "пошук", "поиск",
    )

  private val handler = android.os.Handler(android.os.Looper.getMainLooper())
  private var units = ArrayList<String>()
  private var checked = BooleanArray(0)
  private var sentences = false
  private var field: AccessibilityNodeInfo? = null

  @JvmStatic fun isAction(value: String?): Boolean = value == ACTION || value == CLIP_PASTE || value == CLEAR_FIELD

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    try {
      if (value == CLEAR_FIELD) clearField(service)
      else if (value == CLIP_PASTE) pasteFromHistory(service, null) else start(service)
    } catch (e: RuntimeException) {
      NikaDiag.log("smartedit", "failed: " + e)
    }
    return true
  }

  private fun clearField(service: TalkBackService) {
    val node = editField(service)
    if (node == null) {
      say(service, service.getString(R.string.nika_dict_nofield))
      return
    }
    if (realText(node).isEmpty()) {
      say(service, service.getString(R.string.nika_clear_empty))
      return
    }
    val args = android.os.Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
    val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    NikaDiag.log("smartedit", "clear the field: " + ok)
    say(service, service.getString(if (ok) R.string.nika_clear_done else R.string.nika_dict_fail))
  }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun ctx(service: TalkBackService): Context =
    ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)

  private fun show(d: AlertDialog) {
    d.window?.let { com.google.android.accessibility.utils.widget.DialogUtils.setWindowTypeToDialog(it) }
    com.google.android.accessibility.utils.widget.DialogUtils.nikaHide(d.window) // Nika 843
    d.show()
  }

  /** The field for the text: the focus of the input, or the focused element when it is a text field. */
  @JvmStatic
  fun editField(service: TalkBackService): AccessibilityNodeInfo? {
    val list = ArrayList<AccessibilityNodeInfo?>()
    try { list.add(service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)) } catch (e: RuntimeException) { }
    try { list.add(service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)) } catch (e: RuntimeException) { }
    return list.firstOrNull { it != null && it.isEditable }
  }

  /** The real text of a field: a hint or a placeholder ("Message") is no text. */
  @JvmStatic
  fun realText(node: AccessibilityNodeInfo): String {
    val raw = node.text?.toString() ?: return ""
    if (node.isShowingHintText) return ""
    val hint = node.hintText?.toString().orEmpty().trim()
    val desc = node.contentDescription?.toString().orEmpty().trim()
    val t = raw.trim()
    if (t.isEmpty()) return ""
    if (t == hint || t == desc) return ""
    if (t.lowercase() in HINTS && node.textSelectionStart <= 0 && node.textSelectionEnd <= 0) return ""
    return raw
  }

  private fun split(text: String): ArrayList<String> {
    val parts =
      if (sentences) text.trim().split(Regex("(?<=[.!?…])\\s+"))
      else text.trim().split(Regex("\\s+"))
    return ArrayList(parts.filter { it.isNotEmpty() })
  }

  private fun joined(): String = units.joinToString(" ")

  private fun start(service: TalkBackService) {
    val node = editField(service)
    if (node == null) {
      say(service, service.getString(R.string.nika_dict_nofield))
      return
    }
    field = node
    sentences = false
    units = split(realText(node))
    checked = BooleanArray(units.size)
    showList(service)
  }

  private fun marked(): List<Int> = units.indices.filter { it < checked.size && checked[it] }

  private fun showList(service: TalkBackService) {
    val items = units.toTypedArray<CharSequence>()
    if (checked.size != units.size) checked = BooleanArray(units.size)
    val d =
      AlertDialog.Builder(ctx(service))
        .setTitle(service.getString(if (sentences) R.string.nika_se_title_sentences else R.string.nika_se_title_words, units.size))
        .setMultiChoiceItems(items, checked) { _, which, on -> if (which < checked.size) checked[which] = on }
        .setPositiveButton(R.string.nika_se_actions) { _, _ -> showActions(service) }
        .setNeutralButton(if (sentences) R.string.nika_se_by_words else R.string.nika_se_by_sentences) { _, _ ->
          val text = joined()
          sentences = !sentences
          units = split(text)
          checked = BooleanArray(units.size)
          showList(service)
        }
        .setNegativeButton(R.string.nika_se_cancel, null)
        .create()
    show(d)
  }

  private fun showActions(service: TalkBackService) {
    val sel = marked()
    val names =
      arrayOf(
        service.getString(R.string.nika_se_done),
        service.getString(R.string.nika_se_delete),
        service.getString(R.string.nika_se_to_start),
        service.getString(R.string.nika_se_to_end),
        service.getString(R.string.nika_se_before),
        service.getString(R.string.nika_se_after),
        service.getString(R.string.nika_se_replace),
        service.getString(R.string.nika_se_copy),
        service.getString(R.string.nika_se_paste),
        service.getString(R.string.nika_se_back),
      )
    val d =
      AlertDialog.Builder(ctx(service))
        .setTitle(service.getString(R.string.nika_se_marked, sel.size))
        .setItems(names) { _, w ->
          val needs = w in 1..7
          if (needs && sel.isEmpty()) {
            say(service, service.getString(R.string.nika_se_nothing_marked))
            showList(service)
            return@setItems
          }
          when (w) {
            0 -> apply(service)
            1 -> {
              val keep = units.filterIndexed { i, _ -> i !in sel }
              units = ArrayList(keep)
              checked = BooleanArray(units.size)
              say(service, service.getString(R.string.nika_se_deleted, sel.size))
              showList(service)
            }
            2, 3 -> {
              val moved = sel.map { units[it] }
              val rest = units.filterIndexed { i, _ -> i !in sel }
              units = ArrayList(if (w == 2) moved + rest else rest + moved)
              checked = BooleanArray(units.size)
              showList(service)
            }
            4, 5 -> chooseTarget(service, sel, w == 5)
            6 -> replace(service, sel)
            7 -> {
              copy(service, sel.joinToString(" ") { units[it] })
              showList(service)
            }
            8 -> pasteFromHistory(service, sel.firstOrNull() ?: units.size)
            else -> showList(service)
          }
        }
        .setNegativeButton(R.string.nika_se_cancel, null)
        .create()
    show(d)
  }

  private fun chooseTarget(service: TalkBackService, sel: List<Int>, after: Boolean) {
    val others = units.indices.filter { it !in sel }
    if (others.isEmpty()) {
      showList(service)
      return
    }
    val d =
      AlertDialog.Builder(ctx(service))
        .setTitle(if (after) R.string.nika_se_after else R.string.nika_se_before)
        .setItems(others.map { units[it] }.toTypedArray<CharSequence>()) { _, w ->
          val target = units[others[w]]
          val moved = sel.map { units[it] }
          val rest = ArrayList(units.filterIndexed { i, _ -> i !in sel })
          // the place of the chosen one among the rest
          var at = 0
          var seen = 0
          for (i in units.indices) {
            if (i in sel) continue
            if (i == others[w]) { at = seen; break }
            seen++
          }
          rest.addAll(if (after) at + 1 else at, moved)
          units = rest
          checked = BooleanArray(units.size)
          NikaDiag.log("smartedit", "moved " + moved.size + (if (after) " after " else " before ") + target)
          showList(service)
        }
        .setNegativeButton(R.string.nika_se_cancel) { _, _ -> showList(service) }
        .create()
    show(d)
  }

  private fun replace(service: TalkBackService, sel: List<Int>) {
    val edit = EditText(ctx(service))
    edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
    edit.setText(sel.joinToString(" ") { units[it] })
    val d =
      AlertDialog.Builder(ctx(service))
        .setTitle(R.string.nika_se_replace)
        .setView(edit)
        .setPositiveButton(android.R.string.ok) { _, _ ->
          val first = sel.first()
          val rest = ArrayList<String>()
          for (i in units.indices) {
            if (i == first) {
              val t = edit.text.toString().trim()
              if (t.isNotEmpty()) rest.add(t)
            } else if (i !in sel) {
              rest.add(units[i])
            }
          }
          units = split(rest.joinToString(" "))
          checked = BooleanArray(units.size)
          showList(service)
        }
        .setNegativeButton(R.string.nika_se_cancel) { _, _ -> showList(service) }
        .create()
    show(d)
  }

  private fun copy(service: TalkBackService, text: String) {
    try {
      val cm = service.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      cm.setPrimaryClip(ClipData.newPlainText("Nika", text))
      say(service, service.getString(R.string.nika_se_copied))
    } catch (e: RuntimeException) {
      // skip
    }
  }

  private fun apply(service: TalkBackService) {
    val node = field ?: editField(service)
    val text = joined()
    if (node == null || !setText(node, text, text.length)) {
      say(service, service.getString(R.string.nika_dict_fail))
      return
    }
    say(service, service.getString(R.string.nika_se_applied))
  }

  private fun setText(node: AccessibilityNodeInfo, text: String, cursor: Int): Boolean {
    try {
      node.refresh()
    } catch (e: RuntimeException) {
      // skip
    }
    val args = Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
    val sel = Bundle()
    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
    return true
  }

  /**
   * The history of the clipboard as a list. Chosen in the smart editing: it goes before [before] (or to the end).
   * Chosen by the action: it is put into the field at the cursor (or only into the clipboard when there is no field).
   */
  private fun pasteFromHistory(service: TalkBackService, before: Int?) {
    val list = NikaExtras.clipHistory(service)
    if (list.isEmpty()) {
      say(service, service.getString(R.string.nika_clip_empty))
      if (field != null && before != null) showList(service)
      return
    }
    val inEdit = before != null
    // Nika 845: the field is remembered now: just after the list has closed there is no focus in the app yet.
    val target = if (inEdit) null else editField(service)
    val d =
      AlertDialog.Builder(ctx(service))
        .setTitle(R.string.nika_se_paste)
        .setItems(list.map { it.take(200) }.toTypedArray<CharSequence>()) { _, w ->
          val text = list[w]
          if (inEdit) {
            val at = before ?: units.size
            val add = split(text)
            units.addAll(at.coerceIn(0, units.size), add)
            checked = BooleanArray(units.size)
            showList(service)
          } else {
            insertSoon(service, text, target, 8)
          }
        }
        .setNegativeButton(R.string.nika_se_cancel) { _, _ -> if (inEdit) showList(service) }
        .apply { if (!inEdit) setNeutralButton(R.string.nika_cl_clear) { _, _ -> askClear(service) } }
        .create()
    show(d)
  }

  /** Nika 845: the history can be emptied without a gesture of its own. */
  private fun askClear(service: TalkBackService) =
    show(
      AlertDialog.Builder(ctx(service))
        .setTitle(R.string.nika_cl_ask)
        .setPositiveButton(R.string.nika_cl_yes) { _, _ -> NikaExtras.clearClips(service) }
        .setNegativeButton(R.string.nika_se_cancel, null)
        .create()
    )

  /** Nika 845: waits until the field has the focus again after the list, or takes the field that was there before the list. */
  private fun insertSoon(service: TalkBackService, text: String, target: AccessibilityNodeInfo?, tries: Int) {
    handler.postDelayed(
      {
        val same =
          try {
            target?.takeIf { it.refresh() && it.isEditable }
          } catch (e: RuntimeException) {
            null
          }
        val node = same ?: editField(service)
        if (node == null && tries > 0) {
          insertSoon(service, text, target, tries - 1)
        } else {
          NikaDiag.log("smartedit", "paste from the history: " + (if (node == null) "no field" else if (same != null) "the same field" else "the field in focus"))
          try {
            insertAtCursor(service, text, node)
          } catch (e: RuntimeException) {
            NikaDiag.log("smartedit", "paste failed: $e")
            copy(service, text)
          }
        }
      },
      if (tries == 8) 350L else 150L,
    )
  }

  private fun insertAtCursor(service: TalkBackService, text: String, node: AccessibilityNodeInfo?) {
    if (node == null) {
      copy(service, text)
      return
    }
    val old = realText(node)
    var a = if (old.isEmpty()) 0 else node.textSelectionStart
    var b = if (old.isEmpty()) 0 else node.textSelectionEnd
    if (a < 0 || b < 0) {
      a = old.length
      b = old.length
    }
    val s = minOf(a, b).coerceIn(0, old.length)
    val e = maxOf(a, b).coerceIn(0, old.length)
    val sep = if (s > 0 && !old[s - 1].isWhitespace()) " " else ""
    val ins = sep + text
    if (setText(node, old.substring(0, s) + ins + old.substring(e), s + ins.length)) {
      say(service, service.getString(R.string.nika_se_pasted, text.take(100)))
    } else {
      // Nika 845: the field does not take the text: at least it is in the clipboard.
      copy(service, text)
    }
  }
}
