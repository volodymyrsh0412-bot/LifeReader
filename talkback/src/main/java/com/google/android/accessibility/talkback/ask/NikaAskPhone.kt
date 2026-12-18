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

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.telephony.SmsManager
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/** Nika: the actions of the phone that the helper may do by voice (only in the voice mode). */
object NikaAskPhone {
  private fun log(text: String) = NikaDiag.log("ask", text)

  private fun has(app: Context, p: String): Boolean = app.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

  fun err(message: String): JSONObject = JSONObject().put("error", message)

  private fun ok(message: String): JSONObject = JSONObject().put("result", message)

  private fun confirm(question: String): JSONObject =
    JSONObject()
      .put("status", "confirmation_needed")
      .put("ask_the_person", question)
      .put("instruction", "Ask this to the person and wait for the answer. Only after a clear yes call this function again with the same arguments and confirmed=true. If the person says no, do nothing.")

  /** Starts an activity from the screen reader service, which Android lets do it from the background. */
  @JvmStatic
  fun launch(app: Context, intent: Intent): Boolean {
    return try {
      val ctx: Context = TalkBackService.getInstance() ?: app
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      ctx.startActivity(intent)
      true
    } catch (e: Exception) {
      log("the start failed: " + e)
      false
    }
  }

  private fun digitsOf(s: String): String {
    val plus = s.trim().startsWith("+")
    val d = s.filter { it.isDigit() }
    return if (plus) "+" + d else d
  }

  private val EMERGENCY = setOf("101", "102", "103", "104", "112", "911", "999", "15", "100", "199")

  private fun spokenDigits(n: String): String {
    val d = n.replace("+", "")
    val sb = StringBuilder()
    if (n.startsWith("+")) sb.append("плюс ")
    var i = 0
    while (i < d.length) {
      val end = Math.min(i + 3, d.length)
      sb.append(d, i, end).append(", ")
      i = end
    }
    return sb.toString().trimEnd(',', ' ')
  }

