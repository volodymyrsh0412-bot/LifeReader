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
package com.google.android.accessibility.talkback.nikafocus

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import com.google.android.accessibility.utils.Performance
import com.google.android.accessibility.utils.output.FeedbackItem
import com.google.android.accessibility.utils.output.SpeechController

/**
 * Nika: links and phone numbers in the focused message (Telegram, Viber, WhatsApp and others) as
 * items of the Nika menu: open a link, copy it, dial a number, copy it. Several of them are
 * several items, so the person goes among them as in any menu.
 */
object NikaLinkActions {
  const val VALUE = "nika_link_actions"
  private const val MAX_ITEMS = 6
  private val LINK =
    Regex("((https?|viber|tg)://|www\\.|\\b(t\\.me|wa\\.me|youtu\\.be)/)[^\\s<>\"']+", RegexOption.IGNORE_CASE)
  private val PHONE = Regex("(?<![\\d])\\+?\\d[\\d ()\u00A0.\\-]{5,17}\\d(?![\\d])")
  // A bank card: 16 digits, alone or in groups of four with spaces or dashes.
  private val CARD = Regex("(?<![\\d])\\d{4}([ \u00A0\\-]?)\\d{4}\\1\\d{4}\\1\\d{4}(?![\\d])")
  private val DATE = Regex("\\d{1,2}[.\\-/]\\d{1,2}[.\\-/]\\d{2,4}")

  class Entry(val title: String, private val action: () -> Unit) {
    fun run() {
      try {
        action()
      } catch (e: RuntimeException) {
        NikaDiag.log("links", "failed: $e")
      }
    }
  }

  /** A group of the menu: a number or a link with its own items (call and copy, or open and copy). */
  class Group(val title: String, val entries: List<Entry>, val asks: Boolean = false)

  @JvmStatic fun isAction(value: String?): Boolean = value == VALUE

  private fun texts(node: AccessibilityNodeInfo?, depth: Int, out: StringBuilder) {
    if (node == null || depth > 3 || out.length > 4000) return
    node.text?.let { out.append(it).append('\n') }
    node.contentDescription?.let { out.append(it).append('\n') }
    for (i in 0 until node.childCount) texts(node.getChild(i), depth + 1, out)
  }

  private fun clean(link: String): String = link.trimEnd('.', ',', ';', ':', ')', '!', '?')

