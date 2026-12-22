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
package com.google.android.accessibility.talkback.nikatr

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.google.android.accessibility.utils.NikaDiag
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Nika 819: the apps of Nika (Video Translate, Playstream, Play Music, Translator) send a short piece of the sound of
 * a video (WAV, mono 16 kHz) and get its translation or its text, made by the Gemma that is already downloaded in Nika
 * (the automatic descriptions). Nothing goes to the network. Only these apps are answered: the reply is a
 * PendingIntent, and its creator must be one of them. The work is done on Nika's own thread; the receiver returns at
 * once, so a slow first load of the model never blocks Nika.
 */
class NikaAudioReceiver : BroadcastReceiver() {
  companion object {
    const val AUDIO = "ua.nika.app.action.AUDIO_LOCAL"
    const val STATUS = "ua.nika.app.action.AUDIO_STATUS"
    private val ALLOWED =
      setOf("ua.nika.vidtrans", "ua.nika.playstream", "ua.nika.playmusic", "ua.trhelp.translator")
    private val worker =
      Executors.newSingleThreadExecutor { r -> Thread(r, "nika-audio-ai").also { it.isDaemon = true } }
    @Volatile private var queued = 0

    /** The file of the model of the automatic descriptions. */
    fun model(context: Context): File? {
      val dirs = ArrayList<File>()
      fromManager(context)?.let { return it }
      context.filesDir?.let { dirs.add(it) }
      context.getExternalFilesDir(null)?.let { dirs.add(it) }
      context.noBackupFilesDir?.let { dirs.add(it) }
      return GemmaAudio.findModel(dirs)
    }

    /** The path that LocalModelManager keeps (any File or String field that ends with .litertlm). */
    private fun fromManager(context: Context): File? =
      try {
        val cls = Class.forName("com.google.android.accessibility.talkback.actor.gemini.local.LocalModelManager")
        val mgr =
          try {
            cls.getMethod("get", Context::class.java).invoke(null, context)
          } catch (e: NoSuchMethodException) {
            val comp = cls.getField("Companion").get(null)
            comp.javaClass.getMethod("get", Context::class.java).invoke(comp, context)
          }
        var found: File? = null
        var c: Class<*>? = mgr?.javaClass
        while (c != null && found == null) {
          for (f in c.declaredFields) {
            f.isAccessible = true
            val v = try { f.get(mgr) } catch (e: Exception) { null }
            val file =
              when (v) {
                is File -> v
                is String -> if (v.endsWith(".litertlm")) File(v) else null
                else -> null
              }
            if (file != null && file.name.endsWith(".litertlm") && file.exists() && file.length() > 100_000_000L) {
              found = file
              break
            }
          }
          c = c.superclass
        }
        found
      } catch (e: Throwable) {
        null
      }
  }

  override fun onReceive(context: Context, intent: Intent) {
    val reply: PendingIntent? =
      if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra("reply", PendingIntent::class.java)
      else @Suppress("DEPRECATION") intent.getParcelableExtra<PendingIntent>("reply")
    if (reply == null) return
    val creator: String = reply.creatorPackage ?: return
    if (creator !in ALLOWED) return
    val id = intent.getStringExtra("id") ?: ""
    val app = context.applicationContext
    when (intent.action) {
      STATUS -> {
        val m = model(app)
        val ok = m != null && GemmaAudio.libraryReady()
        val why =
          when {
            m == null -> "no model"
            !GemmaAudio.libraryReady() -> "no audio in library"
            else -> m.name
          }
        answer(app, reply, id, ok, why)
      }
      AUDIO -> {
        val wav = intent.getByteArrayExtra("wav")
        if (wav == null || wav.size < 1000) {
          answer(app, reply, id, false, "empty")
          return
        }
        if (queued >= 3) {                 // the app sends faster than the model answers: say so, do not pile up
          answer(app, reply, id, false, "busy")
          return
        }
        val translate = intent.getBooleanExtra("translate", true)
        val to = english(intent.getStringExtra("to") ?: "uk")
        val before = intent.getStringExtra("before") ?: ""
        val from = creator
        queued++
        worker.execute {
          try {
            val m = model(app)
            if (m == null) {
              answer(app, reply, id, false, "no model")
              return@execute
            }
            val t0 = System.currentTimeMillis()
            val text =
              GemmaAudio.run(m.path, app.cacheDir.path, wav, GemmaAudio.prompt(translate, to, before)) {
                NikaDiag.log("audioai", it)
              }
            NikaDiag.log(
              "audioai",
              "a piece of sound from " + from + ": " + wav.size / 32000 + " s, answered in " +
                (System.currentTimeMillis() - t0) + " ms, " + text.length + " characters",
            )
            answer(app, reply, id, true, text)
          } catch (e: Throwable) {
            val cause = if (e is java.lang.reflect.InvocationTargetException && e.cause != null) e.cause!! else e
            NikaDiag.log("audioai", "failed: " + cause)
            if (cause is OutOfMemoryError) GemmaAudio.release()
            answer(app, reply, id, false, cause.javaClass.simpleName + ": " + (cause.message ?: ""))
          } finally {
            queued--
          }
        }
      }
    }
  }

  private fun english(code: String): String {
    val n = Locale(code).getDisplayLanguage(Locale.ENGLISH)
    return if (n.isNullOrEmpty()) code else n
  }

  private fun answer(context: Context, reply: PendingIntent, id: String, ok: Boolean, text: String) {
    try {
      reply.send(context, 0, Intent().putExtra("id", id).putExtra("ok", ok).putExtra("text", text))
    } catch (e: Exception) {
      NikaDiag.log("audioai", "could not answer the app: " + e)
    }
  }
}
