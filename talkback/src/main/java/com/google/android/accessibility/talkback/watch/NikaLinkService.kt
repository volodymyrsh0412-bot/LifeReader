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

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/** Nika 839: Google Play services start it when Nika on the other device sends something. Without a watch it never runs. */
class NikaLinkService : WearableListenerService() {
  override fun onMessageReceived(event: MessageEvent) {
    NikaLink.received(applicationContext, event.path, event.data)
  }
}
