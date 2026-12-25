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

/**
 * Nika 835: finds the contact for a name said in any case: "мамі" is "Мама", "Андрію" is "Андрій", "Ользі" is "Ольга".
 * It has nothing of Android, so it can be tested alone.
 */
object NikaContactNames {
  private const val MIN = 0.82

  fun words(s: String): List<String> =
    s.lowercase().replace('ё', 'е').replace('ґ', 'г').replace(Regex("['’ʼ`]"), "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

  /** The part of a word that stays the same in every case. */
  fun stem(word: String): String {
    if (word.length <= 3) return word
    var w = word
    for (end in listOf("ові", "еві", "єві", "ою", "ею", "єю", "ом", "ем")) {
      if (w.length - end.length >= 3 && w.endsWith(end)) {
        w = w.dropLast(end.length)
        break
      }
    }
    if (w == word) {
      var cut = 0
      while (cut < 2 && w.length > 3 && w.last() in "аеиіїоуюяєьйыэ") {
        w = w.dropLast(1)
        cut++
      }
    }
    // Ольга - Ользі, Марійка - Марійці, Домаха - Домасі.
    return when (w.last()) {
      'з' -> w.dropLast(1) + 'г'
      'ц' -> w.dropLast(1) + 'к'
      'с' -> w.dropLast(1) + 'х'
      else -> w
    }
  }

  /** The same name in Ukrainian and Russian letters: "Іван" and "Иван". */
  private fun fold(s: String) =
    s.replace('і', 'и').replace('ї', 'и').replace('ы', 'и').replace('є', 'е').replace('э', 'е')

  private fun like(first: String, second: String): Double {
    val a = fold(first)
    val b = fold(second)
    if (a == b) return 1.0
    if (a.isEmpty() || b.isEmpty()) return 0.0
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
      val cur = IntArray(b.length + 1)
      cur[0] = i
      for (j in 1..b.length) {
        cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
      }
      prev = cur
    }
    return 1.0 - prev[b.length].toDouble() / maxOf(a.length, b.length)
  }

  fun score(said: String, name: String): Double {
    val q = words(said)
    val n = words(name)
    if (q.isEmpty() || n.isEmpty()) return 0.0
    val each = q.map { s -> n.maxOf { w -> maxOf(like(s, w), like(stem(s), stem(w))) } }
    // A name with fewer extra words is closer: "Мама" before "Мама Олі".
    return each.average() - 0.01 * (n.size - q.size).coerceAtLeast(0)
  }

  /** The contact that fits best, or several with different names that fit equally. */
  fun best(said: String, contacts: List<NikaWatch.Contact>): List<NikaWatch.Contact> {
    val scored = contacts.map { Pair(it, score(said, it.name)) }.filter { it.second >= MIN }
    val top = scored.maxOfOrNull { it.second } ?: return emptyList()
    return scored.filter { it.second >= top - 0.0001 }.map { it.first }.distinctBy { it.name.trim().lowercase() }
  }
}
