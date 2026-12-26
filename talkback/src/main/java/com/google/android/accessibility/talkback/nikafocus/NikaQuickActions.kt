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

import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import com.google.android.accessibility.utils.screencapture.NikaShot
import org.json.JSONObject

/** Nika 838: actions for one hand: send the message, a space, the keys of the keyboard, a remembered button, share the item. */
object NikaQuickActions {
  const val SEND = "nika_send_message"
  const val SPACE = "nika_type_space"
  const val EMOJI = "nika_kb_emoji"
  const val SYMBOLS = "nika_kb_symbols"
  const val REMEMBER = "nika_btn_remember"
  const val PRESS = "nika_btn_press"
  const val SHARE_ITEM = "nika_share_item"
  const val SHARE_SCREEN = "nika_share_screen"
  const val LOCATION = "nika_toggle_location"
  const val NFC = "nika_toggle_nfc"

  private const val PREF_BUTTONS = "nika_remembered_buttons"
  private const val MAX_NODES = 3000
  private val ALL = setOf(SEND, SPACE, EMOJI, SYMBOLS, REMEMBER, PRESS, SHARE_ITEM, SHARE_SCREEN, LOCATION, NFC)

  private val SPACE_WORDS = setOf("space", "пробіл", "пробел", "прабел", "spacja", "spacebar", "space bar")

  @JvmStatic fun isAction(value: String?): Boolean = value != null && value in ALL

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    if (value !in ALL) return false
    NikaDiag.log("quick", value)
    try {
      when (value) {
        SEND -> NikaSmartVoice.send(service)
        SPACE -> space(service)
        EMOJI -> NikaSignPicker.open(service, true)
        SYMBOLS -> NikaSignPicker.open(service, false)
        REMEMBER -> remember(service)
        PRESS -> pressRemembered(service)
        SHARE_ITEM -> shareItem(service)
        SHARE_SCREEN -> shareScreen(service)
        LOCATION -> NikaPhoneSwitch.toggle(service, NikaPhoneSwitch.Kind.LOCATION)
        NFC -> NikaPhoneSwitch.toggle(service, NikaPhoneSwitch.Kind.NFC)
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("quick", "$value failed: $e")
    }
    return true
  }

  internal fun say(service: TalkBackService, text: String) {
    service.speechController.speak(
      text,
      SpeechController.QUEUE_MODE_FLUSH_ALL,
      FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
      null,
      Performance.EVENT_ID_UNTRACKED,
    )
  }

