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
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Version 147: hints for the voice «Голос Ніки» (ua.nika.holos). When the focus moves or a new screen opens and
 * «Голос Ніки» is the speech engine, Nika sends the texts of the elements around the focus (8 next, 3 previous; on a
 * new screen the first 12) to the voice, so it prepares them in the background and they sound at once.
 */
object NikaHolosHint {
  private const val PKG = "ua.nika.holos"
  private const val ACTION = "ua.nika.holos.PREFETCH"
  private var thread: HandlerThread? = null
  private var handler: Handler? = null
  private var pending: Runnable? = null
  @Volatile private var lastSent = ""

  @JvmStatic
  fun onEvent(s: AccessibilityService, e: AccessibilityEvent) {
    val type = e.eventType
    if (type != AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED &&
      type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
    val synth = try {
      Settings.Secure.getString(s.contentResolver, "tts_default_synth")
    } catch (x: RuntimeException) {
      null
    }
    if (synth != PKG) return
    val h = handler()
    pending?.let { h.removeCallbacks(it) }
    val r = Runnable { send(s) }
    pending = r
    h.postDelayed(r, if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) 500L else 250L)
  }

  private fun handler(): Handler {
    handler?.let { return it }
    val t = HandlerThread("nika-holos-hint")
    t.start()
    thread = t
    val h = Handler(t.looper)
    handler = h
    return h
  }

  private fun send(s: AccessibilityService) {
    try {
      val root = s.rootInActiveWindow ?: return
      val nodes = ArrayList<AccessibilityNodeInfo>()
      collect(root, nodes, 0)
      val focus = s.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
      var idx = -1
      if (focus != null) {
        for (i in nodes.indices) {
          if (nodes[i] == focus) {
            idx = i
            break
          }
        }
      }
      val order = ArrayList<Int>()
      if (idx >= 0) {
        for (k in 1..8) if (idx + k < nodes.size) order.add(idx + k)
        for (k in 1..3) if (idx - k >= 0) order.add(idx - k)
      } else {
        for (k in 0 until minOf(12, nodes.size)) order.add(k)
      }
      val texts = ArrayList<String>()
      for (i in order) {
        val t = label(nodes[i])
        if (t.isNotEmpty() && !texts.contains(t)) texts.add(t)
      }
      if (texts.isEmpty()) return
      val sig = texts.joinToString("|")
      if (sig == lastSent) return
      lastSent = sig
      s.sendBroadcast(
        Intent(ACTION)
          .setPackage(PKG)
          .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
          .putStringArrayListExtra("texts", texts)
      )
    } catch (x: RuntimeException) {
      // The window changed while reading it: the next event sends again.
    }
  }

  private fun collect(n: AccessibilityNodeInfo, out: ArrayList<AccessibilityNodeInfo>, depth: Int) {
    if (depth > 30 || out.size >= 150) return
    if (!n.isVisibleToUser) return
    if (label(n).isNotEmpty()) out.add(n)
    for (i in 0 until n.childCount) {
      val c = n.getChild(i) ?: continue
      collect(c, out, depth + 1)
    }
  }

  private fun label(n: AccessibilityNodeInfo): String {
    val t = (n.contentDescription ?: n.text)?.toString()?.trim() ?: return ""
    return if (t.length > 200) t.substring(0, 200) else t
  }
}
