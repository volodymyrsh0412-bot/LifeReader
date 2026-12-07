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

package com.google.android.accessibility.talkback.translate

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.accessibility.utils.NikaDiag
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.TimeUnit

/**
 * Nika (version 144): the fast translation without the internet, with the language packs of Google (ML Kit), as in the
 * Translator for Nika. The packs are downloaded once (about 30 MB each). In the automatic mode of the translator they are
 * tried first; when the pack of a language is missing, the translator goes on as before (AI online or on the phone).
 */
object NikaMlTranslate {
  /** The ML Kit code of a language, or null when ML Kit has no such language. */
  @JvmStatic
  fun code(tag: String): String? =
    try {
      TranslateLanguage.fromLanguageTag(tag.substringBefore('-').lowercase())
    } catch (e: Exception) {
      null
    }

  @JvmStatic
  fun all(): List<String> =
    try {
      TranslateLanguage.getAllLanguages().sorted()
    } catch (e: Exception) {
      emptyList()
    }

  /** The packs on the phone now (call from a background thread). */
  @JvmStatic
  fun downloaded(): Set<String> =
    try {
      Tasks.await(RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java), 20, TimeUnit.SECONDS)
        .map { it.language }
        .toSet()
    } catch (e: Exception) {
      emptySet()
    }

  /**
   * The translation of [text] into [target], or null when the packs cannot do it (no pack, unknown language, the text is
   * already in that language). Call from a background thread.
   */
  @JvmStatic
  fun tryTranslate(context: Context, text: String, target: String): String? {
    val to = code(target) ?: return null
    try {
      val have = downloaded()
      if (to !in have) return null
      val found =
        Tasks.await(LanguageIdentification.getClient().identifyLanguage(text), 10, TimeUnit.SECONDS) ?: "und"
      val from = if (found == "und") null else code(found)
      if (from == null) {
        NikaDiag.log("translate", "packs: the language of the text is not known")
        return null
      }
      if (from == to) return text
      if (from !in have) {
        NikaDiag.log("translate", "packs: no pack for " + from)
        return null
      }
      val client = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
      try {
        val out = Tasks.await(client.translate(text), 30, TimeUnit.SECONDS)
        NikaDiag.log("translate", "packs: " + from + " -> " + to)
        return out
      } finally {
        client.close()
      }
    } catch (e: Exception) {
      NikaDiag.log("translate", "packs failed: " + e)
      return null
    }
  }

  @JvmStatic
  fun download(tag: String, done: (Boolean, String?) -> Unit) {
    val c = code(tag)
    if (c == null) {
      done(false, "unknown language " + tag)
      return
    }
    RemoteModelManager.getInstance()
      .download(TranslateRemoteModel.Builder(c).build(), DownloadConditions.Builder().build())
      .addOnSuccessListener { done(true, null) }
      .addOnFailureListener { e -> done(false, e.message ?: e.toString()) }
  }

  @JvmStatic
  fun delete(tag: String, done: (Boolean) -> Unit) {
    val c = code(tag) ?: return done(false)
    RemoteModelManager.getInstance()
      .deleteDownloadedModel(TranslateRemoteModel.Builder(c).build())
      .addOnSuccessListener { done(true) }
      .addOnFailureListener { done(false) }
  }
}
