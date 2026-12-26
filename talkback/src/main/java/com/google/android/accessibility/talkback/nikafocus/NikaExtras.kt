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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.NikaSilence
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import org.json.JSONArray

/**
 * Nika: the quiet on request (a gesture), the history of the clipboard with gestures, the copy of the selected text and
 * the memory of the focus of every program.
 */
object NikaExtras {
  const val QUIET = "nika_quiet"
  const val CLIP_OLDER = "nika_clip_older"
  const val CLIP_NEWER = "nika_clip_newer"
  const val CLIP_CLEAR = "nika_clip_clear"
  const val COPY_SEL = "nika_copy_sel"

  const val PREF_QUIET = "nika_quiet_seconds"
  const val PREF_MEMORY = "nika_focus_memory"
  const val PREF_STAY = "nika_stay_edge"
  private const val PREF_CLIPS = "nika_clip_history"

  const val QUIET_DEFAULT = 30

  /** The times of the quiet that can be chosen, in seconds: from a second to three minutes. */
  @JvmField val QUIET_STEPS = intArrayOf(1, 2, 3, 5, 10, 15, 20, 30, 45, 60, 90, 120, 150, 180)

  private val handler = Handler(Looper.getMainLooper())

  @JvmStatic
  fun isAction(value: String?): Boolean =
    value == QUIET || value == CLIP_OLDER || value == CLIP_NEWER || value == CLIP_CLEAR || value == COPY_SEL

  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    try {
      when (value) {
        QUIET -> quiet(service)
        CLIP_OLDER -> clipStep(service, 1)
        CLIP_NEWER -> clipStep(service, -1)
        CLIP_CLEAR -> clipClear(service)
        COPY_SEL -> copySelected(service)
        else -> return false
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("extra", "failed: " + value + ": " + e)
    }
    return true
  }

  private fun prefs(context: Context) = SharedPreferencesUtils.getSharedPreferences(context)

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

  @JvmStatic
  fun formatSeconds(context: Context, seconds: Int): String =
    when {
      seconds < 60 -> context.getString(R.string.nika_quiet_sec, seconds)
      seconds % 60 == 0 -> context.getString(R.string.nika_quiet_min, seconds / 60)
      else -> context.getString(R.string.nika_quiet_minsec, seconds / 60, seconds % 60)
    }

  // ---------------------------------------------------------------------------------------------
  // The quiet on request

  private fun quiet(service: TalkBackService) {
    val now = SystemClock.uptimeMillis()
    if (now < NikaSilence.quietUntil) {
      NikaSilence.quietUntil = 0L
      NikaSilence.quietFrom = 0L
      NikaDiag.log("quiet", "the quiet is turned off")
      say(service, service.getString(R.string.nika_quiet_off))
      return
    }
    val seconds = prefs(service).getInt(PREF_QUIET, QUIET_DEFAULT).coerceIn(1, 180)
    // The answer of the gesture is said first, the quiet begins after it.
    NikaSilence.quietFrom = now + 2000L
    NikaSilence.quietUntil = now + 2000L + seconds * 1000L
    NikaDiag.log("quiet", "the quiet is turned on for " + seconds + " s")
    say(service, service.getString(R.string.nika_quiet_on, formatSeconds(service, seconds)))
  }

  // ---------------------------------------------------------------------------------------------
  // The history of the clipboard

  private var clipIndex = -1
  private var selfSetUntil = 0L
  private var clipWatched = false

  private fun history(context: Context): MutableList<String> {
    val out = ArrayList<String>()
    try {
      val array = JSONArray(prefs(context).getString(PREF_CLIPS, "[]") ?: "[]")
      for (i in 0 until array.length()) out.add(array.getString(i))
    } catch (e: Exception) {
      // an empty history
    }
    return out
  }

  /** Version 144: the history of the clipboard, the newest first (for the smart editing). */
  @JvmStatic fun clipHistory(context: Context): List<String> = history(context)

  /** Nika 845: also from the list "Paste from the history". */
  internal fun clearClips(service: TalkBackService) = clipClear(service)

  /**
   * Version 170: what Nika itself copied (the last or the saved spoken phrase) goes to the history at once,
   * because from Android 10 the watcher of the clipboard cannot read it in the background.
   */
  @JvmStatic fun rememberCopied(context: Context, text: CharSequence?) {
    try {
      remember(context, text)
      NikaDiag.log("clip", "Nika copied a phrase, length=" + (text?.length ?: -1))
    } catch (e: RuntimeException) {
      NikaDiag.log("clip", "the copied phrase is not in the history: " + e)
    }
  }

