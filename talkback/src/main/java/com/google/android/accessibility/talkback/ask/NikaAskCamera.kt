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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Nika: the camera for the AI helper (Camera2). It gives a picture about once a second, makes
 * photos, switches the torch and records video. One picture stream and one recorder share the camera.
 */
class NikaAskCamera(private val context: Context, private val listener: Listener) {
  interface Listener {
    /** A small picture for the helper, about once a second. */
    fun onFrame(jpeg: ByteArray)

    /** The first pictures are dark: the torch may help. */
    fun onDark()

    fun onProblem(message: String)
  }

  private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
  private var thread: HandlerThread? = null
  private var handler: Handler? = null
  private var device: CameraDevice? = null
  private var session: CameraCaptureSession? = null
  private var reader: ImageReader? = null
  private var cameraId: String? = null
  private var sensorOrientation = 90
  private var afContinuous = false
  private var readerSize = Size(1280, 720)
  private var videoSize = Size(1280, 720)
  private var recorder: MediaRecorder? = null
  private var recordTarget: NikaAskStore.VideoTarget? = null
  private var recordSurface: Surface? = null
  private var readyCallback: ((Boolean) -> Unit)? = null
  private var openedAt = 0L
  private var darkChecks = 0

  @Volatile private var torchOn = false
  @Volatile var autoTorch = true
  @Volatile private var frameIntervalMs = 0L
  @Volatile private var lastFrame = 0L
  @Volatile private var photoWaiter: ((ByteArray?) -> Unit)? = null

  @Volatile
  var opened = false
    private set

  @Volatile
  var recording = false
    private set

  @Volatile
  var paused = false
    private set

  fun hasFlash(): Boolean {
    return try {
      val id = cameraId ?: pickCamera() ?: return false
      manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    } catch (e: Exception) {
      false
    }
  }

  private fun pickCamera(): String? {
    for (id in manager.cameraIdList) {
      val chars = manager.getCameraCharacteristics(id)
      if (chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) return id
    }
    return manager.cameraIdList.firstOrNull()
  }

  private fun chooseSize(sizes: Array<Size>?, maxW: Int, maxH: Int): Size {
    var best: Size? = null
    if (sizes != null) {
      for (s in sizes) {
        if (s.width > maxW || s.height > maxH) continue
        if (best == null || s.width.toLong() * s.height > best.width.toLong() * best.height) best = s
      }
    }
    return best ?: Size(640, 480)
  }

  private fun fireReady(ok: Boolean) {
    val cb = readyCallback
    readyCallback = null
    if (cb != null) cb(ok)
  }

  /** Opens the camera and starts the picture stream. [onReady] is called once, on the camera thread. */
  @SuppressLint("MissingPermission")
  fun open(onReady: (Boolean) -> Unit) {
    if (opened) {
      onReady(true)
      return
    }
    readyCallback = onReady
    try {
      val id = pickCamera()
      if (id == null) {
        listener.onProblem("no camera")
        fireReady(false)
        return
      }
      cameraId = id
      val chars = manager.getCameraCharacteristics(id)
      sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
      val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
      afContinuous = afModes != null && afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
      val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
      readerSize = chooseSize(map?.getOutputSizes(ImageFormat.YUV_420_888), 1280, 960)
      videoSize = chooseSize(map?.getOutputSizes(MediaRecorder::class.java), 1920, 1080)
      val t = HandlerThread("nika-ask-camera")
      t.start()
      thread = t
      val h = Handler(t.looper)
      handler = h
      val r = ImageReader.newInstance(readerSize.width, readerSize.height, ImageFormat.YUV_420_888, 3)
      r.setOnImageAvailableListener({ rd -> onImage(rd) }, h)
      reader = r
      openedAt = SystemClock.elapsedRealtime()
      darkChecks = 0
      manager.openCamera(
        id,
        object : CameraDevice.StateCallback() {
          override fun onOpened(camera: CameraDevice) {
            device = camera
            startSession(null) {
              opened = it
              fireReady(it)
            }
          }

          override fun onDisconnected(camera: CameraDevice) {
            camera.close()
            device = null
            opened = false
            listener.onProblem("the camera was disconnected")
            fireReady(false)
          }

          override fun onError(camera: CameraDevice, error: Int) {
            camera.close()
            device = null
            opened = false
            listener.onProblem("camera error " + error)
            fireReady(false)
          }
        },
        h,
      )
    } catch (e: Exception) {
      listener.onProblem("the camera did not open: " + e)
      fireReady(false)
    }
  }

