/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.scripting

import android.content.Context
import com.google.android.accessibility.talkback.ask.NikaAiKeys
import com.google.android.accessibility.talkback.ask.NikaKeys
import com.google.android.accessibility.utils.NikaDiag
import org.json.JSONObject

/** Nika 843: the helper Nika AI takes the keys of the services from the common place "AI keys". Other scripts see nothing of it. */
internal object NikaAgentKeys {
  const val AGENT = "ai-agent"
  private val EXTRA =
    mapOf(
      "customBase" to NikaAiKeys.CUSTOM_BASE,
      "nvdacnUser" to NikaAiKeys.VIVO_USER,
      "nvdacnPass" to NikaAiKeys.VIVO_PASS,
    )

  private fun serviceOf(key: String): String? =
    if (key.endsWith("Key")) key.removeSuffix("Key").takeIf { NikaAiKeys.service(it) != null } else null

  /** True for a setting whose value is in "AI keys". */
  fun isCommon(id: String, key: String): Boolean = id == AGENT && (key in EXTRA || serviceOf(key) != null)

  /** The value for the helper as JSON, or null when it has its own. */
  fun value(context: Context, id: String, key: String): String? {
    if (id != AGENT) return null
    // The service is the first one of "AI keys"; the model on the phone is chosen only in the settings of the helper.
    if (key == "provider") {
      val stored = own(context)
      // Nika 845: the service of the person's choice is shown and checked also without a key, not silently replaced.
      return if (stored == "local") null else NikaAiKeys.marked(context, NikaAiKeys.SCRIPTS).firstOrNull()?.let { JSONObject.quote(it) }
    }
    EXTRA[key]?.let { name ->
      NikaAiKeys.migrate(context)
      return JSONObject.quote(NikaAiKeys.prefs(context).getString(name, null).orEmpty())
    }
    serviceOf(key)?.let { return JSONObject.quote(NikaAiKeys.pick(context, it, NikaAiKeys.SCRIPTS)) }
    return null
  }

  private fun own(context: Context): String =
    context.getSharedPreferences("backtalk_script_$AGENT", Context.MODE_PRIVATE)
      .getString("setting/provider", null)?.trim('"').orEmpty()

  /** The service chosen in the settings of the helper becomes the first one for scripts. */
  fun changed(context: Context, id: String, key: String, json: String) {
    if (id != AGENT || key != "provider") return
    val service = json.trim('"')
    if (NikaAiKeys.service(service) != null) NikaAiKeys.makeFirst(context, NikaAiKeys.SCRIPTS, service)
  }

  /** Nika 845: the service chosen in [key], when it has no key yet. */
  fun withoutKey(context: Context, id: String, key: String, value: String): NikaAiKeys.Service? {
    if (id != AGENT || (key != "provider" && key != "pluginProvider")) return null
    return NikaAiKeys.service(value)?.takeIf { !NikaAiKeys.hasKey(context, value) }
  }

  /** The services that the helper can ask, the first one first. */
  fun order(context: Context): List<String> = NikaAiKeys.order(context, NikaAiKeys.SCRIPTS)

  /** A service answered that the key is not accepted or its limit is used up: the next key is given next time. True if there is one. */
  fun refused(context: Context, service: String, code: Int): Boolean {
    val raw = NikaAiKeys.rawFor(context, service, NikaAiKeys.SCRIPTS)
    val key = NikaKeys.pick(raw)
    if (key.isEmpty()) return false
    val more = NikaKeys.other(raw, key) != null
    // Error 400 can be about the question itself: the only key is not put aside because of it.
    if (code == 401 || code == 403 || code == 429 || more) NikaKeys.putAside(key, code != 401 && code != 403)
    NikaDiag.log("aikeys", "scripts: $service: error $code, another key: $more")
    return more
  }
}
