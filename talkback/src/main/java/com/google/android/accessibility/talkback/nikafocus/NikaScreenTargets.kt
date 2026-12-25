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

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nika (version 143): things for the screens that have no accessible elements.
 *
 * - "Screen grid": the screen is covered with cells (3x3 to 8x8) that are elements; a double tap on a cell taps the app
 *   at its middle. A long press (double tap and hold) on a cell gives it a name: the named points of the app are the
 *   first elements of the grid. "Size of the grid" changes the cells; the action again closes the grid.
 * - "Recognized elements of the screen": the lines of text that the offline recognition finds on the screen become
 *   elements in their places, instead of the elements of the app; a double tap taps the app there.
 * - "Enter a value": the focused slider gets the value in percent.
 * - "Clear the clipboard" as a step of the macros (the action itself is in NikaExtras since version 106).
 */
object NikaScreenTargets {
  const val GRID = "nika_screen_grid"
  const val OCR = "nika_screen_ocr_elements"
  const val SET_VALUE = "nika_set_value"
  const val VERT_DOWN = "nika_vert_down"
  const val VERT_UP = "nika_vert_up"
  /** Version 148: turns "Vertical navigation always" on and off (an action for a gesture or a key). */
  const val VERT_TOGGLE = "nika_vert_toggle"
  /** Version 148: the switch "Vertical navigation always" (Navigation settings). */
  const val PREF_VERT_ALWAYS = "nika_vert_always"

  private const val PREF_SIZE = "nika_grid_size"
  private const val PREF_POINTS = "nika_grid_points"
  private val SIZES = intArrayOf(3, 4, 5, 6, 8)

  private val handler = Handler(Looper.getMainLooper())
  private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nika-targets").apply { isDaemon = true } }

  private class Target(val rect: Rect, val label: String, val point: String? = null, val control: (() -> Unit)? = null)

  private var overlay: FrameLayout? = null
  private var mode = ""
  private var pkg = ""

  @JvmStatic
  fun isAction(value: String?): Boolean = value == GRID || value == OCR || value == SET_VALUE || value == VERT_DOWN || value == VERT_UP || value == VERT_TOGGLE

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    try {
      when (value) {
        GRID, OCR -> {
          if (overlay != null) {
            val was = mode
            close(service)
            if (was == value) {
              say(service, service.getString(R.string.nika_tg_closed))
              return true
            }
          }
          pkg = appPackage(service)
          if (value == GRID) showGrid(service) else recognize(service)
        }
        SET_VALUE -> setValue(service)
        VERT_DOWN -> vertical(service, true)
        VERT_UP -> vertical(service, false)
        VERT_TOGGLE -> toggleVerticalAlways(service)
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("targets", value + " failed: " + e)
    }
    return true
  }

  // ---------------------------------------------------------------- common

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

  private fun appPackage(service: TalkBackService): String =
    try {
      service.rootInActiveWindow?.packageName?.toString().orEmpty()
    } catch (e: RuntimeException) {
      ""
    }

  @Suppress("DEPRECATION")
  private fun screen(service: TalkBackService): Rect {
    val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return Rect(wm.maximumWindowMetrics.bounds)
    val dm = DisplayMetrics()
    wm.defaultDisplay.getRealMetrics(dm)
    return Rect(0, 0, dm.widthPixels, dm.heightPixels)
  }

  private fun close(service: TalkBackService) {
    val v = overlay ?: return
    overlay = null
    mode = ""
    try {
      (service.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v)
    } catch (e: RuntimeException) {
      // already gone
    }
  }

