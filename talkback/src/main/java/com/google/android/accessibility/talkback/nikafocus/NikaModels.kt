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

/** Nika 838: the models that OpenAI turned off in December 2026 are replaced by the model that works. */
object NikaModels {
  const val OPENAI = "gpt-6-luna"
  private val DEAD = setOf("gpt-5", "gpt-5-mini", "gpt-5-nano", "gpt-5-2025-08-07", "gpt-5-mini-2025-08-07", "gpt-5-nano-2025-08-07")

  @JvmStatic fun alive(model: String): String = if (model.trim().lowercase() in DEAD) OPENAI else model
}