  /** The visible nodes of [root]. */
  internal fun nodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
    val result = ArrayList<AccessibilityNodeInfo>()
    val stack = ArrayDeque<AccessibilityNodeInfo>()
    if (root != null) stack.add(root)
    var seen = 0
    while (stack.isNotEmpty() && seen < MAX_NODES) {
      val n = stack.removeLast()
      seen++
      if (n.isVisibleToUser) result.add(n)
      for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let { stack.add(it) }
    }
    return result
  }

  private fun label(node: AccessibilityNodeInfo): String {
    val own = (node.contentDescription ?: node.text ?: "").toString().trim()
    if (own.isNotEmpty() || node.isEditable) return own
    return nodes(node).drop(1).mapNotNull { (it.contentDescription ?: it.text)?.toString()?.trim()?.ifEmpty { null } }
      .joinToString(" ").take(80)
  }

  private fun keyboard(service: TalkBackService): AccessibilityNodeInfo? =
    service.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.root

  /** The press of the node itself, of its parent, or a touch on its middle. */
  internal fun press(service: TalkBackService, node: AccessibilityNodeInfo): Boolean {
    var target: AccessibilityNodeInfo? = node
    var up = 0
    while (target != null && !target.isClickable && up < 4) {
      target = target.parent
      up++
    }
    if (target != null && target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
    if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
    val r = Rect()
    node.getBoundsInScreen(r)
    if (r.isEmpty) return false
    val path = Path()
    path.moveTo(r.exactCenterX(), r.exactCenterY())
    val stroke = GestureDescription.StrokeDescription(path, 0L, 50L)
    return service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
  }

  internal fun field(service: TalkBackService): AccessibilityNodeInfo? =
    listOf(
        service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT),
        service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY),
      )
      .firstOrNull { it != null && it.isEditable }

  /** Puts [text] at the cursor. Not for a password: its text is hidden and would be lost. */
  internal fun insertText(node: AccessibilityNodeInfo, text: String): Boolean {
    if (node.isPassword) return false
    val old = NikaSmartEdit.realText(node)
    val a = if (old.isEmpty() || node.textSelectionStart < 0) old.length else node.textSelectionStart
    val b = if (old.isEmpty() || node.textSelectionEnd < 0) old.length else node.textSelectionEnd
    val s = minOf(a, b).coerceIn(0, old.length)
    val e = maxOf(a, b).coerceIn(0, old.length)
    val args = Bundle()
    args.putCharSequence(
      AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
      old.substring(0, s) + text + old.substring(e),
    )
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
    val sel = Bundle()
    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, s + text.length)
    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, s + text.length)
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
    return true
  }

  /** A space at the cursor. In a password the key of the keyboard is pressed. */
  private fun space(service: TalkBackService) {
    val node = field(service)
    if (node == null) {
      say(service, service.getString(R.string.nika_dict_nofield))
      return
    }
    var ok = insertText(node, " ")
    if (!ok) {
      val bar =
        nodes(keyboard(service)).firstOrNull {
          (it.contentDescription ?: it.text ?: "").toString().trim().lowercase() in SPACE_WORDS
        }
      ok = bar != null && press(service, bar)
    }
    say(service, service.getString(if (ok) R.string.nika_space_said else R.string.nika_space_failed))
  }

  internal fun focused(service: TalkBackService): AccessibilityNodeInfo? {
    for (w in service.windows) {
      w.root?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)?.let { return it }
    }
    return null
  }

  private fun buttons(service: TalkBackService): JSONObject =
    try {
      JSONObject(SharedPreferencesUtils.getSharedPreferences(service).getString(PREF_BUTTONS, "") ?: "")
    } catch (e: org.json.JSONException) {
      JSONObject()
    }

  /** Every app and every keyboard has one remembered button. */
  private fun remember(service: TalkBackService) {
    val node = focused(service)
    val name = if (node == null) "" else label(node)
    val id = node?.viewIdResourceName.orEmpty()
    val pkg = node?.packageName?.toString().orEmpty()
    if (node == null || pkg.isEmpty() || node.isEditable || (name.isEmpty() && id.isEmpty())) {
      say(service, service.getString(R.string.nika_btn_cannot))
      return
    }
    val all = buttons(service)
    all.put(pkg, JSONObject().put("id", id).put("name", name))
    SharedPreferencesUtils.getSharedPreferences(service).edit().putString(PREF_BUTTONS, all.toString()).apply()
    NikaDiag.log("quick", "remembered in $pkg: \"$name\" $id")
    say(service, service.getString(R.string.nika_btn_remembered, name.ifEmpty { id.substringAfterLast('/') }))
  }

  private fun pressRemembered(service: TalkBackService) {
    val all = buttons(service)
    val windows = service.windows.sortedBy { if (it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) 0 else if (it.isActive) 1 else 2 }
    var known = false
    for (w in windows) {
      val root = w.root ?: continue
      val saved = all.optJSONObject(root.packageName?.toString().orEmpty()) ?: continue
      known = true
      val id = saved.optString("id")
      val name = saved.optString("name")
      val list = nodes(root)
      val node =
        list.firstOrNull { id.isNotEmpty() && it.viewIdResourceName == id && label(it) == name }
          ?: list.firstOrNull { name.isNotEmpty() && label(it) == name }
          // The name of a button can change (play, pause). By the id only when there is one such button.
          ?: list.filter { id.isNotEmpty() && it.viewIdResourceName == id }.singleOrNull()
          ?: continue
      val ok = press(service, node)
      NikaDiag.log("quick", "the remembered button \"$name\": $ok")
      say(service, if (ok) label(node).ifEmpty { name } else service.getString(R.string.nika_btn_failed, name))
      return
    }
    say(service, service.getString(if (known) R.string.nika_btn_not_here else R.string.nika_btn_nothing))
  }

  /** The picture of the item in focus goes to the list "Share" (Be My Eyes and others). */
  private fun shareItem(service: TalkBackService) {
    val node = focused(service)
    if (node == null) {
      say(service, service.getString(R.string.nika_share_no_item))
      return
    }
    val bounds = Rect()
    node.getBoundsInScreen(bounds)
    // Nika 843: also with the hidden screen.
    NikaShot.take(service, node.windowId, service.mainExecutor) { whole, state ->
      if (whole == null) {
        say(service, service.getString(NikaBeMyEyes.noPicture(state)))
        return@take
      }
      val picture = NikaShareShot.crop(whole, bounds)
      if (picture == null || !share(service, picture, "")) say(service, service.getString(R.string.nika_share_failed))
    }
  }

  /** Nika 846: the picture of the whole screen goes to the list "Share"; it was a command of the script Nika AI. */
  private fun shareScreen(service: TalkBackService) =
    NikaShot.take(service, -1, service.mainExecutor) { whole, state ->
      if (whole == null) say(service, service.getString(NikaBeMyEyes.noPicture(state)))
      else if (!share(service, whole, "")) say(service, service.getString(R.string.nika_share_failed))
    }

  /** Gives the picture to [app], or shows the list "Share" when it is empty. */
  internal fun share(service: TalkBackService, picture: android.graphics.Bitmap, app: String): Boolean {
    try {
      val folder = service.externalCacheDir ?: return false
      val dir = java.io.File(folder, "nika-share")
      dir.mkdirs()
      val file = java.io.File(dir, "nika-item.png")
      java.io.FileOutputStream(file).use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
      val uri = androidx.core.content.FileProvider.getUriForFile(service, service.packageName + ".providers.FileProvider", file)
      val send =
        Intent(Intent.ACTION_SEND)
          .setType("image/png")
          .putExtra(Intent.EXTRA_STREAM, uri)
          .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      send.clipData = android.content.ClipData.newRawUri("", uri)
      NikaShareShot.send(service, send, app)
      return true
    } catch (e: Exception) {
      NikaDiag.log("quick", "the picture was not shared: $e")
      return false
    }
  }
}
