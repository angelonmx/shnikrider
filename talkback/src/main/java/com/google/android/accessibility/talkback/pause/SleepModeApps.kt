/*
 * Copyright 2026 Shnikrider contributors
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

package com.google.android.accessibility.talkback.pause

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.util.AttributeSet
import android.view.accessibility.AccessibilityEvent
import androidx.preference.MultiSelectListPreference

/**
 * Sleep mode for chosen apps, like NVDA's: while one of them is shown, Shnikrider pauses itself,
 * so the app's own speech or screen reader support works alone, and it resumes when another app
 * is shown. A pause that the user started is left alone. The volume-down triple press and the
 * other ways to resume a pause work in sleep mode too.
 */
object SleepModeApps {
  const val PREF_KEY = "pref_sleep_mode_apps"

  /** True while the pause in effect was started by sleep mode. */
  @Volatile private var sleeping = false

  /** The apps in which Shnikrider sleeps. */
  @JvmStatic
  fun apps(prefs: SharedPreferences): Set<String> =
    prefs.getStringSet(PREF_KEY, emptySet()) ?: emptySet()

  /**
   * Call for every accessibility event, before a paused Shnikrider drops it. Pauses or resumes
   * when a different app's window comes to the front.
   */
  @JvmStatic
  fun onEvent(controller: PauseController?, prefs: SharedPreferences?, event: AccessibilityEvent) {
    if (controller == null || prefs == null) return
    if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
    val pkg = event.packageName?.toString() ?: return
    val sleepApps = apps(prefs)
    if (sleepApps.isEmpty() && !sleeping) return
    if (pkg in sleepApps) {
      if (!PauseController.isPaused()) {
        sleeping = true
        controller.pause()
      }
    } else if (sleeping && !IGNORED.any { pkg.contains(it, ignoreCase = true) }) {
      sleeping = false
      if (PauseController.isPaused()) controller.resume()
    }
    // A pause that ended some other way is not sleep mode any more.
    if (sleeping && !PauseController.isPaused()) sleeping = false
  }

  /** Windows that open over an app without leaving it, such as the keyboard and system panels. */
  private val IGNORED = listOf("inputmethod", "keyboard", "systemui")
}

/** The list of apps for sleep mode: every app with a launcher icon, by name. */
class SleepModeAppsPreference(context: Context, attrs: AttributeSet?) :
  MultiSelectListPreference(context, attrs) {
  init {
    val pm = context.packageManager
    val launcher =
      android.content.Intent(android.content.Intent.ACTION_MAIN)
        .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
    val apps =
      pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        .distinctBy { it.first }
        .sortedBy { it.second.lowercase() }
    entries = apps.map { it.second }.toTypedArray()
    entryValues = apps.map { it.first }.toTypedArray()
  }
}
