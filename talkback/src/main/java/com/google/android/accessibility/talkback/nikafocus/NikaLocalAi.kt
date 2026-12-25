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

import android.content.Context
import com.google.android.accessibility.talkback.actor.gemini.LocalGemmaRunner
import com.google.android.accessibility.talkback.actor.gemini.local.LocalLlmCancelledException
import com.google.android.accessibility.talkback.actor.gemini.local.LocalLlmMemoryException
import com.google.android.accessibility.talkback.actor.gemini.local.LocalModelManager
import com.google.android.accessibility.utils.NikaDiag
import java.util.concurrent.Executors

/**
 * Nika: the model that is installed on the phone (the one of the automatic descriptions) for the scripts, such as the
 * AI agent. The text goes to the model on the phone, and nothing goes to the network. One question at a time.
 */
object NikaLocalAi {
  private val worker =
    Executors.newSingleThreadExecutor { r ->
      Thread(r, "nika-local-ai").also { it.isDaemon = true }
    }

  @Volatile private var lastNoMemoryLog = 0L

  @JvmStatic
  fun available(context: Context): Boolean =
    try {
      LocalModelManager.get(context).isReady() && fitsMemory(context, true, false)
    } catch (e: RuntimeException) {
      false
    }

  /**
   * Version 152: the model counts as available only if the phone has the memory for it. The check of the settings of
   * the descriptions is asked first (if this build has it); otherwise: at least 4 GB in the phone and 1.2 GB free now.
   */
  @JvmStatic
  fun fitsMemory(context: Context, log: Boolean, checkFree: Boolean = true): Boolean {
    val why: String? =
      try {
        val mgr = LocalModelManager.get(context)
        var verdict: String? = null
        try {
          val model = mgr.javaClass.getMethod("activeModel").invoke(mgr)
          if (model != null) {
            val support = mgr.javaClass.methods.firstOrNull { it.name == "support" && it.parameterTypes.size == 1 }
            val s = support?.invoke(mgr, model)?.toString()
            if (s != null && s != "OK") verdict = "the model needs more than this phone has (" + s + ")"
          }
        } catch (e: Throwable) {
          // an older build: the memory below
        }
        if (verdict == null) {
          val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
          val mi = android.app.ActivityManager.MemoryInfo()
          am.getMemoryInfo(mi)
          val gb = 1024L * 1024L * 1024L
          if (mi.totalMem in 1 until 4 * gb - gb / 4) verdict = "the phone has " + (mi.totalMem / (1024 * 1024)) + " MB, the model needs about 4 GB"
          else if (checkFree && mi.availMem in 1 until gb + gb / 5) verdict = "only " + (mi.availMem / (1024 * 1024)) + " MB are free now"
        }
        verdict
      } catch (e: Throwable) {
        null
      }
    if (why != null && log) {
      val now = System.currentTimeMillis()
      if (now - lastNoMemoryLog > 60000L) {
        lastNoMemoryLog = now
        NikaDiag.log("localai", "the model on the phone is not offered: " + why)
      }
    }
    return why == null
  }

  @Volatile private var working: com.google.android.accessibility.talkback.actor.gemini.local.LocalLlm? = null

  /** Nika 836: stops the answer that a script waits for. Other users of the model are not touched. */
  @JvmStatic
  fun cancel() {
    val llm = working ?: return
    Thread {
        try {
          llm.cancel()
        } catch (e: RuntimeException) {
          NikaDiag.log("localai", "cancel: $e")
        }
      }
      .start()
  }

  /** Asks the model; [done] gets (true, the answer) or (false, the reason to say). Called on another thread. */
  @JvmStatic
  fun ask(context: Context, system: String, user: String, done: (Boolean, Any?) -> Unit) {
    val app = context.applicationContext
    worker.execute {
      try {
        if (!fitsMemory(app, true)) {
          done(false, "On the phone there is not enough memory for the model now. Close other apps and try again.")
          return@execute
        }
        val llm = LocalModelManager.get(app).llm()
        if (llm == null) {
          done(false, "On the phone there is no model. Download it in the settings of the automatic descriptions.")
          return@execute
        }
        val started = System.currentTimeMillis()
        working = llm
        val raw =
          try {
            llm.generate(system + "\n\n" + user, null)
          } finally {
            working = null
          }
        val text = LocalGemmaRunner.extractJson(raw)
        NikaDiag.log("localai", "the answer of the model on the phone: " + text.length + " characters, " + (System.currentTimeMillis() - started) + " ms")
        if (text.isBlank()) done(false, "The model on the phone gave an empty answer") else done(true, text)
      } catch (e: LocalLlmMemoryException) {
        done(false, e.spokenMessage)
      } catch (e: LocalLlmCancelledException) {
        done(false, "Cancelled")
      } catch (e: Throwable) {
        NikaDiag.log("localai", "failed: " + e)
        done(false, "The model on the phone failed: " + e)
      }
    }
  }
}
