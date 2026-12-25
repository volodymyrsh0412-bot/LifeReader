/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.ask

import android.content.Context
import android.content.SharedPreferences
import android.preference.PreferenceManager
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONTokener

/**
 * Nika 843: the keys of all the AI services in one place. Every service has one field (several keys through a comma) and marks:
 * what the service is used for. A use has its own order of services: when the first one does not help, the next one is asked.
 * The old keys, which every feature kept for itself, are copied here once and are left where they were.
 */
object NikaAiKeys {
  const val VISION = "vision"
  const val TRANSLATE = "translate"
  const val SMART = "smart"
  const val COMMANDS = "commands"
  const val SCRIPTS = "scripts"
  const val TALK = "talk"
  val USES = listOf(VISION, TRANSLATE, SMART, COMMANDS, SCRIPTS, TALK)

  class Service(val id: String, val name: String, val keyUrl: String, val uses: Set<String>)

  private val TEXTS = setOf(VISION, TRANSLATE, SMART, SCRIPTS)

  // The order is the order of the list on the screen, and of the services that the person did not order.
  val SERVICES: List<Service> =
    listOf(
      Service("gemini", "Gemini", "https://aistudio.google.com/apikey", USES.toSet()),
      Service("openai", "GPT (OpenAI)", "https://platform.openai.com/api-keys", USES.toSet()),
      Service("groq", "Groq (Llama)", "https://console.groq.com/keys", TEXTS + COMMANDS),
      Service("grok", "Grok (xAI)", "https://console.x.ai", TEXTS),
      Service("claude", "Claude", "https://console.anthropic.com/settings/keys", TEXTS),
      Service("deepseek", "DeepSeek", "https://platform.deepseek.com/api_keys", setOf(TRANSLATE, SCRIPTS)),
      Service("mistral", "Mistral", "https://console.mistral.ai/api-keys", TEXTS),
      Service("openrouter", "OpenRouter", "https://openrouter.ai/keys", TEXTS),
      Service("deepgram", "Deepgram", "https://console.deepgram.com/", setOf(COMMANDS)),
      Service("custom", "", "", setOf(TRANSLATE, SCRIPTS)),
      Service("vivo", "Vivo (NVDACN)", "https://nvdacn.com", setOf(VISION, TRANSLATE, SCRIPTS)),
    )

  // "api_key" in the name keeps the keys out of the file of the backup of the settings.
  private const val KEY = "nika_ai_api_key_"
  private const val DONE = "nika_ai_api_key_done"
  private const val ORDER = "nika_ai_order_"
  const val CUSTOM_BASE = "nika_tr_custom_base"
  const val VIVO_USER = "nika_tr_nvdacn_user"
  const val VIVO_PASS = "nika_tr_nvdacn_pass"
  private const val AGENT = "backtalk_script_ai-agent"

  fun service(id: String): Service? = SERVICES.firstOrNull { it.id == id }

  fun prefs(context: Context): SharedPreferences = SharedPreferencesUtils.getSharedPreferences(context)

  fun modelPref(service: String): String = "nika_tr_" + service + "_model"

  // ------------------------------------------------------------------ reading

  /** All the keys of the service as they are written. */
  fun raw(context: Context, service: String): String {
    migrate(context)
    return prefs(context).getString(KEY + service, null).orEmpty()
  }

  /** The same for a code that has only the store: null until the old keys are copied. */
  fun rawOrNull(prefs: SharedPreferences, service: String): String? =
    if (prefs.getBoolean(DONE, false)) prefs.getString(KEY + service, null).orEmpty() else null

  private fun str(context: Context, name: String): String =
    try {
      prefs(context).getString(name, null)?.trim().orEmpty()
    } catch (e: ClassCastException) {
      ""
    }

  fun hasKey(context: Context, service: String): Boolean {
    migrate(context)
    return when (service) {
      "vivo" -> str(context, VIVO_USER).isNotEmpty() && str(context, VIVO_PASS).isNotEmpty()
      "custom" -> str(context, CUSTOM_BASE).isNotEmpty() && NikaKeys.count(raw(context, service)) > 0
      else -> NikaKeys.count(raw(context, service)) > 0
    }
  }

