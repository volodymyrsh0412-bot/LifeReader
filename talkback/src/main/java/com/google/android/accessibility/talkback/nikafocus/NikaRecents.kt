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

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.accessibility.talkback.focusmanagement.TraversalTreeCache
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika 844: the screen of the recent apps. Under the cards of the apps some phones (OnePlus) have a row of their icons. The row
 * moves together with the cards and does not tell the screen reader that it has moved, so a swipe from the last icon was
 * silent for a second, and then the focus could go back. Here is what Nika knows about this screen: is it open, how many apps
 * there are, and which items are the icons of the row.
 */
object NikaRecents {
  /** How long the new icons are waited for after the row was moved. */
  const val WAIT_MS = 900L
  const val STEP_MS = 50L
  private const val AFTER_PAGE_MS = 150L
  private const val JUST_OPENED_MS = 2500L
  private const val OWN_FOCUS_MS = 1500L

  private var home = ""
  private var openedAt = 0L
  private var total = 0
  private var pageAt = 0L
  private var movedAt = 0L

  private fun now() = SystemClock.uptimeMillis()

  @JvmStatic fun isOpen(): Boolean = home.isNotEmpty()

  /** Called for every event before anything else sees it. */
  @JvmStatic
  fun onEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val type = event.eventType
    if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && (home.isEmpty() || type != AccessibilityEvent.TYPE_ANNOUNCEMENT)) return
    val app = event.packageName?.toString() ?: return
    if (type == AccessibilityEvent.TYPE_ANNOUNCEMENT) {
      if (app == home) page(event.text.joinToString(" "))
      return
    }
    val name = event.className?.toString() ?: return
    when {
      name.endsWith("RecentsActivity") -> {
        // The event comes twice at every opening.
        if (home.isEmpty() || now() - openedAt > 1000L) {
          openedAt = now()
          total = 0
          pageAt = 0L
          NikaDiag.log("recents", "opened, $app")
        }
        home = app
      }
      // Parts of windows, the keyboard and the bars of the phone do not close this screen.
      home.isEmpty() || name.startsWith("android.") || app == "com.android.systemui" || app == "android" -> {}
      else -> {
        NikaDiag.log("recents", "closed after " + (now() - openedAt) + " ms, now on the screen: $app")
        home = ""
      }
    }
  }

  /** The phone says "Page 3 of 7" when the cards have stopped: the last number is how many apps there are. */
  internal fun page(text: String) {
    val numbers = Regex("\\d+").findAll(text).mapNotNull { it.value.toIntOrNull() }.toList()
    if (numbers.size != 2) return
    pageAt = now()
    total = numbers.max()
  }

  /** An icon of the row; the cards of the apps and their buttons have other classes. */
  @JvmStatic
  fun isIcon(node: AccessibilityNodeInfoCompat?): Boolean =
    node != null &&
      home.isNotEmpty() &&
      node.packageName?.toString() == home &&
      node.className?.toString() == "android.view.View" &&
      node.isVisibleToUser &&
      !node.contentDescription.isNullOrBlank()

  /** The names of the icons that are on the screen now. */
  @JvmStatic
  fun icons(root: AccessibilityNodeInfoCompat?): List<String> {
    val found = ArrayList<String>()
    val queue = ArrayDeque<AccessibilityNodeInfoCompat>()
    root?.let { queue.add(it) }
    var seen = 0
    while (queue.isNotEmpty() && seen++ < 300) {
      val n = queue.removeFirst()
      if (isIcon(n)) found.add(n.contentDescription.toString())
      for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
    }
    return found
  }

  /** True when every app has its icon on the screen: there is nothing to move the row for. */
  @JvmStatic
  fun allShown(list: AccessibilityNodeInfoCompat, icons: Int): Boolean {
    val info = list.collectionInfo
    val told = if (info == null) 0 else maxOf(info.rowCount, 1) * maxOf(info.columnCount, 1)
    // What the list says of itself is believed only when it agrees with the row.
    val all = icons > 0 && (if (total > 0) total <= icons else told == icons)
    NikaDiag.log("recents", "the edge of the row: icons $icons, pages $total, the list says $told" + (if (all) ", the focus goes on" else ", the row is moved"))
    return all
  }

  /** The swipe has moved the row: until the new icon is found, the phone must not take the focus to another app. */
  @JvmStatic
  fun moved() {
    movedAt = now()
  }

  /** True when the cards have stopped after the move that began at [start]. */
  @JvmStatic fun stopped(start: Long): Boolean = pageAt >= start && now() - pageAt >= AFTER_PAGE_MS

  /** True while the input focus, which the phone moves by itself here, must not take the focus of Nika with it. */
  @JvmStatic fun ownsFocus(): Boolean = home.isNotEmpty() && now() - movedAt < OWN_FOCUS_MS

  /** True right after the opening: the focus then belongs on a card, not on the icon that was chosen the last time. */
  @JvmStatic fun startsAnew(node: AccessibilityNodeInfoCompat?): Boolean = now() - openedAt < JUST_OPENED_MS && isIcon(node)

  /** The root of the window as it is now, not as it was remembered before the move. */
  @JvmStatic
  fun freshRoot(service: AccessibilityService): AccessibilityNodeInfoCompat? {
    TraversalTreeCache.clear("the recent apps move")
    val root = service.rootInActiveWindow ?: return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) service.clearCachedSubtree(root)
    root.refresh()
    return if (root.packageName?.toString() == home) AccessibilityNodeInfoCompat.wrap(root) else null
  }
}
