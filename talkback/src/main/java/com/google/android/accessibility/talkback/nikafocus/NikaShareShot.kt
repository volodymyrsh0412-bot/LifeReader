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

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.accessibility.utils.NikaDiag

/** Nika 837: the picture of one item of the screen for the plugins, and where it is sent. */
object NikaShareShot {
  private const val MARGIN = 8

  /** The part of [whole] inside [bounds], or the whole picture without them. Null if there is no such part. */
  @JvmStatic
  fun crop(whole: Bitmap?, bounds: Rect?): Bitmap? {
    if (whole == null || bounds == null) return whole
    val area = Rect(bounds)
    area.inset(-MARGIN, -MARGIN)
    if (!area.intersect(0, 0, whole.width, whole.height) || area.width() < 4 || area.height() < 4) {
      NikaDiag.log("script", "the item is not on the picture: $bounds of " + whole.width + "x" + whole.height)
      return null
    }
    NikaDiag.log("script", "the picture of one item: " + area.toShortString())
    return Bitmap.createBitmap(whole, area.left, area.top, area.width(), area.height())
  }

  /** Sends the picture straight to [app], or shows the list of the apps. */
  @JvmStatic
  fun send(context: Context, send: Intent, app: String) {
    if (app.isNotEmpty()) {
      try {
        context.startActivity(Intent(send).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return
      } catch (e: ActivityNotFoundException) {
        NikaDiag.log("script", "$app does not take pictures")
      }
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  }
}
