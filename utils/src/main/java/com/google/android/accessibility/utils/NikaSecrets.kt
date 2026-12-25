/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.utils

/** Nika 837: finds the keys of the services in a text, so that they do not get into the diary. */
object NikaSecrets {
  private val KEYS =
    Regex(
      "AIza[0-9A-Za-z_\\-]{20,}|AQ\\.[0-9A-Za-z_\\-]{20,}|sk-[0-9A-Za-z_\\-]{16,}|gsk_[0-9A-Za-z]{16,}|xai-[0-9A-Za-z_\\-]{16,}|" +
        "gh[pousr]_[0-9A-Za-z]{20,}|github_pat_[0-9A-Za-z_]{20,}|\\b[0-9]{8,11}:[0-9A-Za-z_\\-]{30,}"
    )
  private val SETTING = Regex("(key|pass|token|secret)$", RegexOption.IGNORE_CASE)

  @JvmStatic fun hide(text: String): String = if (text.length < 20) text else KEYS.replace(text, "[key hidden]")

  /** Whether a setting of a script with this name keeps a key or a password. */
  @JvmStatic fun isSecretSetting(name: String): Boolean = SETTING.containsMatchIn(name)
}