  private fun saveHistory(context: Context, list: List<String>) {
    val array = JSONArray()
    for (item in list.take(30)) array.put(item)
    prefs(context).edit().putString(PREF_CLIPS, array.toString()).apply()
  }

  private fun remember(context: Context, text: CharSequence?) {
    val t = text?.toString()?.take(5000) ?: return
    if (t.isBlank()) return
    val list = history(context)
    list.remove(t)
    list.add(0, t)
    saveHistory(context, list)
    clipIndex = -1
  }

  // Version 167: Android 10+ does not tell a background app what is copied in other apps. When the phone says
  // "Text copied", Nika takes the selected text of the field (or the last selection it saw) into the history.
  private var lastSel: String? = null
  private var lastSelAt = 0L
  private val COPIED = Regex("скопійовано|скопировано|скапіравана|copied|skopiowano", RegexOption.IGNORE_CASE)

  @JvmStatic
  fun onCopyEvent(service: TalkBackService, event: AccessibilityEvent?) {
    if (event == null) return
    try {
      when (event.eventType) {
        AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
          if (event.isPassword) return
          val text = event.text?.joinToString("") ?: return
          val a = event.fromIndex
          val b = event.toIndex
          if (a in 0 until b && b <= text.length) {
            lastSel = text.substring(a, b)
            lastSelAt = SystemClock.uptimeMillis()
          }
        }
        AccessibilityEvent.TYPE_ANNOUNCEMENT, AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
          val said = event.text?.joinToString(" ") ?: return
          if (said.length > 60 || !COPIED.containsMatchIn(said)) return
          val now = SystemClock.uptimeMillis()
          if (now < selfSetUntil + 1500L) return // Nika copied it herself: it is in the history already
          var got: CharSequence? = null
          try {
            val cm = service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            got = cm?.primaryClip?.getItemAt(0)?.coerceToText(service)
          } catch (e: RuntimeException) {
            // Android does not let read it
          }
          if (got.isNullOrBlank()) {
            val input = service.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (input != null && !input.isPassword) got = selectedPart(input)
          }
          if (got.isNullOrBlank() && now - lastSelAt < 60_000L) got = lastSel
          if (got.isNullOrBlank()) {
            NikaDiag.log("clip", "the phone said copied, but the text was not found")
            return
          }
          remember(service, got)
          NikaDiag.log("clip", "the phone said copied: into the history, length=" + got.length)
        }
      }
    } catch (e: RuntimeException) {
      // never break the screen reader
    }
  }

  private fun setClip(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    selfSetUntil = SystemClock.uptimeMillis() + 1500L
    cm.setPrimaryClip(ClipData.newPlainText("nika", text))
  }

  private fun clipStep(service: TalkBackService, direction: Int) {
    val list = history(service)
    if (list.isEmpty()) {
      say(service, service.getString(R.string.nika_clip_empty))
      return
    }
    val index = (if (clipIndex < 0) 0 else clipIndex + direction).coerceIn(0, list.size - 1)
    clipIndex = index
    setClip(service, list[index])
    say(service, service.getString(R.string.nika_clip_item, index + 1, list.size, list[index].take(300)))
  }

  private fun clipClear(service: TalkBackService) {
    saveHistory(service, emptyList())
    clipIndex = -1
    try {
      if (Build.VERSION.SDK_INT >= 28) {
        (service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.clearPrimaryClip()
      }
    } catch (e: RuntimeException) {
      // skip
    }
    say(service, service.getString(R.string.nika_clip_cleared))
  }

  private fun watchClipboard(service: TalkBackService) {
    if (clipWatched) return
    clipWatched = true
    try {
      val cm = service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
      cm.addPrimaryClipChangedListener {
        if (SystemClock.uptimeMillis() >= selfSetUntil) {
          try {
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(service)
            NikaDiag.log("clip", "the clipboard changed, length=" + (text?.length ?: -1))
            remember(service, text)
          } catch (e: RuntimeException) {
            NikaDiag.log("clip", "the clipboard cannot be read: " + e)
          }
        }
      }
      NikaDiag.log("clip", "the history of the clipboard watches it")
    } catch (e: RuntimeException) {
      NikaDiag.log("clip", "the clipboard cannot be watched: " + e)
    }
  }

  private fun selectedPart(node: AccessibilityNodeInfo): CharSequence? {
    val text = node.text ?: return null
    val start = node.textSelectionStart
    val end = node.textSelectionEnd
    return if (start >= 0 && end > start && end <= text.length) text.subSequence(start, end) else null
  }

  /** Copies the selected text; without a selection the text of the element in the focus. */
  private fun copySelected(service: TalkBackService) {
    val root = service.rootInActiveWindow
    var text: CharSequence? = null
    if (root != null) {
      val input = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
      if (input != null) text = selectedPart(input)
      if (text == null) {
        val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        if (focus != null) text = selectedPart(focus) ?: focus.text ?: focus.contentDescription
      }
    }
    val value = text?.toString()
    if (value.isNullOrBlank()) {
      say(service, service.getString(R.string.nika_copy_none))
      return
    }
    setClip(service, value)
    remember(service, value)
    say(service, service.getString(R.string.nika_copied, value.length))
  }

  // ---------------------------------------------------------------------------------------------
  // The memory of the focus of every program

  private class Saved(val id: String?, val cls: String?, val text: String?, val desc: String?)

  private val saved = HashMap<String, Saved>()
  private var appPackage: String? = null
  private var restoring = false
  private var stamp = 0
  private val ignoredParts = listOf("systemui", "launcher", "inputmethod", "keyboard", "ua.nika")

  private fun ignored(pkg: String) = ignoredParts.any { pkg.contains(it) }

  /** The person did something with the screen reader: what was planned for the focus is not done any more. */
  @JvmStatic
  fun userMoved() {
    stamp++
    restoring = false
  }

  @JvmStatic
  fun onEvent(service: TalkBackService, e: AccessibilityEvent?) {
    if (e == null) return
    watchClipboard(service)
    when (e.eventType) {
      AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
      AccessibilityEvent.TYPE_VIEW_HOVER_ENTER -> userMoved()
    }
    if (!prefs(service).getBoolean(PREF_MEMORY, true)) return
    val pkg = e.packageName?.toString() ?: return
    when (e.eventType) {
      AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
        if (ignored(pkg) || pkg == appPackage) return
        appPackage = pkg
        if (saved[pkg] != null) {
          restoring = true
          val mine = ++stamp
          handler.postDelayed({ restore(service, pkg, mine, false) }, 900L)
          handler.postDelayed({ restore(service, pkg, mine, true) }, 2000L)
        }
      }
      AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED -> {
        if (ignored(pkg) || restoring) return
        val source = e.source ?: return
        saved[pkg] =
          Saved(
            source.viewIdResourceName,
            source.className?.toString(),
            source.text?.toString()?.take(200),
            source.contentDescription?.toString()?.take(200),
          )
      }
    }
  }

  private fun matches(node: AccessibilityNodeInfo, want: Saved): Boolean {
    if (want.id == null && want.text == null && want.desc == null) return false
    if (want.cls != node.className?.toString()) return false
    if (want.id != node.viewIdResourceName) return false
    if (want.text != node.text?.toString()?.take(200)) return false
    return want.desc == node.contentDescription?.toString()?.take(200)
  }

  private fun find(root: AccessibilityNodeInfo, want: Saved): AccessibilityNodeInfo? {
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    queue.addLast(root)
    var n = 0
    while (queue.isNotEmpty() && n < 4000) {
      val node = queue.removeFirst()
      n++
      if (node.isVisibleToUser && matches(node, want)) return node
      for (i in 0 until node.childCount) node.getChild(i)?.let { queue.addLast(it) }
    }
    return null
  }

  private fun restore(service: TalkBackService, pkg: String, mine: Int, last: Boolean) {
    if (stamp != mine) return
    try {
      val root = service.rootInActiveWindow
      val want = saved[pkg]
      if (root != null && want != null && root.packageName?.toString() == pkg) {
        val node = find(root, want)
        if (node != null) {
          val current = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
          if (current == null || !matches(current, want)) {
            node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
            NikaDiag.log("focus", "the focus is returned to the place where it was in " + pkg)
          }
          restoring = false
          return
        }
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("focus", "the focus cannot be returned: " + e)
    }
    if (last) restoring = false
  }
}