  /** The services that are marked for [use], in the order of the person; also those without a key. */
  fun marked(context: Context, use: String): List<String> {
    migrate(context)
    return markedIn(prefs(context), use)
  }

  private fun markedIn(prefs: SharedPreferences, use: String): List<String> =
    prefs.getString(ORDER + use, null).orEmpty().split(',').filter { s -> service(s)?.uses?.contains(use) == true }.distinct()

  fun isMarked(context: Context, service: String, use: String): Boolean = service in marked(context, use)

  /** The services that can work for [use] now: marked and with a key. */
  @JvmStatic
  fun order(context: Context, use: String): List<String> = marked(context, use).filter { hasKey(context, it) }

  /** The key of the service to use now, or an empty string when there is none or the service is not marked for [use]. */
  @JvmStatic
  fun pick(context: Context, service: String, use: String): String =
    if (isMarked(context, service, use)) NikaKeys.pick(raw(context, service)) else ""

  /** All the keys of the service as written, or an empty string when the service is not marked for [use]. */
  @JvmStatic
  fun rawFor(context: Context, service: String, use: String): String = if (isMarked(context, service, use)) raw(context, service) else ""

  // ------------------------------------------------------------------ writing

  /** A new service is marked for everything it can do, so that the person has nothing more to set. */
  fun setKeys(context: Context, service: String, text: String) {
    migrate(context)
    val before = hasKey(context, service)
    val keys = NikaKeys.split(text).joinToString(",")
    prefs(context).edit().putString(KEY + service, keys).apply()
    if (!before && hasKey(context, service)) markAll(context, service)
  }

  /** A setting that is not a key, but the service does not work without it (an address, a login). */
  fun setExtra(context: Context, service: String, name: String, value: String) {
    migrate(context)
    val before = hasKey(context, service)
    prefs(context).edit().putString(name, value.trim()).apply()
    if (!before && hasKey(context, service)) markAll(context, service)
  }

  private fun markAll(context: Context, service: String) {
    val uses = service(service)?.uses ?: return
    if (uses.any { isMarked(context, service, it) }) return
    for (u in uses) mark(context, service, u, true)
  }

  fun mark(context: Context, service: String, use: String, on: Boolean) {
    val list = marked(context, use).toMutableList()
    if (on && service !in list) list.add(service)
    if (!on) list.remove(service)
    save(context, use, list)
  }

  /** The service is asked first for [use]. */
  @JvmStatic
  fun makeFirst(context: Context, use: String, service: String) {
    if (service(service)?.uses?.contains(use) != true) return
    save(context, use, listOf(service) + marked(context, use).filter { it != service })
  }

  private fun save(context: Context, use: String, list: List<String>) {
    prefs(context).edit().putString(ORDER + use, list.joinToString(",")).apply()
  }

  // ------------------------------------------------------------------ asking

  /** HTTP codes that say something about the key: the next key may work. */
  private fun aboutKey(code: Int): Boolean = code == 400 || code == 401 || code == 402 || code == 403 || code == 429

  /** The service itself does not work now, or does not know the model: another service may help. */
  private fun aboutService(code: Int): Boolean = aboutKey(code) || code == 404 || code == 408 || code == 413 || code >= 500

  /**
   * Asks the services of [use] one after another, each with its keys one after another. An error without an HTTP code
   * (no internet) is thrown at once. If nobody helps, the first error is thrown. Not for the main thread.
   */
  fun <T> run(context: Context, use: String, codeOf: (Exception) -> Int, ask: (String, String) -> T): T =
    runWith(order(context, use), { NikaKeys.ordered(raw(context, it)) }, use, codeOf, ask)

