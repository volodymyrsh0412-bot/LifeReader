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
import android.os.Handler
import android.os.Looper
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.gesture.GestureShortcutMapping
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController
import org.json.JSONArray
import org.json.JSONObject

/**
 * Version 174: "My menus". The person makes a menu with a name of their own and puts any actions of the list of
 * gestures into it. Such a menu is an action for gestures and keys ("nika_menu:id"), and an item of the Nika menu.
 * It opens as a list; the chosen action is done when the list is closed.
 */
object NikaMyMenus {
  const val PREFIX = "nika_menu:"
  const val PREF = "nika_my_menus"

  /** [items] are the values of the actions of the list of gestures. */
  class Menu(val id: String, var name: String, val items: MutableList<String> = ArrayList())

  private val handler = Handler(Looper.getMainLooper())

  private fun prefs(context: Context) = SharedPreferencesUtils.getSharedPreferences(context)

  @JvmStatic
  fun load(context: Context): MutableList<Menu> {
    val result = ArrayList<Menu>()
    try {
      val raw = prefs(context).getString(PREF, null)
      if (raw.isNullOrEmpty()) return result
      val array = JSONArray(raw)
      for (i in 0 until array.length()) {
        val o = array.getJSONObject(i)
        val menu = Menu(o.getString("id"), o.optString("name", ""))
        val items = o.optJSONArray("items") ?: JSONArray()
        for (j in 0 until items.length()) {
          val v = items.optString(j, "")
          if (v.isNotEmpty()) menu.items.add(v)
        }
        result.add(menu)
      }
    } catch (e: Exception) {
      // a broken list is shown as what could be read
    }
    return result
  }

  @JvmStatic
  fun save(context: Context, menus: List<Menu>) {
    try {
      val array = JSONArray()
      for (m in menus) {
        val items = JSONArray()
        for (v in m.items) items.put(v)
        array.put(JSONObject().put("id", m.id).put("name", m.name).put("items", items))
      }
      prefs(context).edit().putString(PREF, array.toString()).apply()
    } catch (e: Exception) {
      // skip
    }
  }

  @JvmStatic
  fun newId(): String = java.lang.Long.toString(System.currentTimeMillis(), 36) + (0..99).random()

  @JvmStatic
  fun find(context: Context, id: String): Menu? = load(context).firstOrNull { it.id == id }

  @JvmStatic fun actionOf(id: String): String = PREFIX + id

  @JvmStatic
  fun isAction(value: String?): Boolean = value != null && value.startsWith(PREFIX)

  /** The text of the action in the list of gestures and keys. */
  @JvmStatic
  fun label(context: Context, value: String?): String? {
    if (!isAction(value)) return null
    val menu = find(context, value!!.removePrefix(PREFIX))
    return context.getString(R.string.nika_mm_prefix, menu?.name ?: "?")
  }

  /** The text of an action that is an item of a menu. */
  @JvmStatic
  fun itemLabel(context: Context, value: String): String =
    try {
      val text = GestureShortcutMapping.getActionString(context, value)
      if (text.isNullOrEmpty()) value else text
    } catch (e: RuntimeException) {
      value
    }

  /** The action for a gesture or a key: the menu opens. */
  @JvmStatic
  fun perform(service: TalkBackService, value: String): Boolean {
    show(service, value.removePrefix(PREFIX))
    return true
  }

  private fun say(service: TalkBackService, text: String) {
    try {
      service.speechController.speak(
        text,
        SpeechController.QUEUE_MODE_FLUSH_ALL,
        FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
        null,
        com.google.android.accessibility.utils.Performance.EVENT_ID_UNTRACKED,
      )
    } catch (e: RuntimeException) {
      // skip
    }
  }

  /** Opens the menu as a list over the screen; the chosen action is done after the list has closed. */
  @JvmStatic
  fun show(service: TalkBackService, id: String) {
    try {
      val menu = find(service, id)
      if (menu == null || menu.items.isEmpty()) {
        say(service, service.getString(R.string.nika_mm_empty))
        return
      }
      val values = ArrayList(menu.items)
      val labels = values.map { itemLabel(service, it) as CharSequence }.toTypedArray()
      val ctx = android.view.ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)
      val dialog =
        android.app.AlertDialog.Builder(ctx)
          .setTitle(menu.name)
          .setItems(labels) { _, which ->
            val action = values.getOrNull(which)
            if (action != null) {
              // the list closes first, then the focus is back in the app and the action is done
              handler.postDelayed(
                {
                  try {
                    service.performNikaKeyAction(action)
                  } catch (e: RuntimeException) {
                    // skip
                  }
                },
                350L,
              )
            }
          }
          .setNegativeButton(android.R.string.cancel, null)
          .create()
      dialog.window?.setType(android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
      handler.postDelayed(
        {
          try {
            dialog.show()
          } catch (e: RuntimeException) {
            com.google.android.accessibility.utils.NikaDiag.log("mymenu", "show failed: " + e)
          }
        },
        200L,
      )
    } catch (e: RuntimeException) {
      com.google.android.accessibility.utils.NikaDiag.log("mymenu", "failed: " + e)
    }
  }
}
