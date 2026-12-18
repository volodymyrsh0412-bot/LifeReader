package com.google.android.accessibility.talkback.ask

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Nika (test build): writes down, at every start of the screen reader, what the app looks like:
 * the version, the install times, the signature, how many settings are saved and which files of
 * settings exist. The line goes to the diary and to Download/Nika/nika-boot.txt, which stays even
 * if the data of the app is erased, so the reason of a reset of the settings can be seen.
 */
object NikaBoot {
  private const val NAME = "nika-boot.txt"
  private const val STORE = "nika_boot_record"
  private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

  @JvmStatic
  fun run(context: Context) {
    val app = context.applicationContext ?: context
    try {
      NikaDiag.init(app)
    } catch (e: Throwable) {
      // skip
    }
    Thread {
          try {
            write(app, line(app))
          } catch (e: Throwable) {
            // a diagnosis never breaks the screen reader
          }
        }
        .start()
  }

  private fun line(app: Context): String {
    val pm = app.packageManager
    val sb = StringBuilder()
    sb.append(stamp.format(Date())).append(" | ")
    var code = 0L
    try {
      val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0
      val info = pm.getPackageInfo(app.packageName, flags)
      code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
      sb.append("pkg=").append(app.packageName)
      sb.append(" ver=").append(info.versionName).append(" code=").append(code)
      sb.append(" firstInstall=").append(stamp.format(Date(info.firstInstallTime)))
      sb.append(" lastUpdate=").append(stamp.format(Date(info.lastUpdateTime)))
      if (Build.VERSION.SDK_INT >= 28) {
        val signers = info.signingInfo?.apkContentsSigners
        if (signers != null && signers.isNotEmpty()) {
          val d = MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray())
          sb.append(" sign=").append(d.take(6).joinToString("") { "%02x".format(it) })
        }
      }
    } catch (e: Throwable) {
      sb.append("info-error=").append(e.javaClass.simpleName)
    }
    var count = -1
    try {
      count = SharedPreferencesUtils.getSharedPreferences(app).all.size
    } catch (e: Throwable) {
      // skip
    }
    sb.append(" prefs=").append(count)
    // Two stores: the usual one (credential protected) and the device protected one, where the
    // settings of the screen reader live. A mark is kept in both, so it is seen which one was lost.
    val de: Context = try { app.createDeviceProtectedStorageContext() } catch (e: Throwable) { app }
    val ce = app.getSharedPreferences(STORE, Context.MODE_PRIVATE)
    val dp = de.getSharedPreferences(STORE, Context.MODE_PRIVATE)
    sb.append(" | mark in usual store: ").append(if (ce.contains("code")) "yes code=" + ce.getLong("code", 0) + " prefs=" + ce.getInt("prefs", -1) + " at=" + ce.getString("at", "?") else "NO")
    sb.append(" | mark in device store: ").append(if (dp.contains("code")) "yes code=" + dp.getLong("code", 0) + " prefs=" + dp.getInt("prefs", -1) + " at=" + dp.getString("at", "?") else "NO")
    try {
      sb.append(" | diary file bytes=").append(NikaDiag.size())
    } catch (e: Throwable) {
      // skip
    }
    for (pair in listOf("usual" to app, "device" to de)) {
      try {
        val files = File(pair.second.dataDir, "shared_prefs").listFiles()
        sb.append(" | ").append(pair.first).append(" prefs files:")
        if (files == null || files.isEmpty()) sb.append(" none")
        else files.sortedBy { it.name }.forEach { sb.append(" ").append(it.name.removeSuffix(".xml")).append("=").append(it.length()) }
      } catch (e: Throwable) {
        // skip
      }
    }
    val now = stamp.format(Date())
    ce.edit().putLong("code", code).putInt("prefs", count).putString("at", now).commit()
    dp.edit().putLong("code", code).putInt("prefs", count).putString("at", now).commit()
    return sb.toString()
  }

  private fun write(app: Context, text: String) {
    NikaDiag.log("boot", text)
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        val resolver = app.contentResolver
        val rel = Environment.DIRECTORY_DOWNLOADS + "/Nika/"
        var uri: android.net.Uri? = null
        resolver
            .query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?",
                arrayOf(NAME, rel),
                null)
            ?.use {
              if (it.moveToFirst()) {
                uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, it.getLong(0))
              }
            }
        if (uri == null) {
          val values = ContentValues()
          values.put(MediaStore.Downloads.DISPLAY_NAME, NAME)
          values.put(MediaStore.Downloads.MIME_TYPE, "text/plain")
          values.put(MediaStore.Downloads.RELATIVE_PATH, rel)
          uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }
        val target = uri ?: return
        resolver.openOutputStream(target, "wa")?.use { it.write((text + "\n").toByteArray()) }
      } else {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Nika")
        dir.mkdirs()
        File(dir, NAME).appendText(text + "\n")
      }
    } catch (e: Throwable) {
      NikaDiag.log("boot", "file not written: " + e.javaClass.simpleName)
    }
  }
}