  /** The overlay with one element per target, each in its place on the screen. */
  private fun show(service: TalkBackService, what: String, targets: List<Target>) {
    close(service)
    val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val root = FrameLayout(service)
    root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    val lp =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
      )
    lp.gravity = Gravity.TOP or Gravity.START
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
    wm.addView(root, lp)
    overlay = root
    mode = what
    // The places are counted from the window; it may start below the status bar on some phones.
    root.post {
      val loc = IntArray(2)
      root.getLocationOnScreen(loc)
      for (t in targets) {
        val v = View(service)
        v.contentDescription = t.label
        v.isFocusable = true
        v.isClickable = true
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        v.setOnClickListener {
          val c = t.control
          if (c != null) c() else activate(service, t)
        }
        if (t.control == null && what == GRID) {
          v.isLongClickable = true
          v.setOnLongClickListener {
            if (t.point != null) forget(service, t) else name(service, t)
            true
          }
        }
        val p = FrameLayout.LayoutParams(t.rect.width().coerceAtLeast(8), t.rect.height().coerceAtLeast(8))
        p.leftMargin = t.rect.left - loc[0]
        p.topMargin = t.rect.top - loc[1]
        root.addView(v, p)
      }
    }
  }

  private fun activate(service: TalkBackService, t: Target) {
    close(service)
    NikaDiag.log("targets", "tap \"" + t.label + "\" at " + t.rect.centerX() + "," + t.rect.centerY())
    handler.postDelayed({ tap(service, t.rect.exactCenterX(), t.rect.exactCenterY()) }, 250L)
  }

  /** A real tap for the app: the place is a pass-through region (Android 11+) or the exploration is off for a moment. */
  private fun tap(service: TalkBackService, x: Float, y: Float) {
    val display = Display.DEFAULT_DISPLAY
    var region = false
    var noExplore = false
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val r = Region((x - 40).toInt(), (y - 40).toInt(), (x + 40).toInt(), (y + 40).toInt())
        service.setTouchExplorationPassthroughRegion(display, r)
        service.setGestureDetectionPassthroughRegion(display, r)
        region = true
      } else {
        val info = service.serviceInfo
        if (info != null && (info.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE) != 0) {
          info.flags = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE.inv()
          service.serviceInfo = info
          noExplore = true
        }
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("targets", "direct tap not prepared: " + e)
    }
    val restore = Runnable {
      try {
        if (region && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          service.setTouchExplorationPassthroughRegion(display, Region())
          service.setGestureDetectionPassthroughRegion(display, Region())
        }
        if (noExplore) {
          val info = service.serviceInfo
          if (info != null) {
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
            service.serviceInfo = info
          }
        }
      } catch (e: RuntimeException) {
        // skip
      }
    }
    handler.postDelayed({
      val path = Path()
      path.moveTo(x, y)
      try {
        service.dispatchGesture(
          GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 60L)).build(),
          null,
          null,
        )
      } catch (e: RuntimeException) {
        NikaDiag.log("targets", "tap failed: " + e)
      }
      handler.postDelayed(restore, 500L)
    }, 150L)
  }

  private fun dialogContext(service: TalkBackService): Context =
    ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)

  private fun showDialog(d: AlertDialog) {
    d.window?.let { com.google.android.accessibility.utils.widget.DialogUtils.setWindowTypeToDialog(it) }
    d.show()
  }

  // ---------------------------------------------------------------- grid

  private fun size(service: TalkBackService): Int {
    val n =
      try {
        SharedPreferencesUtils.getSharedPreferences(service).getInt(PREF_SIZE, 4)
      } catch (e: ClassCastException) {
        4
      }
    return if (n in SIZES) n else 4
  }

  private fun points(service: TalkBackService): JSONArray {
    val all =
      try {
        JSONObject(SharedPreferencesUtils.getSharedPreferences(service).getString(PREF_POINTS, "{}") ?: "{}")
      } catch (e: Exception) {
        JSONObject()
      }
    return all.optJSONArray(pkg) ?: JSONArray()
  }

  private fun savePoints(service: TalkBackService, list: JSONArray) {
    val prefs = SharedPreferencesUtils.getSharedPreferences(service)
    val all =
      try {
        JSONObject(prefs.getString(PREF_POINTS, "{}") ?: "{}")
      } catch (e: Exception) {
        JSONObject()
      }
    if (list.length() == 0) all.remove(pkg) else all.put(pkg, list)
    prefs.edit().putString(PREF_POINTS, all.toString()).apply()
  }

  private fun showGrid(service: TalkBackService) {
    val scr = screen(service)
    val n = size(service)
    val targets = ArrayList<Target>()
    val cw = scr.width() / n
    val ch = scr.height() / n
    // controls first: close and size
    targets.add(Target(Rect(0, 0, cw, ch / 3), service.getString(R.string.nika_tg_close), control = {
      close(service)
      say(service, service.getString(R.string.nika_tg_closed))
    }))
    targets.add(Target(Rect(cw, 0, 2 * cw, ch / 3), service.getString(R.string.nika_tg_size, n, n), control = {
      val next = SIZES[(SIZES.indexOf(n) + 1) % SIZES.size]
      SharedPreferencesUtils.getSharedPreferences(service).edit().putInt(PREF_SIZE, next).apply()
      showGrid(service)
      say(service, service.getString(R.string.nika_tg_size, next, next))
    }))
    // the named points of this app
    val pts = points(service)
    val half = (minOf(cw, ch) / 4).coerceAtLeast(12)
    for (i in 0 until pts.length()) {
      val o = pts.optJSONObject(i) ?: continue
      val x = (o.optDouble("x", 0.5) * scr.width()).toInt()
      val y = (o.optDouble("y", 0.5) * scr.height()).toInt()
      val name = o.optString("n", "")
      targets.add(Target(Rect(x - half, y - half, x + half, y + half), service.getString(R.string.nika_tg_point, name), point = name))
    }
    for (r in 0 until n) {
      for (c in 0 until n) {
        val rect = Rect(c * cw, r * ch, if (c == n - 1) scr.right else (c + 1) * cw, if (r == n - 1) scr.bottom else (r + 1) * ch)
        targets.add(Target(rect, service.getString(R.string.nika_tg_cell, r * n + c + 1, r + 1, c + 1)))
      }
    }
    show(service, GRID, targets)
    say(service, service.getString(R.string.nika_tg_grid_open, n, n, pts.length()))
  }

  private fun name(service: TalkBackService, t: Target) {
    val edit = EditText(dialogContext(service))
    edit.inputType = InputType.TYPE_CLASS_TEXT
    val d =
      AlertDialog.Builder(dialogContext(service))
        .setTitle(R.string.nika_tg_name_title)
        .setView(edit)
        .setPositiveButton(android.R.string.ok) { _, _ ->
          val name = edit.text.toString().trim()
          if (name.isNotEmpty()) {
            val scr = screen(service)
            val list = points(service)
            list.put(
              JSONObject()
                .put("n", name)
                .put("x", t.rect.exactCenterX().toDouble() / scr.width())
                .put("y", t.rect.exactCenterY().toDouble() / scr.height())
            )
            savePoints(service, list)
            say(service, service.getString(R.string.nika_tg_saved, name))
            if (mode == GRID) showGrid(service)
          }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .create()
    showDialog(d)
  }

  private fun forget(service: TalkBackService, t: Target) {
    val d =
      AlertDialog.Builder(dialogContext(service))
        .setTitle(service.getString(R.string.nika_tg_point, t.point))
        .setMessage(R.string.nika_tg_forget)
        .setPositiveButton(android.R.string.ok) { _, _ ->
          val list = points(service)
          val left = JSONArray()
          for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            if (o.optString("n") != t.point) left.put(o)
          }
          savePoints(service, left)
          say(service, service.getString(R.string.nika_tg_forgotten, t.point))
          if (mode == GRID) showGrid(service)
        }
        .setNegativeButton(android.R.string.cancel, null)
        .create()
    showDialog(d)
  }

  // ---------------------------------------------------------------- recognized elements

  private fun recognize(service: TalkBackService) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      say(service, service.getString(R.string.nika_tg_old_android))
      return
    }
    say(service, service.getString(R.string.nika_tg_recognizing))
    try {
      service.takeScreenshot(
        Display.DEFAULT_DISPLAY,
        worker,
        object : AccessibilityService.TakeScreenshotCallback {
          override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
            var lines: List<Pair<Rect, String>> = emptyList()
            var error: Exception? = null
            try {
              val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
              val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
              result.hardwareBuffer.close()
              if (soft != null) {
                lines = NikaOcr.lines(service, soft)
                soft.recycle()
              }
            } catch (e: Exception) {
              error = e
              NikaDiag.log("targets", "recognition failed: " + e)
            }
            val found = lines
            val err = error
            handler.post {
              if (found.isEmpty()) {
                say(service, if (err != null) service.getString(R.string.nika_tg_ocr_fail) else service.getString(R.string.nika_tg_nothing))
                return@post
              }
              val scr = screen(service)
              val targets = ArrayList<Target>()
              targets.add(Target(Rect(0, 0, scr.width() / 4, scr.height() / 30), service.getString(R.string.nika_tg_close), control = {
                close(service)
                say(service, service.getString(R.string.nika_tg_closed))
              }))
              for ((rect, text) in found.sortedWith(compareBy({ it.first.top / 20 }, { it.first.left }))) {
                targets.add(Target(rect, text))
              }
              show(service, OCR, targets)
              NikaDiag.log("targets", "recognized elements: " + found.size)
              say(service, service.getString(R.string.nika_tg_ocr_open, found.size))
            }
          }

          override fun onFailure(errorCode: Int) {
            NikaDiag.log("targets", "screenshot error " + errorCode)
            handler.post { say(service, service.getString(R.string.nika_tg_ocr_fail)) }
          }
        },
      )
    } catch (e: RuntimeException) {
      NikaDiag.log("targets", "screenshot failed: " + e)
      say(service, service.getString(R.string.nika_tg_ocr_fail))
    }
  }

  // ---------------------------------------------------------------- vertical navigation

  /**
   * Version 146: the element below or above the focused one (the same column), without the others of its row, as the
   * reading control "Vertical navigation" does, but as an action for a gesture or a key. When there is none, the list
   * is scrolled and the search is tried once more.
   */
  /**
   * The list (a scrollable container that scrolls up and down) that holds [n], or null.
   */
  private fun scrollList(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
    var p = n
    var depth = 0
    while (p != null && depth < 30) {
      val cls = p.className?.toString() ?: ""
      if (p.isScrollable && !cls.contains("Horizontal") && !cls.contains("ViewPager")) return p
      p = p.parent
      depth++
    }
    return null
  }

  /** Version 156: the biggest list on the screen that holds the point [x], [y] (for a focus on a floating view). */
  private fun listAt(root: AccessibilityNodeInfo, x: Int, y: Int): AccessibilityNodeInfo? {
    var found: AccessibilityNodeInfo? = null
    var area = 0L
    val r = Rect()
    val stack = ArrayDeque<AccessibilityNodeInfo>()
    stack.add(root)
    var count = 0
    while (stack.isNotEmpty() && count < 3000) {
      val n = stack.removeLast()
      count++
      for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
      val cls = n.className?.toString() ?: ""
      if (!n.isScrollable || !n.isVisibleToUser || cls.contains("Horizontal") || cls.contains("ViewPager")) continue
      n.getBoundsInScreen(r)
      val a = r.width().toLong() * r.height()
      if (r.contains(x, y) && a > area) {
        area = a
        found = n
      }
    }
    return found
  }

  /** True while the list can still scroll that way (it offers the scroll action). */
  private fun canScroll(list: AccessibilityNodeInfo, down: Boolean): Boolean =
    try {
      list.refresh()
      val id = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
      list.actionList.any { it.id == id }
    } catch (e: RuntimeException) {
      false
    }

  /**
   * Version 151: in a list (YouTube, the feeds) the item below or above that is not yet on the screen comes first: the
   * list scrolls and the next item gets the focus, instead of jumping out to the panel under the list. Out of the list
   * the focus goes only at the end of it (the list does not scroll any more).
   *
   * Version 156: older items (yesterday's messages in Telegram) are loaded by the app some time after the scroll. So
   * after a scroll that brought nothing new, the list is scrolled and searched again, up to 3 times (0.5, 1 and 1.5 s),
   * and "no items" is said only when the list cannot scroll any more. Only real items of the list count as its items:
   * a floating view over it (the date at the top of a chat in Telegram) is not, and from such a view the search starts
   * at the edge item of the list.
   */
  private fun vertical(
    service: TalkBackService,
    down: Boolean,
    again: Boolean = false,
    listRect: Rect? = null,
    tries: Int = 0,
    anchor: AccessibilityNodeInfo? = null,
  ) {
    var cur =
      try {
        if (anchor != null && anchor.refresh() && anchor.isVisibleToUser) anchor
        else service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      } catch (e: RuntimeException) {
        null
      }
    if (cur != null) {
      try {
        cur.refresh()
      } catch (e: RuntimeException) {
        // the old state
      }
    }
    val c = Rect()
    if (cur != null && cur.isVisibleToUser) {
      cur.getBoundsInScreen(c)
    } else if (again && listRect != null) {
      // The focused item went out of the screen with the scroll: start from the edge of the list.
      cur = null
      if (down) c.set(listRect.left, listRect.top - 2, listRect.right, listRect.top - 1)
      else c.set(listRect.left, listRect.bottom + 1, listRect.right, listRect.bottom + 2)
    } else if (cur == null) {
      say(service, service.getString(R.string.nika_tg_no_focus))
      return
    } else {
      cur.getBoundsInScreen(c)
    }
    val root =
      try {
        val wid = cur?.windowId ?: -1
        service.windows.firstOrNull { it.id == wid }?.root ?: service.rootInActiveWindow
      } catch (e: RuntimeException) {
        service.rootInActiveWindow
      } ?: return
    var list = scrollList(cur)
    var floating = false
    if (list == null && cur != null && !again) {
      // The focus is on a view floating over a list (not inside it): the list under it.
      list = listAt(root, c.centerX(), c.centerY())
      floating = list != null
    }
    val lr = Rect()
    if (list != null) list.getBoundsInScreen(lr) else if (listRect != null) lr.set(listRect)
    var best: AccessibilityNodeInfo? = null
    var bestScore = Long.MAX_VALUE
    var inside: AccessibilityNodeInfo? = null
    var insideScore = Long.MAX_VALUE
    // Version 158: small buttons of a card (in YouTube «Перейти до каналу», «Меню дій для відео») are passed by: from a
    // big item the next big item comes (the next video). From a small item (an icon among icons) nothing changes.
    val refW = if (!lr.isEmpty) lr.width() else c.width()
    val curSmall = c.width() < refW * SMALL_PART
    var insideBig: AccessibilityNodeInfo? = null
    var insideBigScore = Long.MAX_VALUE
    // From a floating view: the edge item of the list (the top one going up, the bottom one going down).
    var edgeItem: AccessibilityNodeInfo? = null
    var edgeY = 0
    val r = Rect()
    val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Boolean>>()
    stack.add(Pair(root, false))
    var count = 0
    while (stack.isNotEmpty() && count < 4000) {
      val (n, underParent) = stack.removeLast()
      count++
      val under = underParent || (list != null && n == list)
      for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(Pair(it, under)) }
      if (!n.isVisibleToUser || (cur != null && n == cur) || (list != null && n == list)) continue
      val speaks = n.isFocusable || n.isClickable || n.isLongClickable || !n.text.isNullOrEmpty() || !n.contentDescription.isNullOrEmpty()
      if (!speaks) continue
      n.getBoundsInScreen(r)
      if (r.isEmpty) continue
      if (floating && under && (edgeItem == null || (if (down) r.bottom > edgeY else r.top < edgeY))) {
        edgeItem = n
        edgeY = if (down) r.bottom else r.top
      }
      if (r.contains(c) || c.contains(r)) continue
      val tol = (c.height() / 4).coerceAtLeast(4)
      val beyond = if (down) r.top >= c.bottom - tol else r.bottom <= c.top + tol
      if (!beyond) continue
      // the same column: the ranges across overlap
      val overlap = minOf(r.right, c.right) - maxOf(r.left, c.left)
      if (overlap <= 0) continue
      val dy = if (down) (r.top - c.bottom).toLong() else (c.top - r.bottom).toLong()
      val dx = kotlin.math.abs(r.centerX() - c.centerX()).toLong()
      val score = dy.coerceAtLeast(0) * 4 + dx
      if (score < bestScore) {
        bestScore = score
        best = n
      }
      val inList = if (list != null) under else (!lr.isEmpty && lr.contains(r))
      if (inList && score < insideScore) {
        insideScore = score
        inside = n
      }
      val smallButton =
        ((n.isClickable || n.isFocusable) && r.width() < refW * SMALL_PART && r.height() < refW * SMALL_PART) ||
          buttonRow(n)
      if (inList && !smallButton && score < insideBigScore) {
        insideBigScore = score
        insideBig = n
      }
    }
    if (floating && edgeItem != null) {
      // Start again from the real item at the edge of the list.
      NikaDiag.log("targets", "vertical " + (if (down) "down" else "up") + ": from a floating view to the edge of the list")
      vertical(service, down, false, null, 0, edgeItem)
      return
    }
    if (!curSmall && inside != null && insideBig != inside) {
      NikaDiag.log("targets", "vertical " + (if (down) "down" else "up") + ": small buttons or a row of buttons passed by")
      // Only small buttons are left on the screen: the list scrolls first (the next big item is below them).
      inside = if (insideBig == null && list != null && tries < SCROLL_DELAYS.size) null else (insideBig ?: inside)
    }
    val target: AccessibilityNodeInfo? =
      when {
        inside != null -> inside
        // The item below is outside the list: first try to scroll the list (and wait for the loaded items).
        list != null && tries < SCROLL_DELAYS.size -> {
          val ok =
            try {
              list.performAction(if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            } catch (e: RuntimeException) {
              false
            }
          if (ok || (tries > 0 && canScroll(list, down))) {
            NikaDiag.log(
              "targets",
              "vertical " + (if (down) "down" else "up") + ": " + (if (ok) "the list scrolls" else "waiting for the list") +
                ", try " + (tries + 1),
            )
            val keep = Rect(lr)
            val next = if (cur != null && scrollList(cur) != null) cur else anchor
            handler.postDelayed({ vertical(service, down, true, keep, tries + 1, next) }, SCROLL_DELAYS[tries])
            return
          }
          best
        }
        else -> best
      }
    if (target != null) {
      val ok =
        try {
          target.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        } catch (e: RuntimeException) {
          false
        }
      NikaDiag.log("targets", "vertical " + (if (down) "down" else "up") + ": " + ok + (if (inside != null) " (in the list)" else ""))
      if (ok) {
        // Version 163: if the focused view speaks as a row of buttons, it is passed by when its focus event comes.
        rowSkipUntil = android.os.SystemClock.uptimeMillis() + 1500
        rowSkipDown = down
        rowSkipService = service
        rowSkipNode = target
        NikaDiag.onSpoken = { t -> onSpoken(t) }
        NikaDiag.log(
          "targets",
          "target: " + target.className + ", children " + target.childCount + ", desc " + !target.contentDescription.isNullOrEmpty() +
            ", text " + !target.text.isNullOrEmpty() + ", first inside «" + firstLabel(target, 0).take(25) + "»",
        )
      }
      return
    }
    NikaDiag.log("targets", "vertical " + (if (down) "down" else "up") + ": nothing, tries " + tries)
    say(service, service.getString(if (down) R.string.nika_tg_none_below else R.string.nika_tg_none_above))
  }

  private val SCROLL_DELAYS = longArrayOf(500L, 1000L, 1500L)

  @Volatile private var rowSkipUntil = 0L
  private var rowSkipDown = true
  private var rowSkipService: TalkBackService? = null
  private var rowSkipNode: AccessibilityNodeInfo? = null
  private var rowSkips = 0

  /**
   * Version 163: in YouTube ReVanced the row «Перейти до каналу … Меню дій …» cannot be told from the video card by its
   * views (both give the same texts of their buttons). What tells them apart is what is spoken: the card begins with the
   * title, the row with «Перейти до каналу» or «Меню дій». So the first speech after a vertical move is checked, and on
   * the row the next move is made at once (at most twice in a row).
   */
  private fun onSpoken(text: CharSequence) {
    if (android.os.SystemClock.uptimeMillis() > rowSkipUntil) return
    rowSkipUntil = 0
    val said = text.toString().trim().lowercase()
    val service = rowSkipService ?: return
    if (!ROW_LABELS.any { said.startsWith(it) } || rowSkips >= 2) {
      rowSkips = 0
      return
    }
    rowSkips++
    NikaDiag.log("targets", "vertical: a row of buttons passed by (by its speech)")
    val from = rowSkipNode
    val down = rowSkipDown
    handler.post { vertical(service, down, false, null, 0, from) }
  }

  /** Version 160: labels of the row of buttons under a video (YouTube, YouTube ReVanced), in the languages of the phone. */
  private val ROW_LABELS =
    listOf(
      "перейти до каналу", "перейти на канал", "меню дій", "меню действий", "go to channel", "action menu",
      "przejdź do kanału", "menu czynności", "перайсці на канал", "меню дзеянняў",
    )

  /**
   * Version 160: a row that does nothing by itself and only holds buttons («Перейти до каналу … Меню дій для відео …»
   * under a video). It is as wide as the video card, so the size check above does not catch it.
   */
  private fun buttonRow(n: AccessibilityNodeInfo): Boolean {
    val label = ((n.contentDescription ?: n.text)?.toString() ?: "").trim().lowercase()
    if (ROW_LABELS.any { label.startsWith(it) }) return true
    // Version 161: in YouTube ReVanced the row itself has no label (Android reads the labels of its buttons for it),
    // so the label of its first button inside is checked.
    if (label.isEmpty() && ROW_LABELS.any { firstLabel(n, 0).startsWith(it) }) return true
    if (n.isClickable || n.isLongClickable) return false
    var clickable = 0
    for (i in 0 until minOf(n.childCount, 8)) {
      val ch = n.getChild(i) ?: continue
      if (ch.isClickable) clickable++
    }
    return clickable >= 2 && n.text.isNullOrEmpty() && clickable == minOf(n.childCount, 8)
  }
  private const val SMALL_PART = 0.3

  /** Version 161: the first label inside a view (its children, up to three levels down), lower case. */
  private fun firstLabel(n: AccessibilityNodeInfo, depth: Int): String {
    if (depth > 3) return ""
    for (i in 0 until minOf(n.childCount, 8)) {
      val ch = n.getChild(i) ?: continue
      val own = ((ch.contentDescription ?: ch.text)?.toString() ?: "").trim().lowercase()
      if (own.isNotEmpty()) return own
      val deeper = firstLabel(ch, depth + 1)
      if (deeper.isNotEmpty()) return deeper
    }
    return ""
  }

  /**
   * Version 148: the reading controls that the swipes up and down keep, when "Vertical navigation always" is on: the text
   * inside an element (characters, words, lines, paragraphs) and the ones that change a value (speech rate, volume and
   * others). All the others, first of all "Actions" (Android picks it by itself on a message of Telegram), give way to the
   * vertical navigation.
   */
  private val KEEP_SETTINGS =
    listOf(
      "CHARACTER", "WORD", "LINE", "PARAGRAPH", "SENTENCE", "SPEECH", "RATE", "PITCH", "VOLUME", "VERBOSITY", "VALUE",
      "PUNCTUATION", "LANGUAGE", "AUDIO", "MEDIA", "HIDE", "DIM", "SELECT", "COPY", "PASTE", "CUT", "EDIT", "CURSOR",
      "DELETE", "DESCRI", "GEMINI", "IMAGE",
    )

  @JvmStatic
  fun verticalAlways(service: TalkBackService): Boolean =
    try {
      SharedPreferencesUtils.getSharedPreferences(service).getBoolean(PREF_VERT_ALWAYS, false)
    } catch (e: RuntimeException) {
      false
    }

  /**
   * Version 148: called by the gestures before anything else. When "Vertical navigation always" is on, the swipes of the
   * reading control (down: the next, up: the previous) go to the element below or above. Returns true when it did so.
   */
  @JvmStatic
  fun verticalInstead(service: TalkBackService, action: String?): Boolean {
    if (action == null || !verticalAlways(service)) return false
    val down =
      when (action) {
        service.getString(R.string.shortcut_value_selected_setting_next_action) -> true
        service.getString(R.string.shortcut_value_selected_setting_previous_action) -> false
        else -> return false
      }
    val setting =
      try {
        com.google.android.accessibility.talkback.selector.SelectorController.getCurrentSetting(service).toString()
      } catch (e: Throwable) {
        ""
      }
    val upper = setting.uppercase()
    if (KEEP_SETTINGS.any { upper.contains(it) }) {
      NikaDiag.log("targets", "vertical always: the reading control " + setting + " is kept")
      return false
    }
    val cur =
      try {
        service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      } catch (e: RuntimeException) {
        null
      }
    if (cur != null && cur.isEditable) {
      NikaDiag.log("targets", "vertical always: a text field, the reading control " + setting + " is kept")
      return false
    }
    NikaDiag.log("targets", "vertical always (" + setting + "): " + (if (down) "down" else "up"))
    vertical(service, down)
    return true
  }

  private fun toggleVerticalAlways(service: TalkBackService) {
    val on = !verticalAlways(service)
    try {
      SharedPreferencesUtils.getSharedPreferences(service).edit().putBoolean(PREF_VERT_ALWAYS, on).apply()
    } catch (e: RuntimeException) {
      NikaDiag.log("targets", "vertical always could not be saved: " + e)
    }
    NikaDiag.log("targets", "vertical always is " + (if (on) "on" else "off"))
    say(service, service.getString(if (on) R.string.nika_vert_always_on else R.string.nika_vert_always_off))
  }

  // ---------------------------------------------------------------- value of a slider

  private fun setValue(service: TalkBackService) {
    val node =
      try {
        service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      } catch (e: RuntimeException) {
        null
      }
    val range = node?.rangeInfo
    if (node == null || range == null || range.max <= range.min) {
      say(service, service.getString(R.string.nika_tg_not_slider))
      return
    }
    val now = ((range.current - range.min) * 100f / (range.max - range.min)).toInt()
    val edit = EditText(dialogContext(service))
    edit.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    edit.setText(now.toString())
    val d =
      AlertDialog.Builder(dialogContext(service))
        .setTitle(service.getString(R.string.nika_tg_value_title, now))
        .setView(edit)
        .setPositiveButton(android.R.string.ok) { _, _ ->
          val p = edit.text.toString().replace(',', '.').toFloatOrNull()
          if (p == null) return@setPositiveButton
          val v = range.min + (range.max - range.min) * p.coerceIn(0f, 100f) / 100f
          val args = Bundle()
          args.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, v)
          val ok =
            try {
              node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args)
            } catch (e: RuntimeException) {
              false
            }
          NikaDiag.log("targets", "slider to " + p + "% (" + v + "): " + ok)
          say(service, if (ok) service.getString(R.string.nika_tg_value_done, p.toInt()) else service.getString(R.string.nika_tg_value_fail))
        }
        .setNegativeButton(android.R.string.cancel, null)
        .create()
    showDialog(d)
  }

  // ---------------------------------------------------------------- clipboard

  @JvmStatic
  fun clearClipboard(service: TalkBackService) {
    try {
      val cm = service.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) cm.clearPrimaryClip()
      else cm.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
      say(service, service.getString(R.string.nika_tg_clip_cleared))
    } catch (e: RuntimeException) {
      NikaDiag.log("targets", "clipboard: " + e)
    }
  }
}
