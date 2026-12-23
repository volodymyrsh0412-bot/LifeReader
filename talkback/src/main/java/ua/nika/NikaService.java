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
 * Nika 824: the screen reader under its own name ("Nika 2"). Nika 828: it is not needed any more. It stays only so
 * that the people who use it keep speech at the update: it moves them back to the old service, which then hides it.
 */
public class NikaService extends com.google.android.marvin.talkback.TalkBackService {}
