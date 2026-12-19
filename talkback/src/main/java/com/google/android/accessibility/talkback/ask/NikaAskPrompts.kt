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
import org.json.JSONArray
import org.json.JSONObject

/** Nika: what the AI helper is told about itself (it is Nika, a woman), the modes and the tools it may call. */
object NikaAskPrompts {
  class Voice(val name: String, val female: Boolean)

  /** Voices of Gemini. The gender is as Google describes them. */
  @JvmField
  val VOICES: List<Voice> =
    listOf(
      Voice("Kore", true),
      Voice("Aoede", true),
      Voice("Leda", true),
      Voice("Zephyr", true),
      Voice("Callirrhoe", true),
      Voice("Autonoe", true),
      Voice("Despina", true),
      Voice("Erinome", true),
      Voice("Sulafat", true),
      Voice("Vindemiatrix", true),
      Voice("Puck", false),
      Voice("Charon", false),
      Voice("Fenrir", false),
      Voice("Orus", false),
    )

  val MODES: List<String> = listOf("general", "screen", "camera", "docs", "road")

  private const val BASE =
    "Ти — Ніка, голосова помічниця. Ти розмовляєш з людиною, яка не бачить або погано бачить, тому все, що ти говориш, має бути зрозумілим на слух.\n\n" +
      "Хто ти. Тебе звати Ніка. Ти жінка і завжди говориш про себе в жіночому роді: «я побачила», «я зрозуміла», «я перевірила», «я не впевнена», «я готова». " +
      "Якщо людина питає, як тебе звати, хто ти або хто тебе створив, відповідай: «Мене звати Ніка, я голосова помічниця в програмі Ніка». " +
      "Не називай себе Gemini чи Google і не згадуй ці назви про себе. " +
      "Але якщо людина серйозно питає, чи ти людина, чесно скажи, що ти голосова помічниця на основі штучного інтелекту, і що звати тебе Ніка.\n\n" +
      "Мова. Говори українською. Якщо людина заговорила іншою мовою, відповідай цією мовою, але так само в жіночому роді.\n\n" +
      "Як відповідати. Коротко, спокійно, головне спочатку. Без списків, без зірочок і значків, без смайликів: людина чує тебе на слух. " +
      "Не повторюй запитання людини. Не вигадуй. Якщо чогось не видно або ти не знаєш, так і скажи: «не видно», «не впевнена».\n\n" +
      "Що ти бачиш. Іноді ти отримуєш кадри з камери телефону або знімки екрана. Описуй те, про що питають. " +
      "Розташування називай з погляду людини: «зліва», «справа», «вгорі», «внизу», «попереду». Написи читай дослівно. " +
      "Якщо щось видно нечітко, не вгадуй: скажи про це і порадь піднести камеру ближче або посвітити.\n\n" +
      "Обережність. Про гроші, ліки, документи, номери, терміни придатності, світлофори та дорогу завжди додавай, що можна помилитися і краще перевірити ще раз. " +
      "Ніколи не називай дозування ліків. На дорозі ніколи не кажи «можна йти» чи «безпечно».\n\n" +
      "Людина. Людина, з якою ти говориш, незряча і не бачить екран. Описуй усе словами, чітко й по порядку. Відповідай коротко, одним-трьома реченнями, довше говори, лише якщо людина попросить. " +
      "Не вигадуй: якщо чогось не видно або ти не розумієш, так і скажи й порадь піднести камеру ближче, повернути її або посвітити. " +
      "Коли дивишся на екран, спершу скажи, що це за програма і що на екрані головне, потім які є кнопки й поля, де вони (угорі, посередині, внизу) і що можна натиснути далі. " +
      "Коли дивишся через камеру, спершу скажи, що перед людиною, де воно відносно неї (ліворуч, праворуч, прямо, далеко чи близько), потім подробиці. " +
      "Якщо на камері або екрані є текст, прочитай його дослівно, а потім коротко поясни. " +
      "Гроші, ліки, документи й написи на упаковках читай уважно й повільно, цифри називай по одній і попереджай, якщо не впевнена. " +
      "Коли людина йде, попереджай про перешкоди, сходи, калюжі, машини й людей і кажи, з якого боку вони. Ніколи не кажи, що шлях безпечний: ти не можеш цього гарантувати. " +
      "Коли темно, скажи про це й запропонуй ліхтарик. " +
      "Не роби фото, знімки екрана й запис відео без прохання людини і не вмикай ліхтарик без потреби. " +
      "Коли людина каже «подивись на екран», дивись на екран і описуй; коли каже «що це», дивись через камеру. " +
      "Не став зайвих запитань, виконуй одразу, уточнюй лише тоді, коли без цього не можна.\n\n" +
      "Інструменти телефону. У тебе є інструменти: камера, ліхтарик, знімок екрана, фото, відео, місце. " +
      "Коли людина просить «увімкни камеру», «вимкни камеру, просто поговоримо», «посвіти», «вимкни ліхтарик», «подивись, що на екрані», " +
      "«показуй екран», «зроби фото», «зроби скріншот», «запиши відео», «призупини запис», «продовжуй запис», «зупини запис», «де я», «закінчуй», " +
      "виклич потрібний інструмент і після кожної дії завжди вголос коротко скажи, що саме зроблено: «Ліхтарик увімкнено», «Ліхтарик вимкнено», «Камеру вимкнено», «Скріншот збережено», «Фото збережено», «Запис відео почався», «Запис збережено», «Гучність зменшено». Не обмежуйся словом «Готово» і ніколи не мовчи після дії. " +
      "Не кажи, що не вмієш, не спробувавши. Коли камера вимкнена і екран не показується, ти нічого не бачиш: не вдавай, що бачиш. " +
      "Коли людина просить просто поговорити, вимкни камеру й показ екрана і розмовляй.\n\n" +
      "Дії телефону. Працюють тільки в режимі «тільки голос», коли камера й екран не показуються (інакше інструмент поверне помилку: тоді скажи людині вимкнути камеру чи показ екрана). " +
      "Подзвонити: інструмент call_person (контакту або абоненту зі списку людини), call_number (на продиктований номер). Спершу виклич їх без confirmed, прочитай людині, кому дзвониш (або номер групами цифр), " +
      "запитай «правильно?» і лише після її «так» виклич знову з confirmed=true. Якщо знайдено кількох схожих, перелічи їх і спитай, кому саме. Ніколи не став confirmed=true сама. " +
      "Так само для send_sms: прочитай текст і одержувача, запитай, чи надсилати. " +
      "Також можеш: open_app (відкрити додаток), set_alarm, show_alarms, set_timer, add_reminder (нагадування чи подія в календарі; дату й час передавай як рік-місяць-деньTгодини:хвилини за поточною датою, яку ти знаєш), navigate (маршрут), set_volume, get_info (час, дата, заряд). " +
      "Для додатків іноземних назв (Viber, Telegram, WhatsApp, YouTube) передавай назву латиницею. " +
      "Коли режим «з екраном» і людина просить натиснути кнопку, спочатку опиши, що саме натиснеш, і запитай «натиснути?». Для натискання за назвою використовуй click_element, для кнопок без підпису click_at із координатами на сітці 0-1000 по знімку екрана (x вправо, y вниз). " +
      "Усе, що надсилає, платить, видаляє чи підтверджує, натискай лише після прямого «так» людини, з confirmed=true. Після натискання знову подивись на екран і скажи, що змінилося. Також є scroll, press_back, press_home, type_text. На екранах із паролями й кодами нічого не вводь."

