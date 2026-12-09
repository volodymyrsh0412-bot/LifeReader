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

package com.google.android.accessibility.talkback.macros

import android.content.Context
import com.google.android.accessibility.utils.SharedPreferencesUtils
import org.json.JSONArray
import org.json.JSONObject

/** Nika: macros are lists of steps with a name; they can be assigned to gestures and keys. */
object NikaMacros {
  const val PREF_MACROS = "nika_macros"
  const val PREF_RECORDING = "nika_macro_recording"

  const val CLICK = "click"
  const val CLICK_TEXT = "clicktext"
  const val WAIT = "wait"
  const val SAY = "say"
  const val TYPE = "type"
  const val APP = "app"
  const val GLOBAL = "global"
  const val HOLD = "hold"
  const val RELEASE = "release"
  const val IF = "if"
  const val ELSE_IF = "elseif"
  const val ELSE = "else"
  const val END_IF = "endif"
  const val REPEAT = "repeat"
  const val REPEAT_WHILE = "repeatwhile"
  const val END_REPEAT = "endrepeat"
  const val BREAK = "break"
  const val STOP = "stop"
  const val WAIT_UNTIL = "waituntil"
  const val TAP_POS = "tappos"
  const val SELECT = "select"
  const val SAY_OBJECT = "sayobject"
  const val SMART_VOICE = "smartvoice"
  const val ASK_AI = "askai"
  const val CLIP_CLEAR = "clipclear"

  // Conditions are kept in Step.a (the kind) and Step.b (the value).
  const val COND_SEE = "see"
  const val COND_NOT_SEE = "notsee"
  const val COND_APP = "app"
  const val COND_NOT_APP = "notapp"

  /** One step. [a] and [b] are texts, [n] is a number; what they mean depends on [type]. */
  data class Step(val type: String, val a: String = "", val b: String = "", val n: Int = 0)

  /** [conds] are the conditions "run only when": each is a Step with the kind in a and the value in b. */
  class Macro(
    val id: String,
    var name: String,
    val steps: MutableList<Step> = ArrayList(),
    val conds: MutableList<Step> = ArrayList(),
    /** Version 152: the folder of the macro ("" = no folder). */
    var folder: String = "",
  )

  private fun prefs(context: Context) = SharedPreferencesUtils.getSharedPreferences(context)

  @JvmStatic
  fun load(context: Context): MutableList<Macro> =
    parse(prefs(context).getString(PREF_MACROS, null))

  /** Reads a list of macros from text; a broken text gives what could be read. */
  @JvmStatic
  fun parse(raw: String?): MutableList<Macro> {
    val result = ArrayList<Macro>()
    try {
      if (raw.isNullOrEmpty()) return result
      val array = JSONArray(raw)
      for (i in 0 until array.length()) {
        val o = array.getJSONObject(i)
        val macro = Macro(o.getString("id"), o.optString("name", ""))
        macro.folder = o.optString("folder", "")
        val steps = o.optJSONArray("steps") ?: JSONArray()
        for (j in 0 until steps.length()) {
          val s = steps.getJSONObject(j)
          macro.steps.add(Step(s.optString("t"), s.optString("a"), s.optString("b"), s.optInt("n")))
        }
        val conds = o.optJSONArray("cond")
        if (conds != null) {
          for (j in 0 until conds.length()) {
            val c = conds.getJSONObject(j)
            macro.conds.add(Step("cond", c.optString("a"), c.optString("b")))
          }
        }
        result.add(macro)
      }
    } catch (e: Exception) {
      // a broken list is shown as what could be read
    }
    return result
  }

  @JvmStatic
  fun toJson(macros: List<Macro>): String {
    val array = JSONArray()
    for (m in macros) {
      val o = JSONObject()
      o.put("id", m.id)
      o.put("name", m.name)
      val steps = JSONArray()
      for (s in m.steps) {
        steps.put(JSONObject().put("t", s.type).put("a", s.a).put("b", s.b).put("n", s.n))
      }
      o.put("steps", steps)
      val conds = JSONArray()
      for (c in m.conds) conds.put(JSONObject().put("a", c.a).put("b", c.b))
      o.put("cond", conds)
      if (m.folder.isNotEmpty()) o.put("folder", m.folder)
      array.put(o)
    }
    return array.toString(1)
  }

