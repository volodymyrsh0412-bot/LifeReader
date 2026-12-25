/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.utils.screencapture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.widget.DialogUtils
import java.util.concurrent.Executor

/**
 * Nika 843: a picture of the screen, also while the screen is hidden. The hidden screen is a black window over everything, so a
 * usual screenshot is black. From Android 14 every window can be photographed by itself: the windows under the black one
 * are put together in their places. The picture always has the size of the screen, so the places on it are those of the screen.
 */
object NikaShot {
  const val OK = 0
  const val FAILED = 1
  /** The app forbids screenshots (a bank and the like). */
  const val SECURE = 2
  /** The screen is hidden and this Android cannot photograph one window. */
  const val CURTAIN = 3

  private const val ERROR_TOO_SOON = 3
  private const val ERROR_SECURE = 6
  private const val MAX_WINDOWS = 4

  fun interface Done {
    fun done(picture: Bitmap?, state: Int)
  }

  /** [windowId] is the window of one item, or -1 for the whole screen. [done] is called on [executor]. */
  @JvmStatic
  fun take(service: AccessibilityService, windowId: Int, executor: Executor, done: Done) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      executor.execute { done.done(null, FAILED) }
      return
    }
    try {
      if (!DialogUtils.nikaCurtain) {
        display(service, executor, done)
      } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        NikaDiag.log("shot", "the screen is hidden, this Android photographs only the whole screen")
        executor.execute { done.done(null, CURTAIN) }
      } else {
        under(service, windowId, executor, done)
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("shot", "failed: $e")
      executor.execute { done.done(null, FAILED) }
    }
  }

  @RequiresApi(Build.VERSION_CODES.R)
  private fun copy(result: AccessibilityService.ScreenshotResult): Bitmap? =
    try {
      result.hardwareBuffer.use { Bitmap.wrapHardwareBuffer(it, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }
    } catch (e: RuntimeException) {
      NikaDiag.log("shot", "the picture was not read: $e")
      null
    }

  @RequiresApi(Build.VERSION_CODES.R)
  private fun display(service: AccessibilityService, executor: Executor, done: Done) {
    service.takeScreenshot(
      Display.DEFAULT_DISPLAY,
      executor,
      object : AccessibilityService.TakeScreenshotCallback {
        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
          val picture = copy(result)
          val id = if (picture != null && black(picture)) service.windows.firstOrNull { it.isActive }?.id ?: -1 else -1
          if (id < 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            done.done(picture, if (picture == null) FAILED else OK)
            return
          }
          // A black picture: a black screen, or an app that forbids screenshots. Only the window itself tells which.
          window(service, id, executor, true) { _, error -> if (error == ERROR_SECURE) done.done(null, SECURE) else done.done(picture, OK) }
        }

        override fun onFailure(errorCode: Int) {
          NikaDiag.log("shot", "the screen: error $errorCode")
          done.done(null, if (errorCode == ERROR_SECURE) SECURE else FAILED)
        }
      },
    )
  }

  private fun black(picture: Bitmap): Boolean {
    for (i in 1..12) {
      for (j in 1..12) {
        val c = picture.getPixel(picture.width * i / 13, picture.height * j / 13)
        if (((c shr 16) and 255) + ((c shr 8) and 255) + (c and 255) > 12) return false
      }
    }
    return true
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  private fun window(service: AccessibilityService, id: Int, executor: Executor, again: Boolean, done: (Bitmap?, Int) -> Unit) {
    service.takeScreenshotOfWindow(
      id,
      executor,
      object : AccessibilityService.TakeScreenshotCallback {
        override fun onSuccess(result: AccessibilityService.ScreenshotResult) = done(copy(result), 0)

        override fun onFailure(errorCode: Int) {
          if (errorCode == ERROR_TOO_SOON && again) {
            // Android allows a picture of a window about three times in a second.
            Handler(Looper.getMainLooper()).postDelayed({ window(service, id, executor, false, done) }, 450L)
          } else {
            done(null, if (errorCode == 0) -1 else errorCode)
          }
        }
      },
    )
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  private fun under(service: AccessibilityService, windowId: Int, executor: Executor, done: Done) {
    val screen = service.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
    class Part(val id: Int, val place: Rect, val main: Boolean)
    val parts = ArrayList<Part>()
    // The highest window is the first in the list; it is drawn the last.
    for (w in service.windows.sortedBy { it.layer }) {
      val place = Rect()
      w.getBoundsInScreen(place)
      val wanted =
        if (windowId >= 0) w.id == windowId
        else
          when (w.type) {
            AccessibilityWindowInfo.TYPE_APPLICATION, AccessibilityWindowInfo.TYPE_INPUT_METHOD -> true
            // The shade and the lock screen, but not the thin bars.
            AccessibilityWindowInfo.TYPE_SYSTEM -> place.height() > screen.height() / 2
            else -> false
          }
      if (wanted && !place.isEmpty) parts.add(Part(w.id, place, w.id == windowId || w.isActive))
    }
    while (parts.size > MAX_WINDOWS) parts.removeAt(0)
    if (parts.isEmpty()) {
      NikaDiag.log("shot", "no window under the hidden screen, asked for $windowId")
      executor.execute { done.done(null, FAILED) }
      return
    }
    val whole = Bitmap.createBitmap(screen.width(), screen.height(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(whole)
    var drawn = 0
    var secure = false
    fun next(i: Int) {
      if (i >= parts.size) {
        NikaDiag.log("shot", "under the hidden screen: windows " + parts.size + ", in the picture " + drawn + ", forbidden " + secure)
        when {
          secure -> done.done(null, SECURE)
          drawn == 0 -> done.done(null, FAILED)
          else -> done.done(whole, OK)
        }
        return
      }
      val p = parts[i]
      window(service, p.id, executor, true) { picture, error ->
        if (picture != null) {
          // The picture of a window has the size of the window.
          canvas.drawBitmap(picture, null, p.place, null)
          drawn++
          picture.recycle()
        } else {
          NikaDiag.log("shot", "window " + p.id + ": error $error")
          if (error == ERROR_SECURE && p.main) secure = true
        }
        next(i + 1)
      }
    }
    next(0)
  }
}