  internal fun <T> runWith(
    services: List<String>,
    keysOf: (String) -> List<String>,
    tag: String,
    codeOf: (Exception) -> Int,
    ask: (String, String) -> T,
  ): T {
    var first: Exception? = null
    for (s in services) {
      val keys = keysOf(s).ifEmpty { listOf("") }
      for ((i, k) in keys.withIndex()) {
        try {
          val answer = ask(s, k)
          NikaKeys.clearAside(k)
          return answer
        } catch (e: Exception) {
          var code = codeOf(e)
          // No answer in time, or an answer that cannot be read: it is about this service, not about the internet.
          if (code <= 0 && e is java.net.SocketTimeoutException) code = 408
          if (code <= 0 && e is org.json.JSONException) code = 500
          if (first == null) first = e
          NikaDiag.log("aikeys", "$tag: $s, key number " + (i + 1) + " of " + keys.size + ": error $code")
          if (code <= 0 || !aboutService(code)) throw first
          if (code == 401 || code == 403 || code == 429) NikaKeys.putAside(k, code == 429)
          if (!aboutKey(code)) break
        }
      }
    }
    throw first ?: IllegalStateException("no service for $tag")
  }

  // ------------------------------------------------------------------ the check of the keys

  class Checked(val good: Int, val limited: Int, val bad: Int, val unknown: Int) {
    val all: Int
      get() = good + limited + bad + unknown
  }

  /** Asks the service for the list of its models with every key: it costs nothing. Not for the main thread. */
  fun check(context: Context, service: String): Checked {
    var good = 0
    var limited = 0
    var bad = 0
    var unknown = 0
    for (k in NikaKeys.split(raw(context, service))) {
      val code = probe(context, service, k)
      NikaDiag.log("aikeys", "check of $service: $code")
      when (code) {
        in 200..299 -> {
          good++
          NikaKeys.clearAside(k)
        }
        429 -> limited++
        400, 401, 403 -> bad++
        else -> unknown++
      }
    }
    return Checked(good, limited, bad, unknown)
  }

  private fun probe(context: Context, service: String, key: String): Int {
    val bearer = "Authorization" to "Bearer $key"
    val (url, headers) =
      when (service) {
        "gemini" -> "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1" to mapOf("x-goog-api-key" to key)
        "claude" -> "https://api.anthropic.com/v1/models?limit=1" to mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")
        "openai" -> "https://api.openai.com/v1/models" to mapOf(bearer)
        "groq" -> "https://api.groq.com/openai/v1/models" to mapOf(bearer)
        "grok" -> "https://api.x.ai/v1/models" to mapOf(bearer)
        "deepseek" -> "https://api.deepseek.com/models" to mapOf(bearer)
        "mistral" -> "https://api.mistral.ai/v1/models" to mapOf(bearer)
        "openrouter" -> "https://openrouter.ai/api/v1/key" to mapOf(bearer)
        "deepgram" -> "https://api.deepgram.com/v1/projects" to mapOf("Authorization" to "Token $key")
        "custom" -> str(context, CUSTOM_BASE).trimEnd('/') + "/models" to mapOf(bearer)
        else -> return 0
      }
    return try {
      val conn = URL(url).openConnection() as HttpURLConnection
      try {
        conn.connectTimeout = 12000
        conn.readTimeout = 15000
        for ((k, v) in headers) conn.setRequestProperty(k, v)
        conn.responseCode
      } finally {
        conn.disconnect()
      }
    } catch (e: Exception) {
      NikaDiag.log("aikeys", "check of $service: no answer: " + e.javaClass.simpleName)
      0
    }
  }

  // ------------------------------------------------------------------ the old keys

  @Volatile private var ready = false

