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

package com.google.android.accessibility.talkback.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.accessibility.talkback.R
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Backs up everything Shnikrider keeps, and restores it: the settings, and the files of sound
 * themes, scripts and labels. The backup is a ZIP file in the folder Shnikrider in the root of the
 * internal storage, which is created when it is missing. A folder in the root is only open to an
 * app with All files access on Android 11 and later, so the backup asks for it when it is off.
 */
object FolderBackup {
  private const val FOLDER_NAME = "Shnikrider"
  private const val SETTINGS_ENTRY = "settings.json"
  private const val FILES_PREFIX = "files/"
  private const val DEVICE_FILES_PREFIX = "device-files/"
  private const val MAX_SETTINGS_BYTES = 5 * 1024 * 1024
  private val executor = Executors.newSingleThreadExecutor()

  /** The visible folder of Shnikrider in the root of the internal storage. */
  @JvmStatic
  fun folder(): File = File(Environment.getExternalStorageDirectory(), FOLDER_NAME)

  /** Sets up Back up everything and Restore everything on the Back up and restore screen. */
  @JvmStatic
  fun setUpPreferences(fragment: PreferenceFragmentCompat) {
    fragment.findPreference<Preference>(fragment.getString(R.string.pref_folder_backup_export_key))
      ?.setOnPreferenceClickListener {
        run(fragment, export = true)
        true
      }
    fragment.findPreference<Preference>(fragment.getString(R.string.pref_folder_backup_import_key))
      ?.setOnPreferenceClickListener {
        run(fragment, export = false)
        true
      }
  }

  private fun hasAccess(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

  private fun run(fragment: PreferenceFragmentCompat, export: Boolean) {
    val context = fragment.requireContext().applicationContext
    if (!hasAccess()) {
      toast(context, R.string.folder_backup_needs_access)
      val intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:" + context.packageName),
          )
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      try {
        fragment.startActivity(intent)
      } catch (e: RuntimeException) {
        fragment.startActivity(
          Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
      }
      return
    }
    executor.execute {
      try {
        if (export) {
          val file = exportTo(context)
          toast(context, context.getString(R.string.folder_backup_exported, file.absolutePath))
        } else if (importLatest(context)) {
          toast(context, context.getString(R.string.folder_backup_imported))
        } else {
          toast(context, context.getString(R.string.folder_backup_none, folder().absolutePath))
        }
      } catch (e: Throwable) {
        toast(context, context.getString(R.string.folder_backup_failed))
      }
    }
  }

  /** The directories of Shnikrider's own files, by the prefix they have in the ZIP file. */
  private fun roots(context: Context): Map<String, File> {
    val device = ContextCompat.createDeviceProtectedStorageContext(context) ?: context
    return linkedMapOf(
      FILES_PREFIX to context.filesDir,
      DEVICE_FILES_PREFIX to device.filesDir,
    )
  }

  @Throws(IOException::class)
  fun exportTo(context: Context): File {
    val folder = folder()
    if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot create $folder")
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    val target = File(folder, "Shnikrider-backup-$stamp.zip")
    ZipOutputStream(target.outputStream().buffered()).use { zip ->
      zip.putNextEntry(ZipEntry(SETTINGS_ENTRY))
      zip.write(SettingsBackup.export(context).toByteArray())
      zip.closeEntry()
      val seen = HashSet<String>()
      for ((prefix, root) in roots(context)) {
        if (!seen.add(root.canonicalPath)) continue
        root.walkTopDown().filter { it.isFile }.forEach { file ->
          val relative = file.relativeTo(root).invariantSeparatorsPath
          zip.putNextEntry(ZipEntry(prefix + relative))
          file.inputStream().use { it.copyTo(zip) }
          zip.closeEntry()
        }
      }
    }
    return target
  }

  /** Restores the newest backup in the folder. Returns false when the folder has none. */
  @Throws(IOException::class)
  fun importLatest(context: Context): Boolean {
    val latest =
      folder()
        .listFiles { file -> file.isFile && file.name.lowercase(Locale.ROOT).endsWith(".zip") }
        ?.maxByOrNull { it.lastModified() }
        ?: return false
    ZipFile(latest).use { zip ->
      val roots = roots(context)
      val settings =
        zip.getEntry(SETTINGS_ENTRY) ?: throw IOException("this is not a Shnikrider backup")
      val json =
        zip.getInputStream(settings).use { input ->
          val bytes = input.readBytes()
          if (bytes.size > MAX_SETTINGS_BYTES) throw IOException("settings are too large")
          bytes.decodeToString()
        }
      val entries = zip.entries()
      while (entries.hasMoreElements()) {
        val entry = entries.nextElement()
        if (entry.isDirectory) continue
        val (prefix, root) = roots.entries.firstOrNull { entry.name.startsWith(it.key) } ?: continue
        val target = File(root, entry.name.removePrefix(prefix))
        // A name with .. must not write outside the folder of Shnikrider's files.
        if (!target.canonicalPath.startsWith(root.canonicalPath + File.separator)) continue
        target.parentFile?.mkdirs()
        zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
      }
      SettingsBackup.import(context, json)
    }
    return true
  }

  private fun toast(context: Context, @StringRes message: Int) = toast(context, context.getString(message))

  private fun toast(context: Context, message: String) {
    Handler(Looper.getMainLooper()).post {
      Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
  }
}
