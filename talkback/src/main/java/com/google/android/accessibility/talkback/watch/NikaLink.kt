/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.watch

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.WindowManager
import androidx.preference.PreferenceManager
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.ask.NikaKeys
import com.google.android.accessibility.talkback.macros.NikaMediaActions
import com.google.android.accessibility.talkback.macros.NikaVoiceCmds
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Wearable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Nika 839: Nika on the phone and Nika on the watch talk to each other: the keys of the services go to the watch, the
 * commands for the music go to the phone. Google Play services carry it only between the same app with the same signature.
 * The keys are never written to the diary, only the names of the services.
 */
object NikaLink {
  const val KEYS = "/nika/keys"
  const val KEYS_OK = "/nika/keys_ok"
  const val MEDIA = "/nika/media"
  const val SAID = "/nika/said"

  private val NAMES =
    linkedMapOf(
      "gemini" to "Gemini",
      "openai" to "GPT",
      "claude" to "Claude",
      "groq" to "Groq",
      "grok" to "Grok",
      "deepseek" to "DeepSeek",
      "mistral" to "Mistral",
      "openrouter" to "OpenRouter",
    )

  private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nika-link").apply { isDaemon = true } }
  private val handler = Handler(Looper.getMainLooper())

  /** Sends to every connected device. [done] gets their names on the main thread; it is empty if nothing was sent. */
  fun send(context: Context, path: String, data: ByteArray, done: (List<String>) -> Unit) {
    val app = context.applicationContext
    worker.execute {
      val sent = ArrayList<String>()
      try {
        val nodes = Tasks.await(Wearable.getNodeClient(app).connectedNodes, 8, TimeUnit.SECONDS)
        for (node in nodes) {
          Tasks.await(Wearable.getMessageClient(app).sendMessage(node.id, path, data), 8, TimeUnit.SECONDS)
          sent.add(node.displayName)
        }
        NikaDiag.log("link", path + ": devices " + nodes.size + ", sent " + sent.size)
      } catch (e: Exception) {
        // A phone without Google Play services, or without a watch.
        NikaDiag.log("link", "$path was not sent: $e")
      }
      handler.post { done(sent) }
    }
  }

  // ------------------------------------------------------------ the keys

  private fun stores(context: Context): List<SharedPreferences> {
    val mine = SharedPreferencesUtils.getSharedPreferences(context)
    return listOf(mine, PreferenceManager.getDefaultSharedPreferences(context)).distinct()
  }

  private fun read(context: Context, name: String): String {
    for (s in stores(context)) {
      val v = try { s.getString(name, null) } catch (e: ClassCastException) { null }
      if (!v.isNullOrBlank()) return NikaKeys.split(v).firstOrNull().orEmpty()
    }
    return ""
  }

  /** The key that the person gave only to the helper Nika AI. */
  private fun agentKey(context: Context, service: String): String =
    try {
      val raw =
        context.applicationContext.getSharedPreferences("backtalk_script_ai-agent", Context.MODE_PRIVATE)
          .getString("setting/" + service + "Key", null)
      if (raw == null) "" else (JSONTokener(raw).nextValue() as? String).orEmpty().trim()
    } catch (e: Exception) {
      ""
    }

  private fun collect(context: Context): JSONObject {
    val out = JSONObject()
    for (s in NAMES.keys) {
      val places = arrayListOf("nika_tr_" + s + "_key", "nika_smv_key_$s")
      if (s == "gemini") places.add("pref_gemini_api_key")
      if (s == "openai") places.add("nika_gpt_keys")
      if (s == "groq") places.add(NikaVoiceCmds.keyPref("groq"))
      val key = places.firstNotNullOfOrNull { p -> read(context, p).ifEmpty { null } } ?: agentKey(context, s)
      if (key.isNotEmpty()) out.put(s, key)
    }
    return out
  }

  private fun names(keys: JSONObject): String = NAMES.filterKeys { keys.optString(it).isNotEmpty() }.values.joinToString(", ")

  /** The phone: sends the keys. [result] gets a text for the person. */
  fun sendKeys(context: Context, result: (String) -> Unit) {
    val keys = collect(context)
    if (keys.length() == 0) {
      result(context.getString(R.string.nika_lk_no_keys))
      return
    }
    val names = names(keys)
    NikaDiag.log("link", "the keys for the watch: $names")
    send(context, KEYS, keys.toString().toByteArray()) { to ->
      result(
        if (to.isEmpty()) context.getString(R.string.nika_lk_no_watch)
        else context.getString(R.string.nika_lk_sent, names, to.joinToString(", "))
      )
    }
  }

  /** The watch: asks before the keys are saved. */
  private fun askKeys(service: TalkBackService, keys: JSONObject) {
    val names = names(keys)
    if (names.isEmpty()) return
    val context = ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    val dialog =
      AlertDialog.Builder(context)
        .setTitle(R.string.nika_lk_ask_title)
        .setMessage(service.getString(R.string.nika_lk_ask, names))
        .setPositiveButton(R.string.nika_lk_yes) { _, _ ->
          save(service, keys)
          NikaVoiceCmds.say(service, service.getString(R.string.nika_lk_got, names))
          send(service, KEYS_OK, ByteArray(0)) {}
        }
        .setNegativeButton(R.string.nika_lk_no, null)
        .create()
    dialog.window?.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
    dialog.show()
  }

  private fun save(context: Context, keys: JSONObject) {
    val all = stores(context)
    for (s in NAMES.keys) {
      val key = keys.optString(s)
      if (key.isEmpty()) continue
      val places = arrayListOf("nika_tr_" + s + "_key")
      if (s == "groq") places.add(NikaVoiceCmds.keyPref("groq"))
      for ((i, store) in all.withIndex()) {
        val editor = store.edit()
        // An old key in the other store would win, so it is changed too.
        for (p in places) if (i == 0 || store.contains(p)) editor.putString(p, key)
        editor.apply()
      }
    }
  }

  // ------------------------------------------------------------ the music

  /** The watch: the phone does [action]. [failed] runs if there is no phone. */
  fun media(context: Context, action: String, failed: () -> Unit) {
    send(context, MEDIA, action.toByteArray()) { if (it.isEmpty()) failed() }
  }

  // ------------------------------------------------------------ what comes from the other device

  fun received(context: Context, path: String, data: ByteArray) {
    val watch = NikaWatch.isWatch()
    NikaDiag.log("link", "received $path")
    handler.post {
      try {
        val service = TalkBackService.getInstance()
        when (path) {
          KEYS -> if (watch && service != null) askKeys(service, JSONObject(String(data)))
          KEYS_OK -> if (!watch && service != null) NikaVoiceCmds.say(service, service.getString(R.string.nika_lk_done))
          MEDIA ->
            if (!watch) {
              val percent = NikaMediaActions.local(context, String(data))
              if (percent != null) send(context, SAID, percent.toString().toByteArray()) {}
            }
          SAID ->
            if (watch && service != null) {
              val percent = String(data).toIntOrNull()
              if (percent != null) NikaVoiceCmds.say(service, service.getString(R.string.nika_lk_volume, percent))
            }
        }
      } catch (e: Exception) {
        NikaDiag.log("link", "$path failed: $e")
      }
    }
  }
}
