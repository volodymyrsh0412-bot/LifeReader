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

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import org.json.JSONObject

/** Nika: says a short message with the voice of the screen reader. */
object NikaAskSpeak {
  @JvmStatic
  fun say(text: String) {
    try {
      val service = TalkBackService.getInstance() ?: return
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
  fun say(context: Context, res: Int) {
    say(context.getString(res))
  }
}

/** Nika: short sounds for the start and the end of a recording and of a conversation. */
object NikaAskBeep {
  private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nika-ask-beep").apply { isDaemon = true } }

  /** kind: 1 high (start), 2 low (stop), 3 double (pause or resume), 4 the end of the conversation (three falling tones, loud). */
  @JvmStatic
  fun play(kind: Int) {
    worker.execute {
      try {
        if (kind == 4) {
          val end = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
          end.startTone(ToneGenerator.TONE_DTMF_9, 180)
          Thread.sleep(260)
          end.startTone(ToneGenerator.TONE_DTMF_5, 180)
          Thread.sleep(260)
          end.startTone(ToneGenerator.TONE_DTMF_1, 320)
          Thread.sleep(450)
          end.release()
          return@execute
        }
        val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
        when (kind) {
          1 -> tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 250)
          2 -> tg.startTone(ToneGenerator.TONE_PROP_NACK, 300)
          else -> tg.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        }
        Thread.sleep(450)
        tg.release()
      } catch (e: Exception) {
        // a sound is not important
      }
    }
  }
}

/** Nika: the torch of the phone without the camera picture. */
object NikaAskTorch {
  @Volatile
  var on: Boolean = false
    private set

  @JvmStatic
  fun set(context: Context, value: Boolean): Boolean {
    return try {
      val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
      var id: String? = null
      for (c in cm.cameraIdList) {
        val chars = cm.getCameraCharacteristics(c)
        if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
          id = c
          if (chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) break
        }
      }
      if (id == null) {
        false
      } else {
        cm.setTorchMode(id, value)
        on = value
        true
      }
    } catch (e: Exception) {
      NikaDiag.log("ask", "the torch failed: " + e)
      false
    }
  }
}

/** Nika: the approximate place of the person, asked only when the person asks. */
object NikaAskLocation {
  private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nika-ask-loc").apply { isDaemon = true } }

  @JvmStatic
  fun allowed(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
      context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

  @JvmStatic
  fun read(context: Context): JSONObject {
    val result = JSONObject()
    try {
      val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
      var best: Location? = null
      for (p in lm.getProviders(true)) {
        val l =
          try {
            lm.getLastKnownLocation(p)
          } catch (e: SecurityException) {
            null
          }
        if (l != null && (best == null || l.time > best.time)) best = l
      }
      val old = best == null || System.currentTimeMillis() - best.time > 120_000L
      if (old) {
        val fresh = freshLocation(lm)
        if (fresh != null) best = fresh
      }
      if (best == null) {
        result.put("error", "the location is not known: the location service may be off")
        return result
      }
      result.put("latitude", best.latitude)
      result.put("longitude", best.longitude)
      result.put("accuracy_meters", best.accuracy.toInt())
      val address = addressOf(context, best)
      if (address.isNotEmpty()) result.put("address", address)
      val heading = heading(context)
      if (heading != null) {
        result.put("heading_degrees", heading)
        result.put("heading_name", compassName(heading))
        result.put("heading_note", "the direction the back camera points to, approximate")
      }
      result.put("note", "the place is approximate")
    } catch (e: Exception) {
      result.put("error", "the location failed: " + e)
    }
    return result
  }

  private fun freshLocation(lm: LocationManager): Location? {
    if (Build.VERSION.SDK_INT < 30) return null
    for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
      try {
        if (!lm.isProviderEnabled(p)) continue
        val latch = CountDownLatch(1)
        var got: Location? = null
        lm.getCurrentLocation(
          p,
          null,
          worker,
          Consumer<Location> { l ->
            got = l
            latch.countDown()
          },
        )
        latch.await(7, TimeUnit.SECONDS)
        if (got != null) return got
      } catch (e: Exception) {
        // the next provider
      }
    }
    return null
  }

  @Suppress("DEPRECATION")
  private fun addressOf(context: Context, l: Location): String {
    return try {
      if (!Geocoder.isPresent()) {
        ""
      } else {
        val list = Geocoder(context, Locale("uk", "UA")).getFromLocation(l.latitude, l.longitude, 1)
        if (list.isNullOrEmpty()) "" else (list[0].getAddressLine(0) ?: "")
      }
    } catch (e: Exception) {
      ""
    }
  }

  private fun compassName(deg: Int): String {
    val names = arrayOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
    return names[(((deg + 22) % 360) / 45)]
  }

  /** The direction the back camera looks to, in degrees from the north; null when it is not known. */
  private fun heading(context: Context): Int? {
    val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return null
    val latch = CountDownLatch(1)
    var value: Int? = null
    val ht = HandlerThread("nika-ask-compass")
    ht.start()
    val listener =
      object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
          try {
            val r = FloatArray(9)
            val r2 = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(r, event.values)
            SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_X, SensorManager.AXIS_Z, r2)
            val o = FloatArray(3)
            SensorManager.getOrientation(r2, o)
            var deg = Math.toDegrees(o[0].toDouble()).toInt()
            if (deg < 0) deg += 360
            value = deg
          } catch (e: Exception) {
            // no direction
          }
          latch.countDown()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
      }
    try {
      sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI, Handler(ht.looper))
      latch.await(1500, TimeUnit.MILLISECONDS)
    } finally {
      sm.unregisterListener(listener)
      ht.quitSafely()
    }
    return value
  }
}
