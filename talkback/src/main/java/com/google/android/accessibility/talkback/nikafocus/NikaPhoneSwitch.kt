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

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika 838: turns the location or NFC on and off. With the permission that the USB script gives it is done at once. If there
 * is no permission or the phone refuses, the window of the settings is opened and its switch is pressed. The result is always
 * read from the phone, so Nika never says "on" when nothing changed.
 */
object NikaPhoneSwitch {
  enum class Kind(val words: Regex) {
    LOCATION(
      Regex("location|геолок|місцезнах|місцеполож|розташув|местополож|геодан|геаданы|геапаз|месцазнах|локац|lokaliz", RegexOption.IGNORE_CASE)
    ),
    NFC(Regex("nfc", RegexOption.IGNORE_CASE)),
  }

  private val handler = Handler(Looper.getMainLooper())
  private var busy = false

  private fun isOn(context: Context, kind: Kind): Boolean? =
    try {
      when (kind) {
        Kind.LOCATION -> Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0
        Kind.NFC -> NfcAdapter.getDefaultAdapter(context.applicationContext)?.isEnabled
      }
    } catch (e: RuntimeException) {
      NikaDiag.log("quick", "$kind cannot be read: $e")
      null
    }

  fun toggle(service: TalkBackService, kind: Kind) {
    if (busy) return
    val before = isOn(service, kind)
    if (before == null) {
      NikaQuickActions.say(service, service.getString(R.string.nika_nfc_none))
      return
    }
    busy = true
    if (direct(service, kind, !before)) {
      waitFor(service, kind, !before, 10) { ok -> if (ok) done(service, kind, !before) else window(service, kind, before) }
    } else {
      window(service, kind, before)
    }
  }

  private fun done(service: TalkBackService, kind: Kind, on: Boolean) {
    busy = false
    NikaDiag.log("quick", "$kind is now " + (if (on) "on" else "off"))
    val text =
      when (kind) {
        Kind.LOCATION -> if (on) R.string.nika_location_on else R.string.nika_location_off
        Kind.NFC -> if (on) R.string.nika_nfc_on else R.string.nika_nfc_off
      }
    NikaQuickActions.say(service, service.getString(text))
  }

  private fun stop(service: TalkBackService, text: Int) {
    busy = false
    NikaQuickActions.say(service, service.getString(text))
  }

  @Suppress("DEPRECATION")
  private fun direct(service: TalkBackService, kind: Kind, on: Boolean): Boolean {
    if (service.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) {
      return false
    }
    return try {
      when (kind) {
        Kind.LOCATION ->
          Settings.Secure.putInt(
            service.contentResolver,
            Settings.Secure.LOCATION_MODE,
            if (on) Settings.Secure.LOCATION_MODE_HIGH_ACCURACY else Settings.Secure.LOCATION_MODE_OFF,
          )
        Kind.NFC -> {
          val adapter = NfcAdapter.getDefaultAdapter(service.applicationContext)
          NfcAdapter::class.java.getMethod(if (on) "enable" else "disable").invoke(adapter) == true
        }
      }
    } catch (e: Exception) {
      NikaDiag.log("quick", "$kind cannot be changed at once: " + (e.cause ?: e))
      false
    }
  }

  /** Looks at the real state every 250 ms, [tries] times. */
  private fun waitFor(service: TalkBackService, kind: Kind, on: Boolean, tries: Int, result: (Boolean) -> Unit) {
    if (isOn(service, kind) == on) result(true)
    else if (tries <= 0) result(false)
    else handler.postDelayed({ waitFor(service, kind, on, tries - 1, result) }, 250L)
  }

  private fun window(service: TalkBackService, kind: Kind, before: Boolean) {
    if ((service.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true) {
      stop(service, R.string.nika_switch_locked)
      return
    }
    val action = if (kind == Kind.NFC) Settings.ACTION_NFC_SETTINGS else Settings.ACTION_LOCATION_SOURCE_SETTINGS
    val old = service.rootInActiveWindow?.windowId ?: -1
    try {
      service.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    } catch (e: RuntimeException) {
      NikaDiag.log("quick", "no window of the settings for $kind: $e")
      stop(service, R.string.nika_switch_failed)
      return
    }
    handler.postDelayed({ search(service, kind, before, old, 10) }, 700L)
  }

  private fun search(service: TalkBackService, kind: Kind, before: Boolean, oldWindow: Int, tries: Int) {
    val root = service.rootInActiveWindow
    val node = if (root == null || root.windowId == oldWindow) null else find(root, kind, before)
    if (node == null) {
      if (tries > 0) {
        handler.postDelayed({ search(service, kind, before, oldWindow, tries - 1) }, 400L)
      } else {
        NikaDiag.log("quick", "the switch of $kind is not found in " + root?.packageName)
        stop(service, R.string.nika_switch_by_hand)
      }
      return
    }
    var target: AccessibilityNodeInfo? = node
    while (target != null && !target.isClickable) target = target.parent
    val pressed = (target ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    NikaDiag.log("quick", "the switch of $kind is pressed: $pressed")
    waitFor(service, kind, !before, 14) { ok ->
      if (ok) {
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        handler.postDelayed({ done(service, kind, !before) }, 700L)
      } else {
        stop(service, R.string.nika_switch_by_hand)
      }
    }
  }

  /** The switch whose row has the name; or the only switch of the window. Any other switch is never pressed. */
  private fun find(root: AccessibilityNodeInfo, kind: Kind, before: Boolean): AccessibilityNodeInfo? {
    val all = NikaQuickActions.nodes(root).filter { it.isCheckable && it.isEnabled }
    val named = all.firstOrNull { it.isChecked == before && kind.words.containsMatchIn(row(it)) }
    return named ?: all.singleOrNull()?.takeIf { it.isChecked == before }
  }

  /** The texts of the row of the switch: the biggest parent that has only this switch. */
  private fun row(node: AccessibilityNodeInfo): String {
    var best = NikaQuickActions.nodes(node)
    var parent = node.parent
    var up = 0
    while (parent != null && up < 4) {
      val inside = NikaQuickActions.nodes(parent)
      if (inside.count { it.isCheckable } > 1 || inside.size > 14) break
      best = inside
      parent = parent.parent
      up++
    }
    return best.joinToString(" ") { (it.text ?: "").toString() + " " + (it.contentDescription ?: "") }
  }
}
