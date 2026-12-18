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

import java.util.concurrent.ConcurrentHashMap

/**
 * Nika: several keys of one service in one field, separated by commas. The first key that is not marked as spent or wrong is
 * used; when a service says that a key has no quota (or does not accept it), the key is put aside for a while and the next one
 * is tried, so a person with several free keys is not stopped by the limit of one of them.
 */
object NikaKeys {
  private const val HOUR = 60L * 60L * 1000L

  /** The keys put aside: the key and the time (ms) until which it is not used. */
  private val aside = ConcurrentHashMap<String, Long>()

  /** The keys of a field: split by a comma, a semicolon or a space, only printable characters, without repeats. */
  @JvmStatic
  fun split(raw: String?): List<String> {
    if (raw.isNullOrEmpty()) return emptyList()
    val out = ArrayList<String>()
    for (part in raw.split(',', ';', ' ', '\n', '\r', '\t')) {
      val k = part.filter { it in '!'..'~' }
      if (k.isNotEmpty() && k !in out) out.add(k)
    }
    return out
  }

  private fun spent(key: String): Boolean {
    val until = aside[key] ?: return false
    if (System.currentTimeMillis() < until) return true
    aside.remove(key)
    return false
  }

  /** The keys of a field, the ones that are not put aside first (the order of the person is kept inside each part). */
  @JvmStatic
  fun ordered(raw: String?): List<String> {
    val all = split(raw)
    return all.filter { !spent(it) } + all.filter { spent(it) }
  }

  /** The key to use now: the first that is not put aside, or the first one when all are, or an empty string. */
  @JvmStatic
  fun pick(raw: String?): String {
    val all = split(raw)
    return all.firstOrNull { !spent(it) } ?: all.firstOrNull().orEmpty()
  }

  /** Another key of the field that is not put aside and is not [current], or null. */
  @JvmStatic
  fun other(raw: String?, current: String): String? = split(raw).firstOrNull { it != current && !spent(it) }

  /** Puts a key aside: for an hour when the limit is used up, for a day when the service does not accept it. */
  @JvmStatic
  fun putAside(key: String, quota: Boolean) {
    if (key.isEmpty()) return
    aside[key] = System.currentTimeMillis() + (if (quota) HOUR else 24 * HOUR)
  }

  /** A key that has just worked is used again at once. */
  @JvmStatic
  fun clearAside(key: String) {
    aside.remove(key)
  }

  /** How many keys the field holds. */
  @JvmStatic fun count(raw: String?): Int = split(raw).size
}