  @Suppress("DEPRECATION")
  private fun startSession(extra: Surface?, done: (Boolean) -> Unit) {
    val dev = device
    val rs = reader?.surface
    if (dev == null || rs == null) {
      done(false)
      return
    }
    val surfaces = ArrayList<Surface>()
    surfaces.add(rs)
    if (extra != null) surfaces.add(extra)
    try {
      dev.createCaptureSession(
        surfaces,
        object : CameraCaptureSession.StateCallback() {
          override fun onConfigured(s: CameraCaptureSession) {
            session = s
            recordSurface = extra
            applyRepeating()
            done(true)
          }

          override fun onConfigureFailed(s: CameraCaptureSession) {
            listener.onProblem("the camera could not be set up")
            done(false)
          }
        },
        handler,
      )
    } catch (e: Exception) {
      listener.onProblem("the camera session failed: " + e)
      done(false)
    }
  }

  private fun applyRepeating() {
    val dev = device ?: return
    val s = session ?: return
    try {
      val recordingNow = recordSurface != null
      val b = dev.createCaptureRequest(if (recordingNow) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW)
      reader?.surface?.let { b.addTarget(it) }
      recordSurface?.let { b.addTarget(it) }
      if (afContinuous) b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
      b.set(CaptureRequest.FLASH_MODE, if (torchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
      s.setRepeatingRequest(b.build(), null, handler)
    } catch (e: Exception) {
      listener.onProblem("the camera request failed: " + e)
    }
  }

  /** How often the helper gets a picture; 0 stops the pictures (the camera stays on). */
  fun setFrameInterval(ms: Long) {
    frameIntervalMs = ms
    lastFrame = 0L
  }

  fun setTorch(on: Boolean) {
    torchOn = on
    if (opened) handler?.post { applyRepeating() }
  }

  private fun rotationDegrees(): Int {
    return try {
      val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
      @Suppress("DEPRECATION") val rot = wm.defaultDisplay.rotation
      val deg =
        when (rot) {
          Surface.ROTATION_90 -> 90
          Surface.ROTATION_180 -> 180
          Surface.ROTATION_270 -> 270
          else -> 0
        }
      (sensorOrientation - deg + 360) % 360
    } catch (e: Exception) {
      sensorOrientation
    }
  }

  private fun onImage(rd: ImageReader) {
    var image: Image? = null
    try {
      val img = rd.acquireLatestImage() ?: return
      image = img
      val now = SystemClock.elapsedRealtime()
      val waiter = photoWaiter
      val dueFrame = frameIntervalMs > 0L && now - lastFrame >= frameIntervalMs
      val dueDark = autoTorch && !torchOn && darkChecks < 2 && now - openedAt >= (if (darkChecks == 0) 800L else 1600L)
      if (waiter == null && !dueFrame && !dueDark) return
      if (dueDark) {
        darkChecks++
        if (meanLuma(img) < 30) {
          darkChecks = 99
          listener.onDark()
        }
      }
      if (waiter != null || dueFrame) {
        val raw = nv21Jpeg(img)
        val deg = rotationDegrees()
        if (waiter != null) {
          photoWaiter = null
          waiter(rotated(raw, deg, 1, 92))
        }
        if (dueFrame) {
          lastFrame = now
          val small = rotated(raw, deg, 2, 60)
          if (small != null) listener.onFrame(small)
        }
      }
    } catch (e: Exception) {
      // one lost picture does not matter
    } finally {
      image?.close()
    }
  }

  private fun meanLuma(image: Image): Int {
    val plane = image.planes[0]
    val buf = plane.buffer
    val row = plane.rowStride
    val pix = plane.pixelStride
    var sum = 0L
    var n = 0
    var y = 0
    while (y < image.height) {
      var x = 0
      while (x < image.width) {
        val idx = y * row + x * pix
        if (idx < buf.limit()) {
          sum += (buf.get(idx).toInt() and 0xFF)
          n++
        }
        x += 16
      }
      y += 16
    }
    return if (n == 0) 255 else (sum / n).toInt()
  }

  /** The picture as JPEG in the position of the sensor (not yet turned). */
  private fun nv21Jpeg(image: Image): ByteArray {
    val w = image.width
    val h = image.height
    val yp = image.planes[0]
    val up = image.planes[1]
    val vp = image.planes[2]
    val nv21 = ByteArray(w * h * 3 / 2)
    var pos = 0
    val yb = yp.buffer
    for (row in 0 until h) {
      if (yp.pixelStride == 1) {
        yb.position(row * yp.rowStride)
        yb.get(nv21, pos, w)
        pos += w
      } else {
        var idx = row * yp.rowStride
        for (col in 0 until w) {
          nv21[pos++] = yb.get(idx)
          idx += yp.pixelStride
        }
      }
    }
    val ub = up.buffer
    val vb = vp.buffer
    for (row in 0 until h / 2) {
      for (col in 0 until w / 2) {
        val vi = row * vp.rowStride + col * vp.pixelStride
        val ui = row * up.rowStride + col * up.pixelStride
        nv21[pos++] = vb.get(vi)
        nv21[pos++] = ub.get(ui)
      }
    }
    val out = ByteArrayOutputStream()
    YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(Rect(0, 0, w, h), 90, out)
    return out.toByteArray()
  }

  /** Turns the picture to the way the person holds the phone, and makes it smaller by [sample]. */
  private fun rotated(raw: ByteArray, degrees: Int, sample: Int, quality: Int): ByteArray? {
    return try {
      val opts = BitmapFactory.Options()
      opts.inSampleSize = sample
      val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return raw
      var out: Bitmap = bmp
      if (degrees != 0) {
        val m = Matrix()
        m.postRotate(degrees.toFloat())
        out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
      }
      val stream = ByteArrayOutputStream()
      out.compress(Bitmap.CompressFormat.JPEG, quality, stream)
      stream.toByteArray()
    } catch (e: Exception) {
      null
    }
  }

  /** Takes one photo from the next picture of the camera. Waits up to [timeoutMs]. */
  fun photo(timeoutMs: Long): ByteArray? {
    if (!opened) return null
    val latch = CountDownLatch(1)
    var result: ByteArray? = null
    photoWaiter = { bytes ->
      result = bytes
      latch.countDown()
    }
    latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    photoWaiter = null
    return result
  }

  /** Starts the video recording; returns the place of the file or null. */
  fun startRecording(withAudio: Boolean): String? {
    if (!opened || recording) return null
    val target = NikaAskStore.openVideo(context) ?: return null
    val rec: MediaRecorder
    try {
      rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
      if (withAudio) rec.setAudioSource(MediaRecorder.AudioSource.MIC)
      rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
      rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
      rec.setOutputFile(target.pfd.fileDescriptor)
      rec.setVideoEncodingBitRate(8_000_000)
      rec.setVideoFrameRate(30)
      rec.setVideoSize(videoSize.width, videoSize.height)
      rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
      if (withAudio) {
        rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        rec.setAudioEncodingBitRate(128_000)
        rec.setAudioSamplingRate(44100)
      }
      rec.setOrientationHint(rotationDegrees())
      rec.prepare()
    } catch (e: Exception) {
      listener.onProblem("the recorder did not start: " + e)
      NikaAskStore.finishVideo(context, target, false)
      return null
    }
    val surface = rec.surface
    val latch = CountDownLatch(1)
    var ok = false
    handler?.post {
      try {
        session?.close()
      } catch (e: Exception) {
        // a new session follows
      }
      session = null
      startSession(surface) {
        ok = it
        latch.countDown()
      }
    }
    latch.await(6, TimeUnit.SECONDS)
    if (!ok) {
      try {
        rec.release()
      } catch (e: Exception) {
        // skip
      }
      NikaAskStore.finishVideo(context, target, false)
      handler?.post { startSession(null) { } }
      return null
    }
    try {
      rec.start()
    } catch (e: Exception) {
      listener.onProblem("the recording did not start: " + e)
      try {
        rec.release()
      } catch (x: Exception) {
        // skip
      }
      NikaAskStore.finishVideo(context, target, false)
      handler?.post { startSession(null) { } }
      return null
    }
    recorder = rec
    recordTarget = target
    recording = true
    paused = false
    return target.shownPath
  }

  fun pauseRecording(): Boolean {
    val rec = recorder ?: return false
    if (!recording || paused) return false
    return try {
      rec.pause()
      paused = true
      true
    } catch (e: Exception) {
      false
    }
  }

  fun resumeRecording(): Boolean {
    val rec = recorder ?: return false
    if (!recording || !paused) return false
    return try {
      rec.resume()
      paused = false
      true
    } catch (e: Exception) {
      false
    }
  }

  /** Stops the recording; returns the place of the saved file or null. */
  fun stopRecording(): String? {
    val rec = recorder ?: return null
    val target = recordTarget
    var ok = true
    try {
      rec.stop()
    } catch (e: Exception) {
      ok = false
    }
    try {
      rec.release()
    } catch (e: Exception) {
      // skip
    }
    recorder = null
    recordTarget = null
    recording = false
    paused = false
    if (target != null) NikaAskStore.finishVideo(context, target, ok)
    val latch = CountDownLatch(1)
    handler?.post {
      try {
        session?.close()
      } catch (e: Exception) {
        // a new session follows
      }
      session = null
      recordSurface = null
      startSession(null) { latch.countDown() }
    }
    latch.await(6, TimeUnit.SECONDS)
    return if (ok) target?.shownPath else null
  }

  fun close() {
    if (recording) stopRecording()
    opened = false
    try {
      session?.close()
    } catch (e: Exception) {
      // skip
    }
    try {
      device?.close()
    } catch (e: Exception) {
      // skip
    }
    try {
      reader?.close()
    } catch (e: Exception) {
      // skip
    }
    session = null
    device = null
    reader = null
    try {
      thread?.quitSafely()
    } catch (e: Exception) {
      // skip
    }
    thread = null
    handler = null
    torchOn = false
  }
}
