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
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat

/**
 * Nika: a name for a button that the app left without a label. The name is taken from the first
 * source that has one: what the person typed (or Nika learned from the screen that the button
 * opened) and remembered, the text of the children, a text beside it, other data of the element
 * (can be switched off) and a word in its identifier. When there is none, Nika says that the element
 * has no label, its place among the same elements, and once tells that it can be named. It only works
 * where Nika would say "Unlabelled", so the speech of the other elements does not change.
 */
object NikaAutoLabel {
  const val PREF_ON = "nika_autolabel_on"
  const val PREF_EXTRA = "nika_autolabel_extra"
  private const val MEMORY = "nika_autolabel_mem"
  private val logged = HashSet<String>()

  @Volatile private var pendingKey: String? = null
  @Volatile private var pendingPkg: String = ""
  @Volatile private var pendingTitle: String = ""
  @Volatile private var pendingTime = 0L
  @Volatile private var lastTitle: String = ""
  @Volatile private var lastHintTime = 0L

  /** The name for [node], or null when the setting is off. */
  @JvmStatic
  fun label(
    context: Context,
    node: AccessibilityNodeInfoCompat,
    unlabelled: String,
    hint: String,
    positionFormat: String,
  ): CharSequence? {
    try {
      val prefs = SharedPreferencesUtils.getSharedPreferences(context)
      if (!prefs.getBoolean(PREF_ON, true)) return null
      val key = keyOf(node)
      val saved = memory(context).getString(key, null)
      if (!saved.isNullOrEmpty()) return saved
      fromChildren(node)?.let { return found(key, "children", it) }
      fromNeighbour(node)?.let { return found(key, "neighbour", it) }
      if (prefs.getBoolean(PREF_EXTRA, true)) {
        fromExtra(node)?.let { return found(key, "other data of the element", it) }
      }
      fromId(node.viewIdResourceName)?.let { return found(key, "identifier", it) }
      return unnamed(context, key, node, unlabelled, hint, positionFormat)
    } catch (e: RuntimeException) {
      return null
    }
  }

  private fun found(key: String, how: String, text: String): String {
    if (logged.add("f|" + key)) NikaDiag.log("autolabel", "name from the " + how + ": " + text)
    return text
  }

  /** "No label, 3 of 5" and, once for the element, a hint that it can be named. */
  private fun unnamed(
    context: Context,
    key: String,
    node: AccessibilityNodeInfoCompat,
    unlabelled: String,
    hint: String,
    positionFormat: String,
  ): String {
    val sb = StringBuilder(unlabelled)
    var index = 0
    var count = 0
    val parent = node.parent
    if (parent != null) {
      for (i in 0 until parent.childCount) {
        val c = parent.getChild(i) ?: continue
        if (c.className == node.className && (c.isClickable || c.isFocusable)) {
          count++
          if (c == node) index = count
        }
      }
    }
    if (count > 1 && index > 0) sb.append(", ").append(String.format(positionFormat, index, count))
    val mem = memory(context)
    val now = SystemClock.elapsedRealtime()
    if (!mem.getBoolean("h|" + key, false) && now - lastHintTime > 20000) {
      mem.edit().putBoolean("h|" + key, true).apply()
      lastHintTime = now
      sb.append(". ").append(hint)
    }
    if (logged.add("d|" + key)) {
      val r = Rect()
      node.getBoundsInScreen(r)
      NikaDiag.log(
        "autolabel",
        "no name: class=" + node.className + ", id=" + node.viewIdResourceName + ", bounds=" + r.toShortString() +
          ", clickable=" + node.isClickable + ", children=" + node.childCount +
          ", parent=" + (parent?.className ?: "none") + ", place=" + index + "/" + count,
      )
    }
    return sb.toString()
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

  /**
   * Learns a name from the screen that a button opens: the person presses an element without a label,
   * and the next window of the same app has a title that is new and is not the name of the app.
   */
  @JvmStatic
  fun onEvent(context: Context, e: AccessibilityEvent?) {
    if (e == null) return
    try {
      val now = SystemClock.elapsedRealtime()
      when (e.eventType) {
        AccessibilityEvent.TYPE_VIEW_CLICKED -> {
          val src = e.source
          pendingKey = null
          if (src == null) return
          val n = AccessibilityNodeInfoCompat.wrap(src)
          val key = keyOf(n)
          if (own(n) == null && fromChildren(n) == null && saved(context, key).isEmpty()) {
            pendingKey = key
            pendingPkg = e.packageName?.toString() ?: ""
            pendingTitle = lastTitle
            pendingTime = now
          }
        }
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
          val title = e.text?.joinToString(" ")?.trim() ?: ""
          val key = pendingKey
          if (key != null && now - pendingTime < 3000 && title.isNotEmpty() && title != pendingTitle &&
            (e.packageName?.toString() ?: "") == pendingPkg && usableTitle(context, title, pendingPkg)
          ) {
            if (saved(context, key).isEmpty()) {
              remember(context, key, title)
              NikaDiag.log("autolabel", "name from the screen that the button opened: " + title)
            }
            pendingKey = null
          }
          if (title.isNotEmpty() && (e.packageName?.toString() ?: "") != "com.android.systemui") lastTitle = title
        }
      }
    } catch (ex: RuntimeException) {
      // skip
    }
  }

  private fun usableTitle(context: Context, title: String, pkg: String): Boolean {
    if (title.length > 40) return false
    if (title.contains('.') && !title.contains(' ')) return false // a class name
    try {
      val pm = context.packageManager
      val appName = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
      if (title.equals(appName, ignoreCase = true)) return false
    } catch (ex: Exception) {
      // skip
    }
    return true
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

  /** Other data that an app may fill: the tooltip, the hint, the title of the pane, the element that labels this one. */
  private fun fromExtra(node: AccessibilityNodeInfoCompat): String? {
    val list = ArrayList<CharSequence?>()
    try { list.add(node.tooltipText) } catch (e: RuntimeException) { }
    try { list.add(node.hintText) } catch (e: RuntimeException) { }
    try { list.add(node.paneTitle) } catch (e: RuntimeException) { }
    try { list.add(own(node.labeledBy)) } catch (e: RuntimeException) { }
    for (v in list) {
      val s = v?.toString()?.trim()
      if (!s.isNullOrEmpty()) return s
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