  /** The menu items for the links and numbers of the node. */
  @JvmStatic
  fun entries(service: TalkBackService, node: AccessibilityNodeInfo?): List<Entry> {
    val result = ArrayList<Entry>()
    try {
      val sb = StringBuilder()
      texts(node, 0, sb)
      val text = sb.toString()
      if (text.isBlank()) return result
      val links = LINK.findAll(text).map { clean(it.value) }.distinct().take(MAX_ITEMS).toList()
      for (l in links) {
        result.add(Entry(service.getString(R.string.nika_la_open, l)) { open(service, l) })
        result.add(Entry(service.getString(R.string.nika_la_copy_link, l)) { copy(service, l) })
      }
      val numbers =
        PHONE.findAll(text)
          .map { it.value.trim() }
          .filter { n -> n.count { it.isDigit() } in 7..15 && links.none { it.contains(n) } && !DATE.matches(n) }
          .distinct()
          .take(MAX_ITEMS)
          .toList()
      for (n in numbers) {
        result.add(Entry(service.getString(R.string.nika_la_call, n)) { dial(service, n) })
        result.add(Entry(service.getString(R.string.nika_la_copy_number, n)) { copy(service, n) })
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("links", "search failed: $e")
    }
    return result
  }

  private fun luhn(digits: String): Boolean {
    var sum = 0
    var alt = false
    for (i in digits.length - 1 downTo 0) {
      var d = digits[i] - '0'
      if (alt) {
        d *= 2
        if (d > 9) d -= 9
      }
      sum += d
      alt = !alt
    }
    return sum % 10 == 0
  }

  /** The numbers of bank cards in the text, as 16 digits. */
  private fun cards(text: String): List<String> =
    CARD.findAll(text)
      .map { it.value to it.value.filter { c -> c.isDigit() } }
      .filter { (raw, digits) -> digits.length == 16 && (luhn(digits) || raw.any { c -> !c.isDigit() }) }
      .map { it.second }
      .distinct()
      .take(MAX_ITEMS)
      .toList()

  private fun host(link: String): String {
    return try {
      val u = if (link.contains("://")) link else "https://" + link
      Uri.parse(u).host?.removePrefix("www.") ?: link
    } catch (e: RuntimeException) {
      link
    }
  }

  /**
   * The groups for the Nika menu: one item "Number" for every number with the submenu (call, copy), and one item "Link"
   * for every link with the submenu (open, copy). When there are several of them, the person chooses the number or the
   * link first, then the action.
   */
  @JvmStatic
  fun groups(service: TalkBackService, node: AccessibilityNodeInfo?): List<Group> {
    val result = ArrayList<Group>()
    try {
      val sb = StringBuilder()
      texts(node, 0, sb)
      val text = sb.toString()
      if (text.isBlank()) return result
      val links = LINK.findAll(text).map { clean(it.value) }.distinct().take(MAX_ITEMS).toList()
      // Version 146: one item for all the links; each link is read in full, then "Go" or "Copy".
      if (links.size == 1) {
        val l = links[0]
        result.add(
          Group(
            service.getString(R.string.nika_la_group_link, l),
            listOf(
              Entry(service.getString(R.string.nika_la_go)) { open(service, l) },
              Entry(service.getString(R.string.nika_la_copy)) { copy(service, l) },
            ),
          )
        )
      } else if (links.size > 1) {
        result.add(
          Group(
            asks = true,
            title = service.getString(R.string.nika_la_group_links, links.size),
            entries = links.map { l ->
              Entry(l) {
                choose(
                  service,
                  l,
                  listOf(
                    service.getString(R.string.nika_la_go) to { open(service, l) },
                    service.getString(R.string.nika_la_copy) to { copy(service, l) },
                  ),
                )
              }
            },
          )
        )
      }
      val numbers =
        PHONE.findAll(text)
          .map { it.value.trim() }
          .filter { n -> n.count { it.isDigit() } in 7..15 && links.none { it.contains(n) } && !DATE.matches(n) }
          .distinct()
          .take(MAX_ITEMS)
          .toList()
      // Version 146: the numbers the same way as the links.
      if (numbers.size == 1) {
        val n = numbers[0]
        result.add(
          Group(
            service.getString(R.string.nika_la_group_number, n),
            listOf(
              Entry(service.getString(R.string.nika_la_dial)) { dial(service, n) },
              Entry(service.getString(R.string.nika_la_copy)) { copy(service, n) },
            ),
          )
        )
      } else if (numbers.size > 1) {
        result.add(
          Group(
            asks = true,
            title = service.getString(R.string.nika_la_group_numbers, numbers.size),
            entries = numbers.map { n ->
              Entry(n) {
                choose(
                  service,
                  n,
                  listOf(
                    service.getString(R.string.nika_la_dial) to { dial(service, n) },
                    service.getString(R.string.nika_la_copy) to { copy(service, n) },
                  ),
                )
              }
            },
          )
        )
      }
      for (c in cards(text)) {
        val shown = c.chunked(4).joinToString(" ")
        result.add(
          Group(
            service.getString(R.string.nika_la_group_card, shown),
            listOf(Entry(service.getString(R.string.nika_la_copy)) { copy(service, c) }),
          )
        )
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("links", "groups failed: $e")
    }
    return result
  }

  /**
   * Nika 843: one item of the menu for everything found: a link, a number or a card by itself when it is the only one,
   * or else the list of them, and what to do is asked after the choice.
   */
  @JvmStatic
  fun oneGroup(service: TalkBackService, node: AccessibilityNodeInfo?): Group? {
    val all = groups(service, node)
    if (all.size < 2) return all.firstOrNull()
    val entries = ArrayList<Entry>()
    for (g in all) {
      // A group with several links or numbers already asks what to do; a single one is asked about here.
      if (g.asks) entries.addAll(g.entries)
      else entries.add(Entry(g.title) { choose(service, g.title, g.entries.map { e -> e.title to { e.run() } }) })
    }
    return Group(service.getString(R.string.nika_links_title), entries)
  }

  /** The action for a gesture or a key: the first link is opened, or the first number is dialed. */
  @JvmStatic
  fun perform(service: TalkBackService): Boolean {
    val list = entries(service, service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY))
    if (list.isEmpty()) {
      say(service, service.getString(R.string.nika_la_none))
    } else {
      list[0].run()
    }
    return true
  }

  /** Version 146: what to do with the chosen link or number (a small list over the screen). */
  private fun choose(service: TalkBackService, title: String, items: List<Pair<String, () -> Unit>>) {
    try {
      val ctx = android.view.ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog_Alert)
      val d =
        android.app.AlertDialog.Builder(ctx)
          .setTitle(title)
          .setItems(items.map { it.first }.toTypedArray<CharSequence>()) { _, w -> items[w].second() }
          .setNegativeButton(android.R.string.cancel, null)
          .create()
      d.window?.let { com.google.android.accessibility.utils.widget.DialogUtils.setWindowTypeToDialog(it) }
      com.google.android.accessibility.utils.widget.DialogUtils.nikaHide(d.window) // Nika 843
      // the menu of Nika closes first
      android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
        try {
          d.show()
        } catch (e: RuntimeException) {
          NikaDiag.log("links", "choose failed: $e")
        }
      }, 300L)
    } catch (e: RuntimeException) {
      NikaDiag.log("links", "choose failed: $e")
    }
  }

  private fun open(service: TalkBackService, link: String) {
    val url = if (link.contains("://")) link else "https://" + link
    service.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  }

  private fun dial(service: TalkBackService, number: String) {
    val n = number.filter { it.isDigit() || it == '+' }
    service.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(n))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  }

  private fun copy(service: TalkBackService, text: String) {
    val cm = service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("nika", text))
    say(service, service.getString(R.string.nika_la_copied))
  }

  private fun say(service: TalkBackService, text: String) {
    service.speechController.speak(
      text,
      SpeechController.QUEUE_MODE_FLUSH_ALL,
      FeedbackItem.FLAG_NO_HISTORY or FeedbackItem.FLAG_FORCE_FEEDBACK_ALL,
      null,
      Performance.EVENT_ID_UNTRACKED,
    )
  }
}
