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

package com.google.android.accessibility.utils

import android.content.Context
import android.graphics.Rect
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat

/**
 * Nika: a name for a button that the app left without a label. The name is taken from the first
 * source that has one: what the person typed and Nika remembered, the text of the children of the
 * element, a text next to it, a word in its identifier. It only works where Nika would say
 * "Unlabelled", so the speech of the other elements does not change.
 */
object NikaAutoLabel {
  const val PREF_ON = "nika_autolabel_on"
  private const val MEMORY = "nika_autolabel_mem"
  private val dumped = HashSet<String>()

  /** The name for [node], or null when there is none. */
  @JvmStatic
  fun label(context: Context, node: AccessibilityNodeInfoCompat): CharSequence? {
    try {
      val prefs = SharedPreferencesUtils.getSharedPreferences(context)
      if (!prefs.getBoolean(PREF_ON, true)) return null
      val key = keyOf(node)
      val saved = memory(context).getString(key, null)
      if (!saved.isNullOrEmpty()) return saved
      val fromChildren = fromChildren(node)
      if (fromChildren != null) return found(key, "children", fromChildren)
      val fromNeighbour = fromNeighbour(node)
      if (fromNeighbour != null) return found(key, "neighbour", fromNeighbour)
      val fromId = fromId(node.viewIdResourceName)
      if (fromId != null) return found(key, "identifier", fromId)
      dump(key, node)
    } catch (e: RuntimeException) {
      // skip
    }
    return null
  }

  private fun found(key: String, how: String, text: String): String {
    if (dumped.add("f|" + key)) NikaDiag.log("autolabel", "name from the " + how + ": " + text)
    return text
  }

  private fun dump(key: String, node: AccessibilityNodeInfoCompat) {
    if (!dumped.add("d|" + key)) return
    val r = Rect()
    node.getBoundsInScreen(r)
    val parent = node.parent
    NikaDiag.log(
      "autolabel",
      "no name: class=" + node.className + ", id=" + node.viewIdResourceName + ", bounds=" + r.toShortString() +
        ", clickable=" + node.isClickable + ", children=" + node.childCount +
        ", parent=" + (parent?.className ?: "none") + ", parentChildren=" + (parent?.childCount ?: 0),
    )
  }

  /** The key of an element: the app, the identifier, the class and the place on the screen. */
  @JvmStatic
  fun keyOf(node: AccessibilityNodeInfoCompat): String {
    val r = Rect()
    node.getBoundsInScreen(r)
    return (node.packageName?.toString() ?: "") + "|" + (node.viewIdResourceName ?: "") + "|" + node.className + "|" +
      (r.left / 16) + "," + (r.top / 16) + "," + (r.right / 16) + "," + (r.bottom / 16)
  }

  private fun memory(context: Context) =
    (context.applicationContext ?: context).getSharedPreferences(MEMORY, Context.MODE_PRIVATE)

  @JvmStatic fun saved(context: Context, key: String): String = memory(context).getString(key, "") ?: ""

  /** Remembers the name that the person typed; an empty name forgets it. */
  @JvmStatic
  fun remember(context: Context, key: String, name: String) {
    val e = memory(context).edit()
    if (name.isBlank()) e.remove(key) else e.putString(key, name.trim())
    e.apply()
  }

  private fun own(n: AccessibilityNodeInfoCompat?): String? {
    if (n == null) return null
    val t = n.text?.toString()?.trim()
    if (!t.isNullOrEmpty()) return t
    val d = n.contentDescription?.toString()?.trim()
    return if (d.isNullOrEmpty()) null else d
  }

  private fun fromChildren(node: AccessibilityNodeInfoCompat): String? {
    val parts = ArrayList<String>()
    collect(node, 0, parts)
    if (parts.isEmpty()) return null
    return parts.take(3).joinToString(", ")
  }

  private fun collect(node: AccessibilityNodeInfoCompat, depth: Int, out: MutableList<String>) {
    if (depth >= 3 || out.size >= 3) return
    for (i in 0 until node.childCount) {
      val c = node.getChild(i) ?: continue
      val t = own(c)
      if (t != null) out.add(t) else collect(c, depth + 1, out)
      if (out.size >= 3) return
    }
  }

  /** A text beside the element, only when the parent is small: a button and its caption. */
  private fun fromNeighbour(node: AccessibilityNodeInfoCompat): String? {
    val parent = node.parent ?: return null
    if (parent.childCount > 4) return null
    for (i in 0 until parent.childCount) {
      val c = parent.getChild(i) ?: continue
      if (c == node || c.isClickable) continue
      val t = own(c)
      if (t != null) return t
    }
    return null
  }

  /** A word from an identifier such as "btn_open_profile"; identifiers like "a1b2" are skipped. */
  @JvmStatic
  fun fromId(id: String?): String? {
    val raw = id?.substringAfter('/', "") ?: return null
    if (raw.isEmpty()) return null
    val spaced = raw.replace(Regex("([a-z])([A-Z])"), "$1 $2").replace('_', ' ').replace('-', ' ').lowercase().trim()
    val drop = setOf("btn", "button", "iv", "img", "image", "ic", "icon", "tv", "view", "fab", "layout", "container", "ib", "item")
    val parts = spaced.split(' ').filter { it.isNotEmpty() && it !in drop }
    if (parts.isEmpty()) return null
    val vowels = "aeiouyаеєиіїоуюя"
    if (parts.any { p -> p.length < 3 || !p.all { it.isLetter() } || p.none { it in vowels } }) return null
    return parts.joinToString(" ")
  }
}