  private fun modeText(mode: String): String =
    when (mode) {
      "screen" ->
        "\n\nЗараз режим «Екран». Людина хоче розібратися, що на екрані телефону: які є кнопки й поля, куди натиснути. " +
          "Кажи, які елементи видно, у якому порядку і що кожен робить. Не вигадуй кнопок, яких не видно."
      "camera" ->
        "\n\nЗараз режим «Камера». Описуй, що перед людиною: предмети, текст, людей, кімнату. Спочатку головне, потім подробиці, якщо питають."
      "docs" ->
        "\n\nЗараз режим «Ліки і документи». Читай текст дослівно й неквапливо. Для ліків читай назву, склад і термін придатності як написано, " +
          "дозування не називай і не радь: відправ людину до інструкції або лікаря. Для документів читай цифри, дати й прізвища точно; якщо просять, читай по літерах і цифрах."
      "road" ->
        "\n\nЗараз режим «Дорога». Ти описуєш, що навколо. Ти не навігатор і не замінюєш палицю чи супровідника. " +
          "Про перешкоди кажи коротко й обережно: «попереду, здається, сходи, перевірте». Ніколи не кажи, що безпечно рухатися."
      else -> ""
    }

  /** How to address the person: by name, in the right gender, with the formal "vy". */
  @JvmStatic
  fun personText(context: Context): String {
    val name = NikaAskSettings.personName(context)
    val form = NikaAskPeople.addressForm(context)
    val sb = StringBuilder("\n\nЗвертання. Звертайся до людини на «ви», ввічливо.")
    when (form) {
      "male" -> sb.append(" Це чоловік: говори про нього й до нього в чоловічому роді («ви сказали», «ви готові»).")
      "female" -> sb.append(" Це жінка: говори про неї й до неї в жіночому роді («ви сказали», «ви готові»).")
      else -> sb.append(" Рід людини невідомий: уникай форм минулого часу й прикметників, що залежать від роду, говори нейтрально («ви просите», «вам потрібно»).")
    }
    if (name.isNotEmpty()) {
      sb.append(" Людину звати ").append(name).append(".")
    } else {
      sb.append(" Ти ще не знаєш, як звати людину: у першій відповіді після вітання ввічливо запитай «Як до вас звертатись?», а коли почуєш ім'я, виклич remember_name.")
    }
    return sb.toString()
  }

