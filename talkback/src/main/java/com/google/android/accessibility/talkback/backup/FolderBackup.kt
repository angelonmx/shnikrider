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

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.accessibility.talkback.R
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Backs up everything Shnikrider keeps, and restores it, in a ZIP file in the folder Shnikrider in
 * the root of the internal storage. The folder is created when it is missing. A folder in the root
 * is only open to an app with All files access on Android 11 and later, so the backup asks for it.
 *
 * The ZIP file holds every preference file, in device-protected and in credential-protected
 * storage (settings, settings profiles, gesture sets, dictionaries and the rest that is kept as
 * preferences), and the files of sound themes, scripts, labels and profiles. Large downloads such as
 * speech and AI models, update files and logs are left out.
 *
 * API keys are in the ZIP file only when a password is typed at backup, and only encrypted: AES-256
 * in GCM mode, with a key from the password through PBKDF2 with HMAC-SHA256 and 600,000 rounds, and
 * a random salt and nonce. The password is never stored. Restoring them needs the same password.
 */
object FolderBackup {
  private const val FOLDER_NAME = "Shnikrider"
  private const val PREFS_ENTRY = "preferences.json"
  private const val SECRETS_ENTRY = "api-keys.encrypted.json"
  private const val FILES_PREFIX = "files/"
  private const val DEVICE_FILES_PREFIX = "device-files/"
  private const val MAX_JSON_BYTES = 64 * 1024 * 1024
  private const val MAX_FILE_BYTES = 50L * 1024 * 1024
  private const val PBKDF2_ROUNDS = 600_000
  private const val GCM_TAG_BITS = 128
  private val LEFT_OUT =
    Regex(".*(model|whisper|litert|npu|update|crash|stall|turnoff|report|wallpaper).*")
  private val executor = Executors.newSingleThreadExecutor()

  /** The visible folder of Shnikrider in the root of the internal storage. */
  @JvmStatic
  fun folder(): File = File(Environment.getExternalStorageDirectory(), FOLDER_NAME)

  /** Sets up Back up everything and Restore everything on the Back up and restore screen. */
  @JvmStatic
  fun setUpPreferences(fragment: PreferenceFragmentCompat) {
    fragment.findPreference<Preference>(fragment.getString(R.string.pref_folder_backup_export_key))
      ?.setOnPreferenceClickListener {
        start(fragment, export = true)
        true
      }
    fragment.findPreference<Preference>(fragment.getString(R.string.pref_folder_backup_import_key))
      ?.setOnPreferenceClickListener {
        start(fragment, export = false)
        true
      }
  }

