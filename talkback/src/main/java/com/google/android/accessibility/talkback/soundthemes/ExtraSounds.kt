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

package com.google.android.accessibility.talkback.soundthemes

import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.BatteryManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.google.android.libraries.accessibility.utils.log.LogUtils

/**
 * Plays the sounds of a theme that SandFly has no sound of its own for, such as those of Jieshuo
 * themes: charger, unlock, toast, clipboard, dialog, gestures, scrolling to an end and more. A
 * sound plays only if the theme in use has a file for it.
 */
object ExtraSounds {
  private const val TAG = "ExtraSounds"
  private const val MIN_GAP_MS = 120L

  @Volatile private var paths: Map<String, String> = emptyMap()
  @Volatile private var enabled = true
  private val lastPlayed = HashMap<String, Long>()
  private var receiver: BroadcastReceiver? = null
  private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null
  private var wasFull = false

  /** Sets the theme's sound files, by name, and whether sound feedback is on. */
  @JvmStatic
  fun update(soundPaths: Map<String, String>, soundOn: Boolean) {
    paths = soundPaths
    enabled = soundOn
  }

  /** Plays the theme's sound called [key], if it has one. */
  @JvmStatic
  fun play(key: String) {
    if (!enabled) return
    val path = paths[key] ?: return
    if (path == SoundThemeManifest.NONE) return
    val now = SystemClock.uptimeMillis()
    synchronized(lastPlayed) {
      val last = lastPlayed[key]
      if (last != null && now - last < MIN_GAP_MS) return
      lastPlayed[key] = now
    }
    try {
      val player = MediaPlayer()
      player.setAudioAttributes(
        AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
          .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
          .build()
      )
      player.setDataSource(path)
      player.setOnCompletionListener { it.release() }
      player.setOnErrorListener { mp, _, _ ->
        mp.release()
        true
      }
      player.prepare()
      player.start()
    } catch (e: Exception) {
      LogUtils.w(TAG, "Cannot play %s: %s", key, e)
    }
  }

  /** Starts listening for the charger, unlock and clipboard. Call when the service connects. */
  @JvmStatic
  fun start(context: Context) {
    stop(context)
    val filter =
      IntentFilter().apply {
        addAction(Intent.ACTION_POWER_CONNECTED)
        addAction(Intent.ACTION_POWER_DISCONNECTED)
        addAction(Intent.ACTION_BATTERY_LOW)
        addAction(Intent.ACTION_BATTERY_CHANGED)
        addAction(Intent.ACTION_USER_PRESENT)
      }
    val r =
      object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
          when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> play("powerconnected")
            Intent.ACTION_POWER_DISCONNECTED -> play("powerdisconnected")
            Intent.ACTION_BATTERY_LOW -> play("powerlow")
            Intent.ACTION_USER_PRESENT -> play("unlock")
            Intent.ACTION_BATTERY_CHANGED -> {
              val full =
                intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ==
                  BatteryManager.BATTERY_STATUS_FULL
              if (full && !wasFull) play("powerfull")
              wasFull = full
            }
          }
        }
      }
    ContextCompat.registerReceiver(context, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    receiver = r
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val listener = ClipboardManager.OnPrimaryClipChangedListener { play("copy") }
    clipboard?.addPrimaryClipChangedListener(listener)
    clipListener = listener
  }

  /** Stops listening. Call when the service is destroyed. */
  @JvmStatic
  fun stop(context: Context) {
    receiver?.let {
      try {
        context.unregisterReceiver(it)
      } catch (e: IllegalArgumentException) {
        // Already gone.
      }
    }
    receiver = null
    clipListener?.let { context.getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(it) }
    clipListener = null
  }

  /** Plays the sounds of events: toasts, dialogs, gestures and scrolling. */
  @JvmStatic
  fun onEvent(event: AccessibilityEvent) {
    if (paths.isEmpty()) return
    when (event.eventType) {
      AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
        if (event.className?.toString()?.startsWith("android.widget.Toast") == true) play("toast")
      }
      AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
        if (event.className?.toString()?.contains("Dialog") == true) play("dialog")
      }
      AccessibilityEvent.TYPE_GESTURE_DETECTION_START -> play("gesturestart")
      AccessibilityEvent.TYPE_GESTURE_DETECTION_END -> play("gestureend")
      AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
        val dy = event.scrollDeltaY
        if (dy > 0) play("scrolldown") else if (dy < 0) play("scrollup")
        if (event.maxScrollY > 0) {
          if (event.scrollY <= 0 && dy < 0) play("scrolltop")
          else if (event.scrollY >= event.maxScrollY && dy > 0) play("scrollbottom")
        }
      }
    }
  }
}
