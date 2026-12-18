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
package com.google.android.accessibility.talkback.ask

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** Nika: presses buttons, scrolls and types on the screen for the helper (only while it watches the screen). */
object NikaAskUi {
  /** Size of the last screenshot that the helper saw, to turn the points 0-1000 into pixels. */
  @Volatile var lastW: Int = 0
  @Volatile var lastH: Int = 0

  private val RISKY =
    listOf(
      "оплат", "купит", "купува", "замов", "видал", "надісл", "відправ", "підтверд", "переказ", "перекаж", "зняти", "очист", "скинути", "форматув",
      "pay", "buy", "purchase", "order", "delete", "remove", "send", "confirm", "transfer", "withdraw", "erase", "reset",
      "оплат", "удал", "отправ", "подтверд", "перев", "заказ",
    )

  private fun log(text: String) = NikaDiag.log("ask", text)

  private fun err(m: String) = JSONObject().put("error", m)

  private fun ok(m: String) = JSONObject().put("result", m)

  private fun confirm(q: String): JSONObject =
    JSONObject()
      .put("status", "confirmation_needed")
      .put("ask_the_person", q)
      .put("instruction", "Ask this to the person and wait. Only after a clear yes call this function again with confirmed=true.")

  private fun label(n: AccessibilityNodeInfo): String {
    val t = n.text?.toString().orEmpty()
    val d = n.contentDescription?.toString().orEmpty()
    return if (t.isNotEmpty()) t else if (d.isNotEmpty()) d else n.hintText?.toString().orEmpty()
  }

