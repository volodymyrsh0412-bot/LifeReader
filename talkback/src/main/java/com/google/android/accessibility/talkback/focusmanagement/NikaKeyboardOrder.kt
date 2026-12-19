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
 */
object NikaKeyboardOrder {
  private const val MAX_NODES = 500

  private class Item(val node: AccessibilityNodeInfoCompat, val rect: Rect)

  /** The next (or the previous) element of the keyboard panel from [pivot], or null when the usual order must be used. */
  @JvmStatic
  fun target(
    service: AccessibilityService,
    pivot: AccessibilityNodeInfoCompat,
    forward: Boolean,
  ): AccessibilityNodeInfoCompat? {
    try {
      if (pivot.window?.type != AccessibilityWindowInfoCompat.TYPE_INPUT_METHOD) return null
      val windows = service.windows ?: return null
      val items = ArrayList<Item>()
      var hasList = false
      var seen = 0
      for (w in windows) {
        if (w.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
        val raw = w.root ?: continue
        val stack = ArrayList<AccessibilityNodeInfoCompat>()
        stack.add(AccessibilityNodeInfoCompat.wrap(raw))
        while (stack.isNotEmpty() && seen < MAX_NODES) {
          val n = stack.removeAt(stack.size - 1)
          seen++
          if (n.className?.toString()?.contains("RecyclerView") == true) hasList = true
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
      if (!hasList || items.size < 2) return null
      val ordered = byScreen(items)
      val at = ordered.indexOfFirst { it.node == pivot }
      if (at < 0) return null
      val next = at + (if (forward) 1 else -1)
      if (next !in ordered.indices) return null
      NikaDiag.log("nav", "keyboard panel with a list: by the screen, " + ordered.size + " elements")
      return ordered[next].node
    } catch (e: Exception) {
      return null
    }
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
