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

package ua.nika;

/**
 * Nika 824: the screen reader under its own name. The old service has the name of the service of Google TalkBack, and
 * some phones (OnePlus, OPPO, Realme) turn it off after a restart. When this one starts while the old one still runs,
 * the old one turns itself off, so only one Nika speaks.
 */
public class NikaService extends com.google.android.marvin.talkback.TalkBackService {
  @Override
  public void onCreate() {
    com.google.android.accessibility.talkback.TalkBackService old =
        com.google.android.accessibility.talkback.TalkBackService.getInstance();
    if (old != null && old != this) {
      try {
        com.google.android.accessibility.utils.NikaDiag.log("autostart", "the new service starts: the old one turns itself off");
        old.disableSelf();
      } catch (RuntimeException e) {
        // skip
      }
    }
    super.onCreate();
  }
}
