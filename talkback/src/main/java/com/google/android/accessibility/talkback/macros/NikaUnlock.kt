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

package com.google.android.accessibility.talkback.macros

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.UserManager
import com.google.android.accessibility.utils.NikaDiag

/**
 * Nika: after a restart of the phone the service starts before the first unlock, when the storage of the application is
 * still closed (SharedPreferences then throw IllegalStateException and the service crashed). The work of Nika that needs
 * this storage waits for the unlock.
 */
object NikaUnlock {
  @Volatile private var unlocked = false

  /** True when the storage of the application is open. */
  @JvmStatic
  fun ready(context: Context): Boolean {
    if (unlocked) return true
    val open =
      try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
          context.getSystemService(UserManager::class.java)?.isUserUnlocked ?: true
        } else {
          true
        }
      } catch (e: Throwable) {
        true
      }
    if (open) unlocked = true
    return open
  }

  /** Runs the task now, or after the first unlock of the phone. A failure of the task does not stop the service. */
  @JvmStatic
  fun run(context: Context, task: Runnable) {
    if (ready(context)) {
      safe(task)
      return
    }
    val receiver =
      object : BroadcastReceiver() {
        private var done = false

        override fun onReceive(c: Context, intent: Intent?) {
          if (done) return
          done = true
          unlocked = true
          try {
            context.unregisterReceiver(this)
          } catch (e: Throwable) {
            // skip
          }
          safe(task)
        }
      }
    try {
      context.registerReceiver(receiver, IntentFilter(Intent.ACTION_USER_UNLOCKED))
    } catch (e: Throwable) {
      return
    }
    if (ready(context)) receiver.onReceive(context, null)
  }

  private fun safe(task: Runnable) {
    try {
      task.run()
    } catch (e: Throwable) {
      try {
        NikaDiag.log("unlock", "the task failed: $e")
      } catch (e2: Throwable) {
        // skip
      }
    }
  }
}
