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

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.SharedPreferencesUtils
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nika (test build): keeps a copy of the settings in a file of the app. If the settings are found
 * lost at the start (many fewer than in the copy), they are put back from the copy. The copy is
 * renewed a few seconds after any change, and is never replaced by a much smaller one.
 */
object NikaPrefsKeep {
  private const val FILE = "nika-settings-keep.json"
  private const val MIN_COUNT = 20
  private val handler = Handler(Looper.getMainLooper())
  @Volatile private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
  @Volatile private var app: Context? = null

  @JvmStatic
  fun start(context: Context) {
    try {
      val a = context.applicationContext ?: context
      app = a
      NikaDiag.init(a)
      val prefs = SharedPreferencesUtils.getSharedPreferences(a)
      restoreIfLost(a, prefs)
      if (listener == null) {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> later() }
        listener = l
        prefs.registerOnSharedPreferenceChangeListener(l)
      }
      later()
    } catch (e: Throwable) {
      NikaDiag.log("keep", "start failed: " + e)
    }
  }

  private val job = Runnable {
    val a = app
    if (a != null) Thread { save(a) }.start()
  }

  private fun later() {
    handler.removeCallbacks(job)
    handler.postDelayed(job, 8000L)
  }

  private fun file(a: Context) = File(a.filesDir, FILE)

  private fun readCopy(a: Context): JSONObject? {
    return try {
      val f = file(a)
      if (!f.exists()) null else JSONObject(f.readText())
    } catch (e: Throwable) {
      null
    }
  }

  @Synchronized
  private fun save(a: Context) {
    try {
      val all = SharedPreferencesUtils.getSharedPreferences(a).all
      if (all.size < MIN_COUNT) return
      val old = readCopy(a)
      if (old != null && all.size * 4 < old.length() * 3) return
      val o = JSONObject()
      for ((k, v) in all) {
        val e = JSONObject()
        when (v) {
          is Boolean -> e.put("t", "b").put("v", v)
          is Int -> e.put("t", "i").put("v", v)
          is Long -> e.put("t", "l").put("v", v)
          is Float -> e.put("t", "f").put("v", v.toDouble())
          is String -> e.put("t", "s").put("v", v)
          is Set<*> -> {
            val arr = JSONArray()
            for (x in v) arr.put(x.toString())
            e.put("t", "a").put("v", arr)
          }
          else -> continue
        }
        o.put(k, e)
      }
      val tmp = File(a.filesDir, FILE + ".tmp")
      tmp.writeText(o.toString())
      if (!tmp.renameTo(file(a))) {
        file(a).writeText(o.toString())
        tmp.delete()
      }
    } catch (e: Throwable) {
      NikaDiag.log("keep", "save failed: " + e)
    }
  }

  private fun restoreIfLost(a: Context, prefs: SharedPreferences) {
    val copy = readCopy(a)
    val now = prefs.all.size
    if (copy == null) {
      NikaDiag.log("keep", "no copy of the settings yet, now " + now)
      return
    }
    NikaDiag.log("keep", "the copy has " + copy.length() + " settings, now " + now)
    if (copy.length() < MIN_COUNT || now * 4 >= copy.length() * 3) return
    val ed = prefs.edit()
    val keys = copy.keys()
    var n = 0
    while (keys.hasNext()) {
      val k = keys.next()
      val e = copy.optJSONObject(k) ?: continue
      when (e.optString("t")) {
        "b" -> ed.putBoolean(k, e.optBoolean("v"))
        "i" -> ed.putInt(k, e.optInt("v"))
        "l" -> ed.putLong(k, e.optLong("v"))
        "f" -> ed.putFloat(k, e.optDouble("v").toFloat())
        "s" -> ed.putString(k, e.optString("v"))
        "a" -> {
          val arr = e.optJSONArray("v") ?: continue
          val set = HashSet<String>()
          for (i in 0 until arr.length()) set.add(arr.optString(i))
          ed.putStringSet(k, set)
        }
        else -> continue
      }
      n++
    }
    ed.commit()
    NikaDiag.log("keep", "the settings were lost, " + n + " put back from the copy")
  }
}