  private fun hasAccess(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

  private fun start(fragment: PreferenceFragmentCompat, export: Boolean) {
    val context = fragment.requireContext()
    val appContext = context.applicationContext
    if (!hasAccess()) {
      toast(appContext, appContext.getString(R.string.folder_backup_needs_access))
      val intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:" + appContext.packageName),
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
    val input =
      EditText(context).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        contentDescription = context.getString(R.string.folder_backup_password_label)
      }
    AlertDialog.Builder(context)
      .setTitle(
        if (export) R.string.title_pref_folder_backup_export
        else R.string.title_pref_folder_backup_import
      )
      .setMessage(
        if (export) R.string.folder_backup_password_export else R.string.folder_backup_password_import
      )
      .setView(input)
      .setPositiveButton(android.R.string.ok) { _, _ ->
        val password = input.text.toString().toCharArray()
        input.setText("")
        run(appContext, export, password)
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  private fun run(context: Context, export: Boolean, password: CharArray) {
    executor.execute {
      try {
        if (export) {
          val file = exportTo(context, password)
          val message =
            if (password.isEmpty()) R.string.folder_backup_exported_no_keys
            else R.string.folder_backup_exported
          toast(context, context.getString(message, file.absolutePath))
        } else {
          when (importLatest(context, password)) {
            Restored.ALL -> toast(context, context.getString(R.string.folder_backup_imported))
            Restored.KEYS_SKIPPED ->
              toast(context, context.getString(R.string.folder_backup_imported_keys_skipped))
            Restored.NO_BACKUP ->
              toast(context, context.getString(R.string.folder_backup_none, folder().absolutePath))
          }
        }
      } catch (e: Throwable) {
        toast(context, context.getString(R.string.folder_backup_failed))
      } finally {
        password.fill('\u0000')
      }
    }
  }

  enum class Restored {
    ALL,
    KEYS_SKIPPED,
    NO_BACKUP,
  }

  /** The directories of Shnikrider's own files, by the prefix they have in the ZIP file. */
  private fun fileRoots(context: Context): Map<String, File> {
    val device = ContextCompat.createDeviceProtectedStorageContext(context) ?: context
    return linkedMapOf(FILES_PREFIX to context.filesDir, DEVICE_FILES_PREFIX to device.filesDir)
  }

  /** The storages that hold preference files, by the name they have in the ZIP file. */
  private fun storages(context: Context): Map<String, Context> {
    val device = ContextCompat.createDeviceProtectedStorageContext(context) ?: context
    return linkedMapOf("credential" to context, "device" to device)
  }

  private fun isSecret(key: String): Boolean = key.contains("api_key")

  private fun prefsNames(storage: Context): List<String> =
    File(storage.dataDir, "shared_prefs")
      .listFiles { file -> file.isFile && file.name.endsWith(".xml") }
      .orEmpty()
      .map { it.name.removeSuffix(".xml") }
      .sorted()

  /** All preferences, as {storage: {file: {key: encoded value}}}, split into plain and secret. */
  private fun dumpPreferences(context: Context): Pair<JSONObject, JSONObject> {
    val plain = JSONObject()
    val secret = JSONObject()
    for ((storageName, storage) in storages(context)) {
      val plainFiles = JSONObject()
      val secretFiles = JSONObject()
      for (name in prefsNames(storage)) {
        val values = storage.getSharedPreferences(name, Context.MODE_PRIVATE).all
        val plainValues = JSONObject()
        val secretValues = JSONObject()
        for ((key, value) in values) {
          val encoded = SettingsBackup.encode(value) ?: continue
          if (isSecret(key)) secretValues.put(key, encoded) else plainValues.put(key, encoded)
        }
        plainFiles.put(name, plainValues)
        if (secretValues.length() > 0) secretFiles.put(name, secretValues)
      }
      plain.put(storageName, plainFiles)
      if (secretFiles.length() > 0) secret.put(storageName, secretFiles)
    }
    return plain to secret
  }

  /** Writes [dump] over the preference files: each file in it is replaced, key by key. */
  private fun restorePreferences(context: Context, dump: JSONObject, clear: Boolean) {
    val storages = storages(context)
    for (storageName in dump.keys()) {
      val storage = storages[storageName] ?: continue
      val files = dump.getJSONObject(storageName)
      for (name in files.keys()) {
        val values = files.getJSONObject(name)
        val editor = storage.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
        if (clear) editor.clear()
        for (key in values.keys()) {
          when (val value = SettingsBackup.decode(values.getJSONObject(key))) {
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is String -> editor.putString(key, value)
            is Set<*> -> editor.putStringSet(key, value.map { it.toString() }.toSet())
          }
        }
        editor.commit()
      }
    }
  }

  @Throws(IOException::class)
  fun exportTo(context: Context, password: CharArray): File {
    val folder = folder()
    if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot create $folder")
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    val target = File(folder, "Shnikrider-backup-$stamp.zip")
    val (plain, secret) = dumpPreferences(context)
    ZipOutputStream(target.outputStream().buffered()).use { zip ->
      zip.putNextEntry(ZipEntry(PREFS_ENTRY))
      zip.write(plain.toString().toByteArray())
      zip.closeEntry()
      if (password.isNotEmpty() && secret.length() > 0) {
        zip.putNextEntry(ZipEntry(SECRETS_ENTRY))
        zip.write(encrypt(secret.toString().toByteArray(), password).toString().toByteArray())
        zip.closeEntry()
      }
      val seen = HashSet<String>()
      for ((prefix, root) in fileRoots(context)) {
        if (!seen.add(root.canonicalPath)) continue
        root
          .walkTopDown()
          .onEnter { dir -> dir == root || !LEFT_OUT.matches(dir.name.lowercase(Locale.ROOT)) }
          .filter { it.isFile && it.length() <= MAX_FILE_BYTES }
          .filter { !LEFT_OUT.matches(it.relativeTo(root).path.substringBefore('/').lowercase(Locale.ROOT)) }
          .forEach { file ->
            zip.putNextEntry(ZipEntry(prefix + file.relativeTo(root).invariantSeparatorsPath))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
          }
      }
    }
    return target
  }

  /** Restores the newest backup in the folder. */
  @Throws(IOException::class)
  fun importLatest(context: Context, password: CharArray): Restored {
    val latest =
      folder()
        .listFiles { file -> file.isFile && file.name.lowercase(Locale.ROOT).endsWith(".zip") }
        ?.maxByOrNull { it.lastModified() }
        ?: return Restored.NO_BACKUP
    var keysSkipped = false
    ZipFile(latest).use { zip ->
      val roots = fileRoots(context)
      val prefsEntry =
        zip.getEntry(PREFS_ENTRY) ?: throw IOException("this is not a Shnikrider backup")
      val plain = JSONObject(readEntry(zip, prefsEntry))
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
      restorePreferences(context, plain, clear = true)
      val secretsEntry = zip.getEntry(SECRETS_ENTRY)
      if (secretsEntry != null) {
        val secret =
          if (password.isEmpty()) null
          else
            try {
              JSONObject(decrypt(JSONObject(readEntry(zip, secretsEntry)), password).decodeToString())
            } catch (e: Exception) {
              null
            }
        if (secret == null) keysSkipped = true else restorePreferences(context, secret, clear = false)
      }
    }
    return if (keysSkipped) Restored.KEYS_SKIPPED else Restored.ALL
  }

  private fun readEntry(zip: ZipFile, entry: ZipEntry): String =
    zip.getInputStream(entry).use { input ->
      val bytes = input.readBytes()
      if (bytes.size > MAX_JSON_BYTES) throw IOException("too large")
      bytes.decodeToString()
    }

  private fun key(password: CharArray, salt: ByteArray, rounds: Int): SecretKeySpec {
    val spec = PBEKeySpec(password, salt, rounds, 256)
    try {
      val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
      return SecretKeySpec(bytes, "AES")
    } finally {
      spec.clearPassword()
    }
  }

  /** Encrypts [data] with a key from [password]: {kdf, rounds, salt, nonce, data}, base64. */
  private fun encrypt(data: ByteArray, password: CharArray): JSONObject {
    val random = SecureRandom()
    val salt = ByteArray(16).also { random.nextBytes(it) }
    val nonce = ByteArray(12).also { random.nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, PBKDF2_ROUNDS), GCMParameterSpec(GCM_TAG_BITS, nonce))
    val encoder = Base64.getEncoder()
    return JSONObject()
      .put("format", "shnikrider-encrypted-keys")
      .put("kdf", "PBKDF2WithHmacSHA256")
      .put("rounds", PBKDF2_ROUNDS)
      .put("cipher", "AES-256-GCM")
      .put("salt", encoder.encodeToString(salt))
      .put("nonce", encoder.encodeToString(nonce))
      .put("data", encoder.encodeToString(cipher.doFinal(data)))
  }

  private fun decrypt(json: JSONObject, password: CharArray): ByteArray {
    val decoder = Base64.getDecoder()
    val salt = decoder.decode(json.getString("salt"))
    val nonce = decoder.decode(json.getString("nonce"))
    val rounds = json.getInt("rounds")
    require(rounds in 100_000..5_000_000) { "unexpected rounds" }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key(password, salt, rounds), GCMParameterSpec(GCM_TAG_BITS, nonce))
    return cipher.doFinal(decoder.decode(json.getString("data")))
  }

  private fun toast(context: Context, message: String) {
    Handler(Looper.getMainLooper()).post {
      Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
  }
}
