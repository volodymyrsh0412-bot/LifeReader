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

import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.StringRes
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.macros.NikaVoiceCmds
import com.google.android.accessibility.talkback.TalkBackService

/** Nika: focus actions for gestures and keys. */
object NikaFocusActions {

  /** [value] is saved in the gesture preference, so it must never change once released. */
  class Action(val value: String, @StringRes val labelRes: Int)

  @JvmField
  val ACTIONS: List<Action> =
    listOf(
      Action("nika_focus_toggle", R.string.nika_act_focus_toggle),
      Action(NikaV115Actions.UNL_TOGGLE, R.string.nika_act_unl_toggle),
      Action(NikaAutoLabelActions.RENAME, R.string.nika_act_autolabel_rename),
      Action(NikaExtras.QUIET, R.string.nika_act_quiet),
      Action(NikaExtras.CLIP_OLDER, R.string.nika_act_clip_older),
      Action(NikaExtras.CLIP_NEWER, R.string.nika_act_clip_newer),
      Action(NikaExtras.CLIP_CLEAR, R.string.nika_act_clip_clear),
      Action(NikaExtras.COPY_SEL, R.string.nika_act_copy_sel),
      Action(NikaTapActions.TAP, R.string.nika_act_tap_finger),
      Action(NikaGeminiVisual.VALUE, R.string.nika_act_gem_visual),
      Action(NikaGeminiVisual.START, R.string.nika_act_gem_visual_start),
      Action(NikaGeminiVisual.END_VALUE, R.string.nika_act_gem_visual_end),
      Action(NikaDictation.VALUE, R.string.nika_act_dictate),
      Action(NikaReadNotifs.VALUE, R.string.nika_act_readnotifs),
      Action(NikaRepeatNotif.VALUE, R.string.nika_act_repeatnotif),
      Action(NikaLinkActions.VALUE, R.string.nika_links_title),
      Action(NikaTapActions.SINGLE, R.string.nika_act_toggle_single_tap),
      Action(NikaTapActions.DIRECT, R.string.nika_act_toggle_direct_click),
      Action(NikaVoiceCmds.ACTION_LISTEN, R.string.nika_act_vc_listen),
      Action(NikaQuickActions.SEND, R.string.nika_act_send),
      Action(NikaQuickActions.SPACE, R.string.nika_act_space),
      Action(NikaQuickActions.EMOJI, R.string.nika_act_kb_emoji),
      Action(NikaQuickActions.SYMBOLS, R.string.nika_act_kb_symbols),
      Action(NikaQuickActions.REMEMBER, R.string.nika_act_btn_remember),
      Action(NikaQuickActions.PRESS, R.string.nika_act_btn_press),
      Action(NikaQuickActions.SHARE_ITEM, R.string.nika_act_share_item),
      Action(NikaQuickActions.SHARE_SCREEN, R.string.nika_act_share_screen),
      Action(NikaQuickActions.LOCATION, R.string.nika_act_location),
      Action(NikaQuickActions.NFC, R.string.nika_act_nfc),
      Action(NikaOcr.PICTURE, R.string.nika_act_describe_item),
      Action(NikaOcr.DESCRIBE, R.string.nika_act_describe_screen),
      Action(NikaBeMyEyes.ITEM, R.string.nika_act_bme_item),
      Action(NikaBeMyEyes.SCREEN, R.string.nika_act_bme_screen),
      Action(NikaBeMyEyes.CALL, R.string.nika_act_bme_call),
      Action(NikaTouchGuard.ACTION, R.string.nika_act_touch_restart),
      Action(NikaV129Actions.LAST_APP, R.string.nika_act_last_app),
      Action(NikaV129Actions.RECENT_NEXT, R.string.nika_act_recent_next),
      Action(NikaV129Actions.RECENT_PREV, R.string.nika_act_recent_prev),
      Action(NikaValueActions.SETTING_NEXT, R.string.nika_act_setting_next),
      Action(NikaValueActions.SETTING_PREV, R.string.nika_act_setting_prev),
      Action(NikaValueActions.VALUE_NEXT, R.string.nika_act_value_next),
      Action(NikaValueActions.VALUE_PREV, R.string.nika_act_value_prev),
      Action(NikaValueActions.SLIDER_UP, R.string.nika_act_slider_up),
      Action(NikaValueActions.SLIDER_DOWN, R.string.nika_act_slider_down),
      Action(NikaValueActions.CURSOR_RIGHT, R.string.nika_act_cursor_right),
      Action(NikaValueActions.CURSOR_LEFT, R.string.nika_act_cursor_left),
    )
      // Nika 843: there is no Be My Eyes on a watch.
      .filter { !NikaBeMyEyes.isAction(it.value) || !com.google.android.accessibility.talkback.watch.NikaWatch.isWatch() }

  private fun find(value: String?): Action? = ACTIONS.firstOrNull { it.value == value }

  @JvmStatic fun isAction(value: String?): Boolean = find(value) != null

