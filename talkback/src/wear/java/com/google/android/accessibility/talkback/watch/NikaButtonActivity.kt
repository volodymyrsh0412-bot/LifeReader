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

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.google.android.accessibility.talkback.R

/**
 * Nika 835: the program "Nika: button". A watch can open a program by a double press of its button, and this program
 * runs the action chosen in the settings of Nika (the voice command by default).
 */
open class NikaButtonActivity : Activity() {
  protected open val number = 1

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (!NikaWatch.button(number)) Toast.makeText(this, R.string.nika_wa_service_off, Toast.LENGTH_LONG).show()
    finish()
  }
}

/** Nika 839: the second and the third program for the button. */
class NikaButton2Activity : NikaButtonActivity() {
  override val number = 2
}

class NikaButton3Activity : NikaButtonActivity() {
  override val number = 3
}
