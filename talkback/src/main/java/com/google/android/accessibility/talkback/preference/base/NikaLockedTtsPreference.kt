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

package com.google.android.accessibility.talkback.preference.base

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.AttributeSet
import androidx.preference.ListPreference
import com.google.android.accessibility.talkback.R

/**
 * Nika (version 150) / SmartKey (version 101): "Engine before the first unlock". Lists only the speech engines that
 * can work before the first unlock after a restart (the others cannot start then); the first item keeps the usual
 * engine.
 */
class NikaLockedTtsPreference
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) : ListPreference(context, attrs) {
  init {
    fill()
  }

  private fun fill() {
    val names = ArrayList<CharSequence>()
    val values = ArrayList<CharSequence>()
    names.add(context.getString(R.string.nika_locked_tts_same))
    values.add("")
    try {
      val pm = context.packageManager
      val found =
        pm.queryIntentServices(Intent("android.intent.action.TTS_SERVICE"), PackageManager.MATCH_DIRECT_BOOT_AWARE)
      val seen = HashSet<String>()
      val list = ArrayList<Pair<String, String>>()
      for (r in found) {
        val pkg = r.serviceInfo?.packageName ?: continue
        if (pkg == context.packageName || !seen.add(pkg)) continue
        val label =
          try {
            r.loadLabel(pm).toString()
          } catch (e: RuntimeException) {
            pkg
          }
        list.add(label to pkg)
      }
      for ((label, pkg) in list.sortedBy { it.first.lowercase() }) {
        names.add(label)
        values.add(pkg)
      }
    } catch (e: RuntimeException) {
      // only the first item
    }
    entries = names.toTypedArray()
    entryValues = values.toTypedArray()
    setDefaultValue("")
  }
}