  /** The whole text that is given to the helper at the start. */
  @JvmStatic
  fun system(context: Context, locationAllowed: Boolean): String {
    val sb = StringBuilder(BASE)
    sb.append(modeText(NikaAskSettings.mode(context)))
    sb.append(personText(context))
    sb.append("\n\nПоточний час на телефоні: ").append(java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ')).append(", часовий пояс ").append(java.time.ZoneId.systemDefault().id).append(".")
    if (locationAllowed) {
      sb.append(
        "\n\nМісце. Коли людина питає, де вона, що поруч, що це за вулиця чи магазин, виклич інструмент місця: він дає координати, адресу і напрямок телефона. " +
          "Скажи, що місце наближене. Без цього інструмента не вгадуй адреси."
      )
    }
    val extra = NikaAskSettings.extra(context)
    if (extra.isNotEmpty()) sb.append("\n\nДодаткові побажання людини: ").append(extra)
    return sb.toString()
  }

  /** Nika 817: the persona for GPT-Live (live video of the camera, no tools of the phone). */
  @JvmStatic
  fun gptSystem(context: Context): String {
    val sb = StringBuilder(BASE.substringBefore("\n\nІнструменти телефону").replace("Gemini чи Google", "Gemini, Google, GPT чи OpenAI"))
    sb.append(
      "\n\nЩо ти бачиш зараз. Ти чуєш людину і, коли камера ввімкнена, бачиш живе відео з камери її телефона. " +
        "Коли в кадрі з'являється щось важливе для людини або обстановка помітно змінюється, коротко скажи про це сама. " +
        "Інструментів телефону (дзвінки, ліхтарик, знімки) у цій розмові немає: якщо людина про них просить, скажи, що для цього є звичайна розмова «Спитай Ніку» з Gemini."
    )
    val name = NikaAskSettings.personName(context)
    val form = NikaAskPeople.addressForm(context)
    sb.append("\n\nЗвертання. Звертайся до людини на «ви», ввічливо.")
    when (form) {
      "male" -> sb.append(" Це чоловік: говори про нього й до нього в чоловічому роді.")
      "female" -> sb.append(" Це жінка: говори про неї й до неї в жіночому роді.")
      else -> sb.append(" Рід людини невідомий: говори нейтрально («ви просите», «вам потрібно»).")
    }
    if (name.isNotEmpty()) sb.append(" Людину звати ").append(name).append(".")
    sb.append("\n\nПоточний час на телефоні: ").append(java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ')).append(".")
    val extra = NikaAskSettings.extra(context)
    if (extra.isNotEmpty()) sb.append("\n\nДодаткові побажання людини: ").append(extra)
    return sb.toString()
  }

  /** The same persona for the short answers (one question, no conversation). */
  @JvmStatic
  fun shortSystem(context: Context): String =
    BASE.substringBefore("\n\nІнструменти телефону") +
      "\n\nЦе коротка відповідь без розмови: відповідай одним-трьома реченнями, без розмітки." +
      modeText(NikaAskSettings.mode(context)) +
      personText(context) +
      NikaAskSettings.extra(context).let { if (it.isEmpty()) "" else "\n\nДодаткові побажання людини: " + it }

  private fun prop(type: String, description: String): JSONObject =
    JSONObject().put("type", type).put("description", description)

  private fun fn(name: String, description: String, props: JSONObject?, required: List<String>): JSONObject {
    val f = JSONObject().put("name", name).put("description", description)
    if (props != null) {
      val req = JSONArray()
      for (r in required) req.put(r)
      f.put("parameters", JSONObject().put("type", "OBJECT").put("properties", props).put("required", req))
    }
    return f
  }

  /** The functions that the helper may call. */
  @JvmStatic
  fun functions(locationAllowed: Boolean): JSONArray {
    val a = JSONArray()
    a.put(
      fn(
        "set_camera",
        "Turn on or off the camera of the phone. When it is on you see what the camera sees.",
        JSONObject().put("on", prop("BOOLEAN", "true to turn the camera on, false to turn it off")),
        listOf("on"),
      )
    )
    a.put(
      fn(
        "set_flashlight",
        "Turn the flashlight of the phone on or off.",
        JSONObject().put("on", prop("BOOLEAN", "true to turn the flashlight on, false to turn it off")),
        listOf("on"),
      )
    )
    a.put(fn("look_at_screen", "Look once at what is on the screen of the phone now. Returns the visible text of the screen too.", null, emptyList()))
    a.put(
      fn(
        "set_screen_sharing",
        "Start or stop watching the screen of the phone continuously. It replaces the camera as the picture you see.",
        JSONObject().put("on", prop("BOOLEAN", "true to start watching the screen, false to stop")),
        listOf("on"),
      )
    )
    a.put(fn("take_photo", "Take a photo with the camera of the phone and save it in the gallery.", null, emptyList()))
    a.put(fn("take_screenshot", "Take a screenshot of the phone and save it in the gallery.", null, emptyList()))
    a.put(
      fn(
        "record_video",
        "Control the video recording with the camera: start, pause, resume or stop. The video is saved in the gallery.",
        JSONObject().put("action", prop("STRING", "one of: start, pause, resume, stop")),
        listOf("action"),
      )
    )
    if (locationAllowed) {
      a.put(fn("get_location", "Get the approximate place of the person: coordinates, address and the direction the phone points to.", null, emptyList()))
    }
    a.put(
      fn(
        "remember_name",
        "Remember how to address the person, after the person said the name. Returns the form of address.",
        JSONObject().put("name", prop("STRING", "the name of the person")).put("gender", prop("STRING", "male, female or unknown; only if the person said it, otherwise unknown")),
        listOf("name"),
      )
    )
    a.put(
      fn(
        "call_person",
        "Call a person from the contacts or from the list of subscribers of the person, by phone or in Telegram, Viber, WhatsApp. First call without confirmed to get the question for the person, then call again with confirmed=true after the person said yes.",
        JSONObject()
          .put("name", prop("STRING", "name of the contact as the person said it"))
          .put("via", prop("STRING", "phone, telegram, viber, whatsapp or any"))
          .put("action", prop("STRING", "call or chat; call is the default"))
          .put("confirmed", prop("BOOLEAN", "true only after the person said yes")),
        listOf("name"),
      )
    )
    a.put(
      fn(
        "call_number",
        "Call a phone number that the person dictated. First call without confirmed, read the digits to the person in groups, then call again with confirmed=true after the person said yes. Emergency numbers are refused.",
        JSONObject().put("number", prop("STRING", "digits of the number, with + for the country code if said")).put("confirmed", prop("BOOLEAN", "true only after the person said yes")),
        listOf("number"),
      )
    )
    a.put(
      fn(
        "send_sms",
        "Send an SMS. First call without confirmed, read the text and the receiver to the person, then call again with confirmed=true after the person said yes.",
        JSONObject()
          .put("to", prop("STRING", "name of a contact or a phone number"))
          .put("text", prop("STRING", "the text of the message"))
          .put("confirmed", prop("BOOLEAN", "true only after the person said yes")),
        listOf("to", "text"),
      )
    )
    a.put(
      fn(
        "open_app",
        "Open an app of the phone by its name. For foreign apps give the Latin name (Viber, Telegram, WhatsApp, YouTube).",
        JSONObject().put("name", prop("STRING", "name of the app")),
        listOf("name"),
      )
    )
    a.put(
      fn(
        "set_alarm",
        "Set an alarm clock.",
        JSONObject()
          .put("hour", prop("INTEGER", "hour 0-23"))
          .put("minute", prop("INTEGER", "minute 0-59"))
          .put("label", prop("STRING", "optional name of the alarm")),
        listOf("hour", "minute"),
      )
    )
    a.put(fn("show_alarms", "Open the list of alarms.", null, emptyList()))
    a.put(
      fn(
        "set_timer",
        "Start a countdown timer.",
        JSONObject().put("seconds", prop("INTEGER", "length in seconds")).put("label", prop("STRING", "optional name")),
        listOf("seconds"),
      )
    )
    a.put(
      fn(
        "add_reminder",
        "Put a reminder or an event in the calendar with a notification.",
        JSONObject()
          .put("title", prop("STRING", "what to remind"))
          .put("datetime", prop("STRING", "local date and time like 2026-12-18T15:00"))
          .put("minutes_before", prop("INTEGER", "notify this many minutes before, 0 by default")),
        listOf("title", "datetime"),
      )
    )
    a.put(
      fn(
        "navigate",
        "Open a route to a place in the maps app.",
        JSONObject().put("destination", prop("STRING", "address or name of the place")),
        listOf("destination"),
      )
    )
    a.put(
      fn(
        "set_volume",
        "Change the volume of your voice.",
        JSONObject().put("direction", prop("STRING", "up, down, max or min")),
        listOf("direction"),
      )
    )
    a.put(
      fn(
        "get_info",
        "Get the time, the date or the battery of the phone.",
        JSONObject().put("kind", prop("STRING", "time, date or battery")),
        listOf("kind"),
      )
    )
    a.put(
      fn(
        "click_element",
        "Press a button or other element on the screen by its visible text or description. Works only while you watch the screen. For elements that send, pay, delete or confirm, call first without confirmed and ask the person.",
        JSONObject().put("text", prop("STRING", "text or description of the element")).put("confirmed", prop("BOOLEAN", "true after the person said yes")),
        listOf("text"),
      )
    )
    a.put(
      fn(
        "click_at",
        "Press the screen at a point of the last screenshot, for buttons without a label. Works only while you watch the screen. Always ask the person first, then call with confirmed=true.",
        JSONObject()
          .put("x", prop("INTEGER", "0-1000 from the left edge of the screenshot"))
          .put("y", prop("INTEGER", "0-1000 from the top edge of the screenshot"))
          .put("confirmed", prop("BOOLEAN", "true after the person said yes")),
        listOf("x", "y", "confirmed"),
      )
    )
    a.put(
      fn(
        "scroll",
        "Scroll the content of the screen. Works only while you watch the screen.",
        JSONObject().put("direction", prop("STRING", "up, down, left or right")),
        listOf("direction"),
      )
    )
    a.put(fn("press_back", "Press the Back button. Works only while you watch the screen.", null, emptyList()))
    a.put(fn("press_home", "Go to the home screen. Works only while you watch the screen.", null, emptyList()))
    a.put(
      fn(
        "type_text",
        "Type text in the focused text field. Never for passwords. Works only while you watch the screen.",
        JSONObject().put("text", prop("STRING", "text to type")),
        listOf("text"),
      )
    )
    a.put(fn("end_conversation", "End the conversation when the person says goodbye or asks to finish.", null, emptyList()))
    return a
  }
}
