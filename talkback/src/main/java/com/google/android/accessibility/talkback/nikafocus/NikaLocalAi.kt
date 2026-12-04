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

  @JvmStatic
  fun available(context: Context): Boolean =
    try {
      LocalModelManager.get(context).isReady()
    } catch (e: RuntimeException) {
      false
    }

  /** Asks the model; [done] gets (true, the answer) or (false, the reason to say). Called on another thread. */
  @JvmStatic
  fun ask(context: Context, system: String, user: String, done: (Boolean, Any?) -> Unit) {
    val app = context.applicationContext
    worker.execute {
      try {
        val llm = LocalModelManager.get(app).llm()
        if (llm == null) {
          done(false, "On the phone there is no model. Download it in the settings of the automatic descriptions.")
          return@execute
        }
        val started = System.currentTimeMillis()
        val raw = llm.generate(system + "\n\n" + user, null)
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