  /** Copies the keys that every feature kept for itself. It is done once; the old places are not changed. */
  @JvmStatic
  @Synchronized
  fun migrate(context: Context) {
    if (ready) return
    val mine = prefs(context)
    if (!mine.getBoolean(DONE, false)) {
      try {
        val stores = listOf(mine, PreferenceManager.getDefaultSharedPreferences(context)).distinct()
        val agent = context.applicationContext.getSharedPreferences(AGENT, Context.MODE_PRIVATE)
        val old = Old(
          { name ->
            stores.firstNotNullOfOrNull { s ->
              (try { s.getString(name, null) } catch (e: ClassCastException) { null })?.takeIf { it.isNotBlank() }
            }.orEmpty()
          },
          { name ->
            try {
              val json = agent.getString("setting/$name", null)
              if (json == null) "" else (JSONTokener(json).nextValue() as? String).orEmpty().trim()
            } catch (e: Exception) {
              ""
            }
          },
        )
        val result = collect(old)
        val editor = mine.edit()
        for ((k, v) in result) editor.putString(k, v)
        editor.putBoolean(DONE, true).apply()
        val names = SERVICES.filter { result[KEY + it.id].orEmpty().isNotEmpty() }.joinToString(", ") { it.id + " " + NikaKeys.count(result[KEY + it.id]) }
        NikaDiag.log("aikeys", "the old keys are copied: " + names.ifEmpty { "none" })
      } catch (e: Exception) {
        NikaDiag.log("aikeys", "the old keys were not copied: $e")
        return
      }
    }
    ready = true
  }

  /** How the old settings are read: of the features, and of the helper Nika AI. */
  internal class Old(val pref: (String) -> String, val agent: (String) -> String)

  internal fun collect(old: Old): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    val own = HashMap<String, Set<String>>()
    // Where a feature kept the key of the service.
    fun places(s: String): Map<String, List<String>> =
      mapOf(
        VISION to if (s == "gemini") listOf(old.pref("pref_gemini_api_key")) else emptyList(),
        TALK to if (s == "openai") listOf(old.pref("nika_gpt_keys")) else emptyList(),
        TRANSLATE to listOf(old.pref("nika_tr_" + s + "_key")),
        SMART to listOf(old.pref("nika_smv_key_$s"), if (old.pref("nika_smv_provider") == s) old.pref("nika_smv_key") else ""),
        COMMANDS to listOf(old.pref("nika_vc_key_$s")),
        SCRIPTS to listOf(old.agent(s + "Key")),
      )
    for (s in SERVICES.map { it.id }) {
      if (s == "vivo") {
        for ((name, theirs) in listOf(VIVO_USER to "nvdacnUser", VIVO_PASS to "nvdacnPass")) {
          out[name] = old.pref(name).ifEmpty { old.agent(theirs) }
        }
        continue
      }
      val p = places(s)
      own[s] = p.filterValues { l -> l.any { NikaKeys.count(it) > 0 } }.keys
      out[KEY + s] = p.values.flatten().flatMap { NikaKeys.split(it) }.distinct().joinToString(",")
      if (s == "custom") out[CUSTOM_BASE] = old.pref(CUSTOM_BASE).ifEmpty { old.agent("customBase") }
    }
    fun has(s: String): Boolean =
      when (s) {
        "vivo" -> out[VIVO_USER].orEmpty().isNotEmpty() && out[VIVO_PASS].orEmpty().isNotEmpty()
        "custom" -> out[CUSTOM_BASE].orEmpty().isNotEmpty() && out[KEY + s].orEmpty().isNotEmpty()
        else -> out[KEY + s].orEmpty().isNotEmpty()
      }
    val chosen =
      mapOf(
        VISION to old.pref("nika_ocr_provider"),
        TRANSLATE to old.pref("nika_tr_provider").ifEmpty { "gemini" },
        SMART to old.pref("nika_smv_provider"),
        COMMANDS to old.pref("nika_vc_engine"),
        SCRIPTS to old.agent("provider").ifEmpty { "claude" },
      )
    // The order in which the feature looked for a key by itself.
    val byItself = listOf("gemini", "claude", "openai", "grok", "mistral", "openrouter", "groq", "deepseek", "custom", "deepgram", "vivo")
    for (u in USES) {
      val able = byItself.filter { has(it) && service(it)!!.uses.contains(u) }
      val c = chosen[u].orEmpty()
      val list =
        when {
          c !in able -> able
          // As it was: the service of the person's choice; and Gemini, which describes the pictures in "Describe image".
          u == VISION -> (listOf(c) + able.filter { it == "gemini" && VISION in own[it].orEmpty() }).distinct()
          else -> listOf(c)
        }
      out[ORDER + u] = list.joinToString(",")
    }
    return out
  }
}