  @JvmStatic
  fun save(context: Context, macros: List<Macro>) {
    try {
      prefs(context).edit().putString(PREF_MACROS, toJson(macros)).apply()
    } catch (e: Exception) {
      // skip
    }
  }

  /** Adds macros from a file; they get new ids, so nothing is overwritten. Returns how many. */
  @JvmStatic
  fun importText(context: Context, text: String): Int {
    val incoming = parse(text)
    if (incoming.isEmpty()) return 0
    val all = load(context)
    var n = 0
    for (m in incoming) {
      all.add(Macro(newId() + n, m.name, m.steps, m.conds, m.folder))
      if (m.folder.isNotEmpty()) addFolder(context, m.folder)
      n++
    }
    save(context, all)
    return n
  }

  // ---- Version 152: folders of the macros

  const val PREF_FOLDERS = "nika_macro_folders"

  /** All the folders: the created ones (even empty) and the ones the macros are in, by name. */
  @JvmStatic
  fun folders(context: Context): List<String> {
    val set = java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER)
    try {
      val raw = prefs(context).getString(PREF_FOLDERS, null)
      if (!raw.isNullOrEmpty()) {
        val a = JSONArray(raw)
        for (i in 0 until a.length()) a.optString(i).trim().takeIf { it.isNotEmpty() }?.let { set.add(it) }
      }
    } catch (e: Exception) {
      // only the folders of the macros
    }
    for (m in load(context)) if (m.folder.isNotEmpty()) set.add(m.folder)
    return set.toList()
  }

  private fun saveFolders(context: Context, list: Collection<String>) {
    val a = JSONArray()
    for (f in list) a.put(f)
    prefs(context).edit().putString(PREF_FOLDERS, a.toString()).apply()
  }

  @JvmStatic
  fun addFolder(context: Context, name: String) {
    val n = name.trim()
    if (n.isEmpty()) return
    val list = folders(context).toMutableList()
    if (list.none { it.equals(n, true) }) list.add(n)
    saveFolders(context, list)
  }

  /** Renames the folder; its macros move with it. */
  @JvmStatic
  fun renameFolder(context: Context, old: String, name: String) {
    val n = name.trim()
    if (n.isEmpty()) return
    val all = load(context)
    for (m in all) if (m.folder == old) m.folder = n
    save(context, all)
    saveFolders(context, folders(context).filter { it != old } + n)
  }

  /** Deletes the folder; its macros stay, without a folder. */
  @JvmStatic
  fun deleteFolder(context: Context, name: String) {
    val all = load(context)
    for (m in all) if (m.folder == name) m.folder = ""
    save(context, all)
    saveFolders(context, folders(context).filter { it != name })
  }

  @JvmStatic
  fun moveToFolder(context: Context, id: String, folder: String) {
    val all = load(context)
    all.firstOrNull { it.id == id }?.folder = folder.trim()
    save(context, all)
    if (folder.isNotBlank()) addFolder(context, folder)
  }

  @JvmStatic
  fun find(context: Context, id: String): Macro? = load(context).firstOrNull { it.id == id }

  @JvmStatic
  fun newId(): String = "m" + System.currentTimeMillis().toString(36)

  @JvmStatic
  fun recordingId(context: Context): String = prefs(context).getString(PREF_RECORDING, "") ?: ""

  @JvmStatic
  fun setRecording(context: Context, id: String) {
    prefs(context).edit().putString(PREF_RECORDING, id).apply()
  }

  /** Adds a step to the macro. */
  @JvmStatic
  fun addStep(context: Context, id: String, step: Step): Boolean {
    val all = load(context)
    val macro = all.firstOrNull { it.id == id } ?: return false
    macro.steps.add(step)
    save(context, all)
    return true
  }
}