  private fun dial(app: Context, number: String): JSONObject {
    val d = digitsOf(number)
    val plain = d.replace("+", "")
    if (plain.length < 5 || EMERGENCY.contains(plain)) return err("this number cannot be dialed by voice")
    if (!has(app, Manifest.permission.CALL_PHONE)) return err("the person did not allow calls to the program; ask to allow it in the settings of the phone")
    val started = launch(app, Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(d))))
    if (!started) return err("the call did not start")
    NikaAskSession.endSoon(3000)
    return ok("the call is starting; the conversation with you ends now, say a short goodbye")
  }

  // ------------------------------------------------------------------ contacts

  private class Found(val name: String, val numbers: List<String>)

  private fun contacts(app: Context, spoken: String): List<Found>? {
    if (!has(app, Manifest.permission.READ_CONTACTS)) return null
    val map = LinkedHashMap<String, MutableList<String>>()
    try {
      app.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
        null,
        null,
        null,
      )?.use { c ->
        var n = 0
        while (c.moveToNext() && n < 8000) {
          n++
          val name = c.getString(0) ?: continue
          val number = c.getString(1) ?: continue
          if (NikaAskPeople.nameMatches(spoken, name)) {
            val list = map.getOrPut(name) { ArrayList() }
            val d = digitsOf(number)
            if (!list.contains(d)) list.add(d)
          }
        }
      }
    } catch (e: Exception) {
      log("the contacts failed: " + e)
      return null
    }
    return map.entries.map { Found(it.key, it.value) }
  }

  @JvmStatic
  fun callPerson(app: Context, args: JSONObject): JSONObject {
    val spoken = args.optString("name", "").trim()
    if (spoken.isEmpty()) return err("the name is empty")
    val via = args.optString("via", "any").trim().lowercase()
    val action = args.optString("action", "call").trim().lowercase()
    val confirmed = args.optBoolean("confirmed", false)
    val subs = NikaAskPeople.find(app, spoken, via)
    if (subs.size > 1 && subs.map { it.kind }.distinct().size > 1 && via == "any") {
      val kinds = subs.map { NikaAskPeople.kindLabel(app, it.kind) }
      return JSONObject().put("status", "choose").put("ask_the_person", "How to call: " + kinds.joinToString(", ") + "?").put("instruction", "Ask the person and call again with via set.")
    }
    if (subs.isNotEmpty()) {
      val s = subs[0]
      val label = s.names.firstOrNull() ?: spoken
      val way = NikaAskPeople.kindLabel(app, s.kind)
      if (!confirmed) {
        return confirm((if (action == "chat") "Open the chat with " else "Call ") + label + " in " + way + (if (s.kind == "phone") ", number ends with " + s.value.takeLast(3).toList().joinToString(" ") else "") + "? Ask: right?")
      }
      return when (s.kind) {
        "phone" -> dial(app, s.value)
        else -> messenger(app, s, action)
      }
    }
    if (via == "telegram" || via == "viber" || via == "whatsapp") return err("there is no such person in the list of subscribers for " + via)
    val found = contacts(app, spoken) ?: return err("the person did not allow reading the contacts, or the contacts are not available")
    if (found.isEmpty()) return err("there is nobody with this name in the contacts or in the list of subscribers")
    if (found.size > 1) {
      return JSONObject().put("status", "choose").put("candidates", JSONArray(found.map { it.name })).put("instruction", "Read the names to the person, ask who exactly, then call again with the full name.")
    }
    val f = found[0]
    if (!confirmed) return confirm("Call " + f.name + (if (f.numbers.size > 1) " (there are " + f.numbers.size + " numbers, the first one will be used)" else "") + "? Ask: right?")
    return dial(app, f.numbers[0])
  }

  private fun installed(app: Context, pkg: String): Boolean =
    try {
      app.packageManager.getPackageInfo(pkg, 0)
      true
    } catch (e: Exception) {
      false
    }

  private fun messenger(app: Context, s: NikaAskPeople.Sub, action: String): JSONObject {
    val v = s.value.trim()
    val intent: Intent
    when (s.kind) {
      "telegram" -> {
        val digits = digitsOf(v)
        val user = v.removePrefix("https://").removePrefix("http://").removePrefix("t.me/").removePrefix("@").trimEnd('/')
        val uri = if (v.isNotEmpty() && digits.replace("+", "").length >= 8 && digits.replace("+", "").length == v.filter { it.isLetterOrDigit() }.length) "tg://resolve?phone=" + digits.replace("+", "") else "tg://resolve?domain=" + Uri.encode(user)
        intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
      }
      "viber" -> intent = Intent(Intent.ACTION_VIEW, Uri.parse("viber://chat?number=" + Uri.encode(digitsOf(v))))
      "whatsapp" -> {
        intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + digitsOf(v).replace("+", "")))
        if (installed(app, "com.whatsapp")) intent.setPackage("com.whatsapp") else if (installed(app, "com.whatsapp.w4b")) intent.setPackage("com.whatsapp.w4b")
      }
      else -> return err("unknown way")
    }
    if (!launch(app, intent)) return err("the messenger did not open: it may be not installed")
    if (action == "chat") {
      NikaAskSession.endSoon(2500)
      return ok("the chat is opened")
    }
    NikaAskSession.endSoon(2500)
    NikaAskOnce.runAsync {
      Thread.sleep(2500)
      val service = TalkBackService.getInstance()
      val pressed = service != null && NikaAskUi.pressCall(service)
      NikaAskSpeak.say(if (pressed) app.getString(com.google.android.accessibility.talkback.R.string.nika_ask_calling) else app.getString(com.google.android.accessibility.talkback.R.string.nika_ask_nocallbutton))
    }
    return ok("the chat is opened and the call button will be pressed; the conversation with you ends now, say a short goodbye")
  }

  @JvmStatic
  fun callNumber(app: Context, args: JSONObject): JSONObject {
    val number = digitsOf(args.optString("number", ""))
    if (number.replace("+", "").length < 5) return err("the number is too short")
    if (!args.optBoolean("confirmed", false)) return confirm("Call the number " + spokenDigits(number) + "? Read the digits in groups and ask: right?")
    return dial(app, number)
  }

  @JvmStatic
  fun sendSms(app: Context, args: JSONObject): JSONObject {
    val to = args.optString("to", "").trim()
    val text = args.optString("text", "").trim()
    if (to.isEmpty() || text.isEmpty()) return err("the receiver or the text is empty")
    if (!has(app, Manifest.permission.SEND_SMS)) return err("the person did not allow sending SMS to the program")
    var number: String
    var who: String
    if (to.filter { it.isDigit() }.length >= 5 && to.count { it.isLetter() } == 0) {
      number = digitsOf(to)
      who = spokenDigits(number)
    } else {
      val subs = NikaAskPeople.find(app, to, "phone")
      if (subs.isNotEmpty()) {
        number = digitsOf(subs[0].value)
        who = subs[0].names.firstOrNull() ?: to
      } else {
        val found = contacts(app, to) ?: return err("the contacts are not available")
        if (found.isEmpty()) return err("there is nobody with this name")
        if (found.size > 1) return JSONObject().put("status", "choose").put("candidates", JSONArray(found.map { it.name })).put("instruction", "Ask who exactly.")
        number = found[0].numbers[0]
        who = found[0].name
      }
    }
    if (!args.optBoolean("confirmed", false)) return confirm("Send an SMS to " + who + " with the text: " + text + ". Read this to the person and ask: send?")
    return try {
      val sms: SmsManager = if (android.os.Build.VERSION.SDK_INT >= 31) app.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
      val parts = sms.divideMessage(text)
      sms.sendMultipartTextMessage(number, null, parts, null, null)
      ok("the SMS is sent to " + who)
    } catch (e: Exception) {
      log("sms failed: " + e)
      err("the SMS was not sent")
    }
  }

  // ------------------------------------------------------------------ apps

  private val ALIASES =
    mapOf(
      "вайбер" to "viber", "вайбр" to "viber", "телеграм" to "telegram", "телеграмм" to "telegram",
      "ватсап" to "whatsapp", "вотсап" to "whatsapp", "ватсапп" to "whatsapp", "вацап" to "whatsapp",
      "ютуб" to "youtube", "гугл" to "google", "хром" to "chrome", "фейсбук" to "facebook",
      "інстаграм" to "instagram", "месенджер" to "messenger", "тікток" to "tiktok", "зум" to "zoom",
      "скайп" to "skype", "нетфлікс" to "netflix", "спотіфай" to "spotify", "карти" to "maps", "мапи" to "maps",
    )

  @JvmStatic
  fun openApp(app: Context, args: JSONObject): JSONObject {
    val spoken = args.optString("name", "").trim()
    if (spoken.isEmpty()) return err("the name is empty")
    val pm = app.packageManager
    val q = NikaAskPeople.normalize(spoken).let { ALIASES[it] ?: it }
    val list =
      try {
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
          .map { Pair(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
          .distinctBy { it.second }
      } catch (e: Exception) {
        emptyList()
      }
    val exact = list.filter { NikaAskPeople.normalize(it.first) == q }
    val starts = list.filter { NikaAskPeople.normalize(it.first).startsWith(q) }
    val contains = list.filter { NikaAskPeople.normalize(it.first).contains(q) }
    val pick = if (exact.isNotEmpty()) exact else if (starts.isNotEmpty()) starts else contains
    if (pick.isEmpty()) return err("there is no app with this name")
    if (pick.size > 1) return JSONObject().put("status", "choose").put("candidates", JSONArray(pick.take(6).map { it.first })).put("instruction", "Read the names and ask which app.")
    val intent = pm.getLaunchIntentForPackage(pick[0].second) ?: return err("this app cannot be opened")
    return if (launch(app, intent)) ok("the app " + pick[0].first + " is opened") else err("the app did not open")
  }

  // ------------------------------------------------------------------ clock and calendar

  @JvmStatic
  fun setAlarm(app: Context, args: JSONObject): JSONObject {
    val h = args.optInt("hour", -1)
    val m = args.optInt("minute", -1)
    if (h !in 0..23 || m !in 0..59) return err("the time is wrong")
    val i =
      Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, h)
        .putExtra(AlarmClock.EXTRA_MINUTES, m)
        .putExtra(AlarmClock.EXTRA_MESSAGE, args.optString("label", ""))
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    return if (launch(app, i)) ok("the alarm is set for " + h + ":" + (if (m < 10) "0" else "") + m + "; say it to the person") else err("the alarm app did not answer")
  }

  @JvmStatic
  fun showAlarms(app: Context): JSONObject =
    if (launch(app, Intent(AlarmClock.ACTION_SHOW_ALARMS))) ok("the list of alarms is opened") else err("the alarm app did not answer")

  @JvmStatic
  fun setTimer(app: Context, args: JSONObject): JSONObject {
    val sec = args.optInt("seconds", 0)
    if (sec <= 0 || sec > 86400) return err("the length is wrong")
    val i =
      Intent(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, sec)
        .putExtra(AlarmClock.EXTRA_MESSAGE, args.optString("label", ""))
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    return if (launch(app, i)) ok("the timer is started for " + sec + " seconds") else err("the clock app did not answer")
  }

  @JvmStatic
  fun addReminder(app: Context, args: JSONObject): JSONObject {
    val title = args.optString("title", "").trim()
    if (title.isEmpty()) return err("the title is empty")
    val whenText = args.optString("datetime", "").trim()
    val start =
      try {
        LocalDateTime.parse(whenText.take(16)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
      } catch (e: Exception) {
        return err("the date and time must look like 2026-12-18T15:00")
      }
    if (start < System.currentTimeMillis() - 60_000L) return err("this time is already in the past")
    if (!has(app, Manifest.permission.WRITE_CALENDAR) || !has(app, Manifest.permission.READ_CALENDAR)) return err("the person did not allow the calendar to the program")
    val before = Math.max(0, args.optInt("minutes_before", 0))
    return try {
      var calId = -1L
      app.contentResolver.query(
        CalendarContract.Calendars.CONTENT_URI,
        arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY),
        CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + " >= 500 AND " + CalendarContract.Calendars.VISIBLE + " = 1",
        null,
        CalendarContract.Calendars.IS_PRIMARY + " DESC",
      )?.use { c -> if (c.moveToFirst()) calId = c.getLong(0) }
      if (calId < 0) return err("there is no calendar to write to")
      val v = ContentValues()
      v.put(CalendarContract.Events.CALENDAR_ID, calId)
      v.put(CalendarContract.Events.TITLE, title)
      v.put(CalendarContract.Events.DTSTART, start)
      v.put(CalendarContract.Events.DTEND, start + 30 * 60_000L)
      v.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
      v.put(CalendarContract.Events.HAS_ALARM, 1)
      val uri = app.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) ?: return err("the event was not saved")
      val id = uri.lastPathSegment?.toLongOrNull() ?: return err("the event was not saved")
      val r = ContentValues()
      r.put(CalendarContract.Reminders.EVENT_ID, id)
      r.put(CalendarContract.Reminders.MINUTES, before)
      r.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
      app.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, r)
      ok("the reminder is saved in the calendar: " + title + " at " + whenText)
    } catch (e: Exception) {
      log("calendar failed: " + e)
      err("the calendar did not accept the reminder")
    }
  }

  // ------------------------------------------------------------------ other

  @JvmStatic
  fun navigate(app: Context, args: JSONObject): JSONObject {
    val dest = args.optString("destination", "").trim()
    if (dest.isEmpty()) return err("the place is empty")
    val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)))
    if (installed(app, "com.google.android.apps.maps")) maps.setPackage("com.google.android.apps.maps")
    if (launch(app, maps)) return ok("the route to " + dest + " is opened in the maps")
    return if (launch(app, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest))))) ok("the place is opened in the maps") else err("there is no maps app")
  }

  @JvmStatic
  fun setVolume(app: Context, args: JSONObject): JSONObject {
    return try {
      val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      val stream = AudioManager.STREAM_VOICE_CALL
      when (args.optString("direction", "").lowercase()) {
        "up" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
        "down" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
        "max" -> am.setStreamVolume(stream, am.getStreamMaxVolume(stream), 0)
        "min" -> am.setStreamVolume(stream, Math.max(1, am.getStreamMinVolume(stream)), 0)
        else -> return err("direction must be up, down, max or min")
      }
      ok("the volume is changed")
    } catch (e: Exception) {
      err("the volume was not changed")
    }
  }

  @JvmStatic
  fun getInfo(app: Context, args: JSONObject): JSONObject {
    return when (args.optString("kind", "").lowercase()) {
      "time" -> ok(LocalDateTime.now().toLocalTime().withNano(0).toString())
      "date" -> ok(LocalDateTime.now().toLocalDate().toString() + ", " + LocalDateTime.now().dayOfWeek.toString().lowercase())
      "battery" -> {
        val b = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (b == null) {
          err("the battery is not known")
        } else {
          val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
          val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
          val status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
          val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
          JSONObject().put("percent", if (scale > 0) level * 100 / scale else level).put("charging", charging)
        }
      }
      else -> err("kind must be time, date or battery")
    }
  }

  @JvmStatic
  fun rememberName(app: Context, args: JSONObject): JSONObject {
    val name = args.optString("name", "").trim()
    if (name.isEmpty()) return err("the name is empty")
    NikaAskSettings.prefs(app).edit().putString(NikaAskSettings.P_NAME, name).apply()
    val said = args.optString("gender", "unknown").lowercase()
    val auto = NikaAskSettings.addressSetting(app) == "auto"
    var form = NikaAskPeople.addressForm(app)
    if (auto && form == "neutral" && (said == "male" || said == "female")) form = said
    return JSONObject().put("saved", true).put("address_form", form).put("instruction", "Address the person by name, on 'vy', in this form: " + form + ".")
  }

  /** Opens the page of the limits and the payment of the Gemini API. */
  @JvmStatic
  fun openLimitsPage(app: Context) {
    launch(app, Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/usage")))
  }
}
