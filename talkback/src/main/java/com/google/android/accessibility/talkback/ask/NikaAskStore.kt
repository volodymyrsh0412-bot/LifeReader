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

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Nika: saving photos, screenshots and videos into the gallery, the folder Nika. */
object NikaAskStore {
  class VideoTarget(val uri: Uri?, val file: File?, val pfd: ParcelFileDescriptor, val shownPath: String)

  private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

  /** Saves the picture, returns where it is, or null when it failed. */
  fun saveImage(context: Context, bytes: ByteArray, mime: String, prefix: String): String? {
    val ext = if (mime == "image/png") "png" else "jpg"
    val name = prefix + "-" + stamp() + "." + ext
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues()
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime)
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Nika")
        values.put(MediaStore.MediaColumns.IS_PENDING, 1)
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val stream = context.contentResolver.openOutputStream(uri) ?: return null
        stream.use { it.write(bytes) }
        val done = ContentValues()
        done.put(MediaStore.MediaColumns.IS_PENDING, 0)
        context.contentResolver.update(uri, done, null, null)
        return "Pictures/Nika/" + name
      }
      val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Nika")
      dir.mkdirs()
      val f = File(dir, name)
      f.writeBytes(bytes)
      return f.absolutePath
    } catch (e: Exception) {
      return null
    }
  }

  /** Opens a new video file for writing. */
  fun openVideo(context: Context): VideoTarget? {
    val name = "video-" + stamp() + ".mp4"
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues()
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Nika")
        values.put(MediaStore.MediaColumns.IS_PENDING, 1)
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val pfd = context.contentResolver.openFileDescriptor(uri, "w") ?: return null
        return VideoTarget(uri, null, pfd, "Movies/Nika/" + name)
      }
      val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Nika")
      dir.mkdirs()
      val f = File(dir, name)
      val pfd =
        ParcelFileDescriptor.open(
          f,
          ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE,
        )
      return VideoTarget(null, f, pfd, f.absolutePath)
    } catch (e: Exception) {
      return null
    }
  }

  /** Closes the video; when [ok] is false the empty file is removed. */
  fun finishVideo(context: Context, target: VideoTarget, ok: Boolean) {
    try {
      target.pfd.close()
    } catch (e: Exception) {
      // skip
    }
    try {
      val uri = target.uri
      if (uri != null) {
        if (ok) {
          val done = ContentValues()
          done.put(MediaStore.MediaColumns.IS_PENDING, 0)
          context.contentResolver.update(uri, done, null, null)
        } else {
          context.contentResolver.delete(uri, null, null)
        }
      } else if (!ok) {
        target.file?.delete()
      }
    } catch (e: Exception) {
      // skip
    }
  }
}
