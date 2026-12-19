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
import com.google.android.accessibility.talkback.nikafocus.NikaLocalAi
import com.google.android.accessibility.utils.NikaDiag
import java.util.Locale

/**
 * Nika 816: the Translator (ua.trhelp.translator) asks Nika to translate a phrase with the model already downloaded in
 * Nika, so the phone needs no second copy of it. Only the Translator is answered: the reply is a PendingIntent, and its
 * creator must be that app.
 */
class NikaTrLocalReceiver : BroadcastReceiver() {
  companion object {
    const val TRANSLATE = "ua.nika.app.action.TR_LOCAL"
    const val STATUS = "ua.nika.app.action.TR_STATUS"
  }

  override fun onReceive(context: Context, intent: Intent) {
    val reply: PendingIntent? =
      if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra("reply", PendingIntent::class.java)
      else @Suppress("DEPRECATION") intent.getParcelableExtra<PendingIntent>("reply")
    if (reply == null || reply.creatorPackage != NikaTrAppActions.PKG) return
    val id = intent.getStringExtra("id") ?: ""
    val app = context.applicationContext
    when (intent.action) {
      STATUS -> answer(app, reply, id, NikaLocalAi.available(app), "")
      TRANSLATE -> {
        val text = intent.getStringExtra("text") ?: ""
        if (text.isBlank()) {
          answer(app, reply, id, false, "empty")
          return
        }
        val from = english(intent.getStringExtra("from") ?: "auto")
        val to = english(intent.getStringExtra("to") ?: "uk")
        val pending = goAsync()
        val system =
          "You are an interpreter. Translate the user's spoken phrase from " + from + " into " + to +
            ". Keep it natural and short. Answer only with the translation, without quotes or explanations."
        NikaDiag.log("trapp", "a phrase from the Translator: " + text.length + " characters")
        NikaLocalAi.ask(app, system, text) { ok, result ->
          answer(app, reply, id, ok, result?.toString() ?: "")
          try {
            pending.finish()
          } catch (e: Exception) {
            // already finished
          }
        }
      }
    }
  }

  private fun english(code: String): String {
    if (code == "auto") return "the language it is in"
    val n = Locale(code).getDisplayLanguage(Locale.ENGLISH)
    return if (n.isNullOrEmpty()) code else n
  }

  private fun answer(context: Context, reply: PendingIntent, id: String, ok: Boolean, text: String) {
    try {
      reply.send(context, 0, Intent().putExtra("id", id).putExtra("ok", ok).putExtra("text", text))
    } catch (e: Exception) {
      NikaDiag.log("trapp", "could not answer the Translator: " + e)
    }
  }
}