  private fun visit(node: AccessibilityNodeInfo?, depth: Int, fn: (AccessibilityNodeInfo) -> Unit) {
    if (node == null || depth > 40) return
    fn(node)
    for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1, fn)
  }

  private fun clickableOf(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    var n: AccessibilityNodeInfo? = node
    var steps = 0
    while (n != null && steps < 8) {
      if (n.isClickable && n.isEnabled) return n
      n = n.parent
      steps++
    }
    return null
  }

  private fun find(root: AccessibilityNodeInfo?, wanted: String): List<AccessibilityNodeInfo> {
    val w = wanted.lowercase().trim()
    val exact = ArrayList<AccessibilityNodeInfo>()
    val partial = ArrayList<AccessibilityNodeInfo>()
    visit(root, 0) { n ->
      if (n.isVisibleToUser) {
        val l = label(n).lowercase().trim()
        if (l.isNotEmpty()) {
          if (l == w) exact.add(n) else if (l.contains(w)) partial.add(n)
        }
      }
    }
    return if (exact.isNotEmpty()) exact else partial
  }

  private fun tapNode(service: AccessibilityService, node: AccessibilityNodeInfo): Boolean {
    val target = clickableOf(node)
    if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
    val r = Rect()
    node.getBoundsInScreen(r)
    return if (r.width() > 0 && r.height() > 0) tapAt(service, r.exactCenterX(), r.exactCenterY()) else false
  }

  private fun tapAt(service: AccessibilityService, x: Float, y: Float): Boolean {
    val path = Path()
    path.moveTo(x, y)
    val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build()
    val latch = CountDownLatch(1)
    var done = false
    val cb =
      object : AccessibilityService.GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
          done = true
          latch.countDown()
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
          latch.countDown()
        }
      }
    if (!service.dispatchGesture(g, cb, null)) return false
    latch.await(2, TimeUnit.SECONDS)
    return done
  }

  @JvmStatic
  fun clickElement(service: TalkBackService, args: JSONObject): JSONObject {
    val text = args.optString("text", "").trim()
    if (text.isEmpty()) return err("the text is empty")
    val root = service.rootInActiveWindow ?: return err("the screen is not available")
    val found = find(root, text)
    if (found.isEmpty()) return err("there is no element with this text on the screen; look at the screen again and describe what is there")
    val low = text.lowercase()
    if (!args.optBoolean("confirmed", false) && RISKY.any { low.contains(it) }) {
      return confirm("Press \"" + text + "\"? This may send, pay, delete or confirm something. Ask: press?")
    }
    val done = tapNode(service, found[0])
    log("click \"" + text + "\" -> " + done + ", candidates=" + found.size)
    return if (done) ok("pressed \"" + text + "\"; look at the screen again and tell what changed") else err("the element did not react")
  }

  @JvmStatic
  fun clickAt(service: TalkBackService, args: JSONObject): JSONObject {
    if (!args.optBoolean("confirmed", false)) return confirm("Press the place on the screen that you described? Ask: press?")
    val xs = args.optInt("x", -1)
    val ys = args.optInt("y", -1)
    if (xs !in 0..1000 || ys !in 0..1000) return err("x and y must be from 0 to 1000")
    val dm = service.resources.displayMetrics
    val w = if (lastW > 0) lastW else dm.widthPixels
    val h = if (lastH > 0) lastH else dm.heightPixels
    val x = xs / 1000f * w
    val y = ys / 1000f * h
    val done = tapAt(service, x, y)
    log("tap at " + x + "," + y + " -> " + done)
    return if (done) ok("pressed; look at the screen again and tell what changed") else err("the press did not work")
  }

  @JvmStatic
  fun scroll(service: TalkBackService, args: JSONObject): JSONObject {
    val dir = args.optString("direction", "down").lowercase()
    val forward = dir == "down" || dir == "right"
    val root = service.rootInActiveWindow ?: return err("the screen is not available")
    var target: AccessibilityNodeInfo? = null
    visit(root, 0) { n -> if (target == null && n.isScrollable && n.isVisibleToUser) target = n }
    val t = target ?: return err("there is nothing to scroll here")
    val done = t.performAction(if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    return if (done) ok("scrolled " + dir + "; look at the screen again") else err("it cannot scroll further")
  }

  @JvmStatic
  fun back(service: TalkBackService): JSONObject =
    if (service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) ok("back is pressed") else err("it did not work")

  @JvmStatic
  fun home(service: TalkBackService): JSONObject =
    if (service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) ok("home is pressed") else err("it did not work")

  @JvmStatic
  fun typeText(service: TalkBackService, args: JSONObject): JSONObject {
    val text = args.optString("text", "")
    if (text.isEmpty()) return err("the text is empty")
    val root = service.rootInActiveWindow ?: return err("the screen is not available")
    val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return err("no text field is selected: press the field first")
    if (field.isPassword) return err("this is a password field, nothing is typed here")
    val old = field.text?.toString().orEmpty()
    val b = Bundle()
    b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, old + text)
    return if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) ok("the text is typed") else err("the text was not typed")
  }

  private val CALL_NAMES =
    listOf(
      "voice call", "call", "audio call", "дзвінок", "голосовий виклик", "аудіовиклик", "зателефонувати", "дзвонити", "аудіодзвінок",
      "звонок", "голосовой вызов", "аудиозвонок", "позвонить", "аудиовызов",
    )
  private val MORE_NAMES = listOf("more options", "more", "ще", "більше", "додатково", "ещё", "еще", "меню", "menu")

  /** Looks for the call button of a messenger that has just opened a chat, and presses it. */
  @JvmStatic
  fun pressCall(service: TalkBackService): Boolean {
    var openedMenu = false
    for (attempt in 0 until 14) {
      val root = service.rootInActiveWindow
      if (root != null) {
        var hit: AccessibilityNodeInfo? = null
        visit(root, 0) { n ->
          if (hit == null && n.isVisibleToUser) {
            val l = label(n).lowercase().trim()
            if (l.isNotEmpty() && CALL_NAMES.any { l == it || l.startsWith(it) } && clickableOf(n) != null) hit = n
          }
        }
        val h = hit
        if (h != null) {
          log("the call button is found")
          return tapNode(service, h)
        }
        if (attempt >= 5 && !openedMenu) {
          var more: AccessibilityNodeInfo? = null
          visit(root, 0) { n ->
            if (more == null && n.isVisibleToUser) {
              val l = label(n).lowercase().trim()
              if (l.isNotEmpty() && MORE_NAMES.any { l == it } && clickableOf(n) != null) more = n
            }
          }
          val m = more
          if (m != null) {
            openedMenu = true
            tapNode(service, m)
          }
        }
      }
      Thread.sleep(700)
    }
    log("the call button was not found")
    return false
  }
}
