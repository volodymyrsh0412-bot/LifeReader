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
package com.google.android.accessibility.talkback.focusmanagement

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityWindowInfoCompat
import com.google.android.accessibility.utils.AccessibilityNodeInfoUtils
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika: a panel of the keyboard that holds a list (the clipboard of Gboard, the smileys) was walked by swipes in a
 * strange order: from the buttons at the top the swipe jumped over the heading and the records to the buttons at the
 * bottom. For such a panel the swipe goes by the place on the screen, from the top to the bottom and from the left to
 * the right, as in TalkBack. A keyboard without a list is not touched.
 *
 * Nika 818: at the end of the visible part of the list ("Recent" and the records under it) the swipe went back up or
 * to the key "change the language". Now the list is scrolled first, and the swipe goes to the first record that came
 * into view. Only when the list cannot scroll any more does the swipe leave it.
 */
object NikaKeyboardOrder {
  private const val MAX_NODES = 500
  private const val SCROLL_WAIT_MS = 600L

  private class Item(val node: AccessibilityNodeInfoCompat, val rect: Rect)

  private class Panel(val items: List<Item>, val lists: List<AccessibilityNodeInfoCompat>)

  /** The next (or the previous) element of the keyboard panel from [pivot], or null when the usual order must be used. */
  @JvmStatic
  fun target(
    service: AccessibilityService,
    pivot: AccessibilityNodeInfoCompat,
    forward: Boolean,
  ): AccessibilityNodeInfoCompat? {
    try {
      if (pivot.window?.type != AccessibilityWindowInfoCompat.TYPE_INPUT_METHOD) return null
      val panel = read(service) ?: return null
      val ordered = byScreen(panel.items)
      val at = ordered.indexOfFirst { it.node == pivot }
      if (at < 0) {
        NikaDiag.log("nav", "keyboard panel: the focused element is not in the panel: " + label(pivot))
        return null
      }
      val nextIndex = at + (if (forward) 1 else -1)
      val next = ordered.getOrNull(nextIndex)?.node
      val list = listHolding(pivot, panel.lists)
      if (list != null && (next == null || !inside(next, list))) {
        // The end of the visible part of the list: scroll it and go to the first record that came into view.
        val fresh = scrollAndFind(service, list, ordered, forward)
        if (fresh != null) return fresh
      }
      NikaDiag.log(
        "nav",
        "keyboard panel: " + label(pivot) + " -> " + (next?.let { label(it) } ?: "nothing") + ", " + ordered.size + " elements",
      )
      return next
    } catch (e: Exception) {
      NikaDiag.log("nav", "keyboard panel: " + e)
      return null
    }
  }

  private fun read(service: AccessibilityService): Panel? {
    val windows = service.windows ?: return null
    val items = ArrayList<Item>()
    val lists = ArrayList<AccessibilityNodeInfoCompat>()
    var seen = 0
    for (w in windows) {
      if (w.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
      val raw = w.root ?: continue
      val stack = ArrayList<AccessibilityNodeInfoCompat>()
      stack.add(AccessibilityNodeInfoCompat.wrap(raw))
      while (stack.isNotEmpty() && seen < MAX_NODES) {
        val n = stack.removeAt(stack.size - 1)
        seen++
        if (n.className?.toString()?.contains("RecyclerView") == true) lists.add(n)
        if (AccessibilityNodeInfoUtils.isVisible(n) && AccessibilityNodeInfoUtils.shouldFocusNode(n)) {
          val r = Rect()
          n.getBoundsInScreen(r)
          if (!r.isEmpty) items.add(Item(n, r))
        }
        for (i in n.childCount - 1 downTo 0) {
          val c = n.getChild(i)
          if (c != null) stack.add(c)
        }
      }
    }
    if (lists.isEmpty() || items.size < 2) return null
    return Panel(items, lists)
  }

  /** The list (of [lists]) that holds [node], or null. */
  private fun listHolding(node: AccessibilityNodeInfoCompat, lists: List<AccessibilityNodeInfoCompat>): AccessibilityNodeInfoCompat? {
    var p: AccessibilityNodeInfoCompat? = node.parent
    var depth = 0
    while (p != null && depth < 30) {
      if (lists.any { it == p }) return p
      p = p.parent
      depth++
    }
    return null
  }

  private fun inside(node: AccessibilityNodeInfoCompat, list: AccessibilityNodeInfoCompat): Boolean {
    var p: AccessibilityNodeInfoCompat? = node.parent
    var depth = 0
    while (p != null && depth < 30) {
      if (p == list) return true
      p = p.parent
      depth++
    }
    return false
  }

  /**
   * Scrolls [list] one page and waits a little for the new records. Returns the first record that was not visible
   * before (the last one when going back), or null when the list did not move.
   */
  private fun scrollAndFind(
    service: AccessibilityService,
    list: AccessibilityNodeInfoCompat,
    before: List<Item>,
    forward: Boolean,
  ): AccessibilityNodeInfoCompat? {
    val action =
      if (forward) AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD
      else AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD
    if (list.actionList.none { it.id == action.id }) {
      NikaDiag.log("nav", "keyboard panel: the list cannot scroll " + (if (forward) "forward" else "back"))
      return null
    }
    // The list reuses its rows for new records, so a record is known by its words, not by the row.
    val old = before.filter { inside(it.node, list) }.map { key(it.node) }.toHashSet()
    if (!list.performAction(action.id)) {
      NikaDiag.log("nav", "keyboard panel: the list did not scroll")
      return null
    }
    val until = SystemClock.uptimeMillis() + SCROLL_WAIT_MS
    while (SystemClock.uptimeMillis() < until) {
      SystemClock.sleep(60)
      val panel = read(service) ?: continue
      val records = byScreen(panel.items).filter { item -> panel.lists.any { inside(item.node, it) } }
      val fresh = records.filter { item -> key(item.node) !in old }
      if (fresh.isNotEmpty()) {
        val pick = if (forward) fresh.first() else fresh.last()
        NikaDiag.log("nav", "keyboard panel: the list scrolled, next: " + label(pick.node))
        return pick.node
      }
    }
    NikaDiag.log("nav", "keyboard panel: nothing new after scrolling")
    return null
  }

  private fun key(n: AccessibilityNodeInfoCompat): String =
    (n.contentDescription ?: n.text ?: "").toString().ifEmpty { "#" + n.hashCode() }

  private fun label(n: AccessibilityNodeInfoCompat): String {
    val t = n.contentDescription ?: n.text ?: n.viewIdResourceName ?: n.className ?: ""
    return t.toString().take(40)
  }

  /** Rows from the top to the bottom, in a row from the left to the right. */
  private fun byScreen(items: List<Item>): List<Item> {
    val sorted = items.sortedWith(compareBy({ it.rect.top }, { it.rect.left }))
    val rows = ArrayList<MutableList<Item>>()
    var rowTop = 0
    var rowHeight = 1
    for (it in sorted) {
      if (rows.isEmpty() || it.rect.top - rowTop > rowHeight / 2) {
        rows.add(ArrayList())
        rowTop = it.rect.top
        rowHeight = maxOf(1, it.rect.height())
      }
      rows[rows.size - 1].add(it)
    }
    val result = ArrayList<Item>()
    for (row in rows) result.addAll(row.sortedBy { it.rect.left })
    return result
  }
}
