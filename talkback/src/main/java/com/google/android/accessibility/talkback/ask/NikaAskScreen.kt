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

import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.TalkBackService
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/** Nika: a screenshot made by the screen reader, and the visible text of the screen. */
object NikaAskScreen {
  private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nika-ask-shot").apply { isDaemon = true } }

  /** Takes a screenshot (Android 11 and newer). [done] is called on a worker thread, with null when it failed. */
  fun shoot(service: TalkBackService, mayOpen: Boolean = false, done: (Bitmap?) -> Unit) {
    // Nika 843: also under the hidden screen. Nika 846: [mayOpen] the hidden screen may be opened, perhaps after a question.
    val result = com.google.android.accessibility.utils.screencapture.NikaShot.Done { picture, _ -> done(picture) }
    if (mayOpen) com.google.android.accessibility.utils.screencapture.NikaShot.take(service, -1, worker, result)
    else com.google.android.accessibility.utils.screencapture.NikaShot.takeQuiet(service, -1, worker, result)
  }

  /** The picture as JPEG, not bigger than [maxSide] pixels on the long side. */
  fun jpeg(bitmap: Bitmap, maxSide: Int, quality: Int): ByteArray {
    val longSide = Math.max(bitmap.width, bitmap.height)
    var bmp = bitmap
    if (longSide > maxSide) {
      val scale = maxSide.toFloat() / longSide.toFloat()
      bmp = Bitmap.createScaledBitmap(bitmap, Math.max(1, (bitmap.width * scale).toInt()), Math.max(1, (bitmap.height * scale).toInt()), true)
    }
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
    return out.toByteArray()
  }

  fun png(bitmap: Bitmap): ByteArray {
    val out = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
    return out.toByteArray()
  }

  /** The visible texts of the screen, one per line; clickable ones are marked. */
  fun screenText(service: TalkBackService, maxChars: Int): String {
    val sb = StringBuilder()
    try {
      val root = service.rootInActiveWindow
      if (root != null) walk(root, sb, maxChars, 0)
    } catch (e: RuntimeException) {
      // an empty text is fine
    }
    return sb.toString()
  }

  private fun walk(node: AccessibilityNodeInfo?, sb: StringBuilder, max: Int, depth: Int) {
    if (node == null || sb.length >= max || depth > 40) return
    if (node.isVisibleToUser) {
      val t = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
      if (t.isNotEmpty()) {
        sb.append(t)
        if (node.isClickable) sb.append(" [button]")
        if (node.isEditable) sb.append(" [text field]")
        sb.append('\n')
      }
    }
    for (i in 0 until node.childCount) walk(node.getChild(i), sb, max, depth + 1)
  }
}
