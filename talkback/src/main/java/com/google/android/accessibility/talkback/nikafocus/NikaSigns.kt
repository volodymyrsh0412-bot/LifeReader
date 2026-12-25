/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.nikafocus

import android.content.Context
import com.google.android.accessibility.talkback.R

/**
 * Nika 839: the emoji and the signs for the lists of Nika. The emoji and their names are the ones that Nika reads emoji
 * with (Unicode CLDR), so nothing is downloaded.
 */
object NikaSigns {
  class Sign(val text: String, val name: String)

  class Section(val title: String, val items: List<Sign>)

  /** The first emoji of every section, in the order of Unicode. */
  private val STARTS =
    listOf(
      "\uD83D\uDE00" to R.string.nika_sg_faces,
      "\uD83D\uDC8C" to R.string.nika_sg_hearts,
      "\uD83D\uDC4B" to R.string.nika_sg_hands,
      "\uD83D\uDC42" to R.string.nika_sg_people,
      "\uD83D\uDC35" to R.string.nika_sg_animals,
      "\uD83C\uDF47" to R.string.nika_sg_food,
      "\uD83C\uDF0D" to R.string.nika_sg_travel,
      "\uD83C\uDF83" to R.string.nika_sg_holidays,
      "\uD83D\uDC53" to R.string.nika_sg_objects,
      "\uD83C\uDFE7" to R.string.nika_sg_symbols,
      "\uD83C\uDFC1" to R.string.nika_sg_flags,
    )

  /** The colours of the skin and the man and woman variants would make the list ten times longer. */
  internal fun isVariant(emoji: String): Boolean {
    var i = 0
    while (i < emoji.length) {
      val c = emoji.codePointAt(i)
      if (c in 0x1F3FB..0x1F3FF) return true
      if (i > 0 && (c == 0x2640 || c == 0x2642)) return true
      i += Character.charCount(c)
    }
    return false
  }

  /** Cuts the list of Unicode into sections. [names] is the place in the list and the name. */
  internal fun cut(emoji: List<String>, names: Map<Int, String>): List<List<Sign>> {
    val out = STARTS.map { ArrayList<Sign>() }
    val starts = STARTS.map { it.first }
    var at = -1
    for ((i, e) in emoji.withIndex()) {
      val s = starts.indexOf(e.replace("\uFE0F", ""))
      if (s > at) at = s
      if (at < 0 || e.isEmpty() || isVariant(e)) continue
      val name = names[i] ?: continue
      out[at].add(Sign(e, name))
    }
    return out
  }

  private fun lines(context: Context, file: String): List<String> =
    context.assets.open("emoji_names/$file").bufferedReader().use { it.readLines() }

  /** Reads two files, so not on the main thread. */
  fun emoji(context: Context): List<Section> {
    val lang = context.resources.configuration.locales[0].language
    val raw =
      try {
        lines(context, lang)
      } catch (e: java.io.IOException) {
        lines(context, "en")
      }
    val names = HashMap<Int, String>()
    for (line in raw) {
      val tab = line.indexOf('\t')
      if (tab > 0) names[line.substring(0, tab).toIntOrNull() ?: continue] = line.substring(tab + 1)
    }
    return cut(lines(context, "emoji"), names).mapIndexed { i, list -> Section(context.getString(STARTS[i].second), list) }
      .filter { it.items.isNotEmpty() }
  }

  fun signs(context: Context): List<Section> {
    fun section(title: Int, signs: String, names: Int): Section {
      val words = context.resources.getStringArray(names)
      return Section(context.getString(title), signs.split(' ').mapIndexedNotNull { i, s -> words.getOrNull(i)?.let { Sign(s, it) } })
    }
    return listOf(
      section(R.string.nika_sg_punct, PUNCT, R.array.nika_sg_punct_names),
      section(R.string.nika_sg_money, MONEY, R.array.nika_sg_money_names),
      section(R.string.nika_sg_math, MATH, R.array.nika_sg_math_names),
      section(R.string.nika_sg_other, OTHER, R.array.nika_sg_other_names),
    )
  }

  // The names are in nika_v839.xml in the same order.
  internal const val PUNCT = ". , ? ! : ; \u2014 - \u2026 \u00AB \u00BB \" ' ( ) [ ] { } / \\ _"
  internal const val MONEY = "\u20B4 \u20AC $ \u00A3 z\u0142"
  internal const val MATH = "+ \u2212 \u00D7 \u00F7 = % < > \u00B1 \u00B0 \u00BD \u00BC \u00B2 \u00B3"
  internal const val OTHER = "@ # \u2116 & * ~ ^ | \u00A7 \u00A9 \u00AE \u2122 \u2022 \u2192 \u2190 \u2191 \u2193 \u2713"
}