  @JvmStatic
  fun label(context: Context, value: String?): String? =
    find(value)?.let { context.getString(it.labelRes) }

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    if (NikaValueActions.isAction(value)) return NikaValueActions.perform(service, value)
    if (value == NikaVoiceCmds.ACTION_LISTEN) {
      NikaVoiceCmds.listen(service)
      return true
    }
    if (NikaLinkActions.isAction(value)) return NikaLinkActions.perform(service)
    if (NikaRepeatNotif.isAction(value)) return NikaRepeatNotif.perform(service)
    if (NikaReadNotifs.isAction(value)) return NikaReadNotifs.perform(service)
    if (NikaDictation.isAction(value)) return NikaDictation.perform(service)
    if (NikaGeminiVisual.isAction(value)) return NikaGeminiVisual.perform(service, value)
    if (NikaTapActions.isAction(value)) return NikaTapActions.perform(service, value)
    if (NikaExtras.isAction(value)) return NikaExtras.perform(service, value)
    if (NikaAutoLabelActions.isAction(value)) return NikaAutoLabelActions.perform(service, value)
    if (NikaV115Actions.isAction(value)) return NikaV115Actions.perform(service, value)
    if (NikaV129Actions.isAction(value)) return NikaV129Actions.perform(service, value)
    if (NikaQuickActions.isAction(value)) return NikaQuickActions.perform(service, value)
    // Nika 843: the descriptions of pictures were in the group "Translator".
    // Nika 844: how they describe is chosen in the settings.
    if (NikaDescribe.isAction(value)) return NikaDescribe.perform(service, value)
    if (NikaBeMyEyes.isAction(value)) return NikaBeMyEyes.perform(service, value)
    if (value == NikaTouchGuard.ACTION) return NikaTouchGuard.perform(service)
    if (value != "nika_focus_toggle") return false
    try {
      toggle(service)
    } catch (e: RuntimeException) {
      // skip
    }
    return true
  }

  /**
   * If the screen reader focus is on the keyboard, it goes to the text field being edited. In any
   * other case it goes to the keyboard.
   */
  private fun toggle(service: TalkBackService) {
    holdToken++
    var keyboard: AccessibilityWindowInfo? = null
    var app: AccessibilityWindowInfo? = null
    for (w in service.windows) {
      if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) keyboard = w
      if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION && (app == null || w.isActive)) app = w
    }
    val keyboardRoot = keyboard?.root ?: return
    val appRoot = app?.root
    val onKeyboard =
      keyboardRoot.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) != null
    if (onKeyboard) {
      val field =
        appRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
          ?: appRoot?.let { firstEditable(it) }
          ?: return
      field.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
    } else {
      val prevFocus = appRoot?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      val prevKey = prevFocus?.let { nodeKey(it) }
      val key = firstKey(keyboardRoot) ?: return
      key.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
      hold(service, prevKey) // nika-focus-hold
    }
  }

  private val holdHandler = android.os.Handler(android.os.Looper.getMainLooper())
  private var holdToken = 0

  private fun nodeKey(n: AccessibilityNodeInfo): String {
    val r = android.graphics.Rect()
    n.getBoundsInScreen(r)
    return "" + n.className + "|" + n.text + "|" + r.flattenToString()
  }

  /**
   * Some applications (Telegram) take the focus back to the old place about 3 seconds after it
   * moved to the keyboard. If it is the same old place, the focus goes to the keyboard again,
   * up to 3 times. Any other place means the user moved the focus, so it is left alone.
   */
  private fun hold(service: TalkBackService, prevKey: String?) {
    if (prevKey == null) return
    val token = ++holdToken
    val end = android.os.SystemClock.uptimeMillis() + 9000
    var left = 3
    val check =
      object : Runnable {
        override fun run() {
          if (token != holdToken) return
          try {
            var keyboard: AccessibilityWindowInfo? = null
            var app: AccessibilityWindowInfo? = null
            for (w in service.windows) {
              if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) keyboard = w
              if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION && (app == null || w.isActive)) app = w
            }
            val kRoot = keyboard?.root ?: return
            if (kRoot.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) == null) {
              val cur = app?.root?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
              if (cur != null && nodeKey(cur) == prevKey && left > 0) {
                left--
                firstKey(kRoot)?.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
              } else if (cur != null) {
                return
              }
            }
          } catch (e: RuntimeException) {
            return
          }
          if (left > 0 && android.os.SystemClock.uptimeMillis() < end) {
            holdHandler.postDelayed(this, 600)
          }
        }
      }
    holdHandler.postDelayed(check, 2500)
  }

  private fun firstEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    val stack = ArrayDeque<AccessibilityNodeInfo>()
    stack.addLast(root)
    var n = 0
    while (stack.isNotEmpty() && n < 1500) {
      val node = stack.removeFirst()
      n++
      if (node.isEditable && node.isVisibleToUser) return node
      for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
    }
    return null
  }

  private fun firstKey(root: AccessibilityNodeInfo): AccessibilityNodeInfo? { // nika-first-letter
    val stack = ArrayDeque<AccessibilityNodeInfo>()
    stack.addLast(root)
    var n = 0
    var any: AccessibilityNodeInfo? = null
    var letter: AccessibilityNodeInfo? = null
    var letterPos = Long.MAX_VALUE
    val r = android.graphics.Rect()
    while (stack.isNotEmpty() && n < 1500) {
      val node = stack.removeFirst()
      n++
      if (node.isVisibleToUser && node.childCount == 0 &&
        (node.isClickable || node.isLongClickable) &&
        node.isImportantForAccessibility) {
        if (any == null) any = node
        val label = (node.text ?: node.contentDescription)?.toString() ?: ""
        if (label.length == 1 && label[0].isLetter()) {
          node.getBoundsInScreen(r)
          val pos = r.top.toLong() * 100000L + r.left
          if (pos < letterPos) {
            letterPos = pos
            letter = node
          }
        }
      }
      for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
    }
    return letter ?: any
  }
}
