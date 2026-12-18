package com.craft.capturespace.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.craft.capturespace.App
import com.craft.capturespace.ai.LocalAi
import com.craft.capturespace.ai.Models
import com.craft.capturespace.ai.Pipeline
import com.craft.capturespace.capture.Recording
import com.craft.capturespace.ui.Thumbs
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Thrown when a selected `.zip` file is not a valid MindMylo backup archive. */
class InvalidBackupException(message: String = "Invalid backup archive") : Exception(message)

/**
 * Full user-data backup & restore (`.zip`) via Android Storage Access Framework (Google Drive,
 * cloud providers or local storage).
 *
 * Included:
 *  - `backup_manifest.json` (format metadata)
 *  - `db/space.db` (all notes, transcripts, summaries, collections, tasks & reminders)
 *  - `captures/` (all voice recordings, photos, screenshots, documents and preview thumbnails)
 *  - `prefs/settings.json` (app preferences)
 *
 * Explicitly EXCLUDED:
 *  - `files/models/` (heavy on-device AI model files are never packed into the backup).
 */
object BackupManager {
    private const val MANIFEST_ENTRY = "backup_manifest.json"
    private const val DB_ENTRY = "db/space.db"
    private const val SETTINGS_ENTRY = "prefs/settings.json"
    private const val CAPTURES_PREFIX = "captures/"
    private const val FORMAT_VERSION = 1
    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    fun suggestedFileName(): String {
        val date = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        return "MindMylo-backup-$date.zip"
    }

    /** Writes a complete `.zip` backup to [uri] and returns the number of active notes exported. */
    fun exportZip(ctx: Context, uri: Uri): Int {
        val app = App.instance
        val repo = app.repo
        repo.checkpoint()
        val dbFile = ctx.getDatabasePath("space.db")
        if (!dbFile.exists()) error("Database file not found")

        val cardsCount = repo.cards().size
        val manifest = JSONObject()
            .put("app", "MindMylo")
            .put("format_version", FORMAT_VERSION)
            .put("created_at", System.currentTimeMillis())
            .put("cards_count", cardsCount)
            .toString(2)

        val settingsJson = exportSettingsJson(app.settings)
        val captureFiles = repo.capturesDir().listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            .orEmpty()

        val outStream = ctx.contentResolver.openOutputStream(uri)
            ?: error("Could not open destination file")

        ZipOutputStream(BufferedOutputStream(outStream)).use { zip ->
            writeBytesEntry(zip, MANIFEST_ENTRY, manifest.toByteArray(Charsets.UTF_8))
            writeFileEntry(zip, DB_ENTRY, dbFile)
            writeBytesEntry(zip, SETTINGS_ENTRY, settingsJson.toByteArray(Charsets.UTF_8))
            for (f in captureFiles) {
                writeFileEntry(zip, CAPTURES_PREFIX + f.name, f)
            }
        }
        app.settings.lastBackupExportMs = System.currentTimeMillis()
        app.settings.lastBackupReminderNotifiedMs = 0L
        return cardsCount
    }

    /**
     * Validates and restores a `.zip` backup from [uri].
     * Returns `Pair(restoredNotesCount, restoredAppLanguageTag)`.
     */
    fun restoreZip(ctx: Context, uri: Uri): Pair<Int, String> {
        val app = App.instance
        val repo = app.repo
        val stageDir = File(ctx.cacheDir, "backup_stage_${System.currentTimeMillis()}").apply { mkdirs() }
        val stageCanonical = stageDir.canonicalPath + File.separator
        try {
            val inStream = ctx.contentResolver.openInputStream(uri) ?: throw InvalidBackupException()
            var sawManifest = false
            var sawDb = false
            ZipInputStream(BufferedInputStream(inStream)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val rawName = entry.name.replace('\\', '/').trimStart('/')
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }
                    val allowed = rawName == MANIFEST_ENTRY ||
                        rawName == DB_ENTRY ||
                        rawName == SETTINGS_ENTRY ||
                        (rawName.startsWith(CAPTURES_PREFIX) &&
                            !rawName.removePrefix(CAPTURES_PREFIX).contains('/') &&
                            rawName.removePrefix(CAPTURES_PREFIX).isNotBlank() &&
                            !rawName.endsWith(".gguf", ignoreCase = true) &&
                            !rawName.endsWith(".bin", ignoreCase = true))
                    if (!allowed || rawName.contains("..")) {
                        zip.closeEntry()
                        continue
                    }
                    val outFile = File(stageDir, rawName)
                    if (!outFile.canonicalPath.startsWith(stageCanonical)) {
                        throw InvalidBackupException("Unsafe zip path")
                    }
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { out -> zip.copyTo(out, 64 * 1024) }
                    if (rawName == MANIFEST_ENTRY) sawManifest = true
                    if (rawName == DB_ENTRY) sawDb = true
                    zip.closeEntry()
                }
            }

            if (!sawManifest || !sawDb) throw InvalidBackupException()

            // 1. Validate manifest JSON
            val manifestFile = File(stageDir, MANIFEST_ENTRY)
            val manifest = runCatching { JSONObject(manifestFile.readText(Charsets.UTF_8)) }.getOrNull()
                ?: throw InvalidBackupException()
            if (manifest.optString("app").isBlank() ||
                manifest.optInt("format_version", 0) < 1
            ) {
                throw InvalidBackupException()
            }

            // 2. Validate SQLite magic header and required tables before touching live data
            val stagedDb = File(stageDir, DB_ENTRY)
            if (!isValidSqliteDb(stagedDb)) throw InvalidBackupException()

            // 3. Stop active engines/recording & cancel old alarms cleanly
            if (Recording.active) Recording.cancel(ctx)
            LocalAi.close()
            runCatching { repo.items().forEach { Reminders.cancel(ctx, it.id) } }

            // 4. Swap captures folder atomically (never touches filesDir/models/)
            val liveCaptures = repo.capturesDir()
            liveCaptures.listFiles()?.forEach { it.delete() }
            File(stageDir, "captures").listFiles()?.forEach { staged ->
                if (staged.isFile) {
                    val dest = File(liveCaptures, staged.name)
                    if (!staged.renameTo(dest)) {
                        staged.inputStream().use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
                    }
                }
            }

            // 5. Restore settings while keeping local AI model verification stamps
            val settingsFile = File(stageDir, SETTINGS_ENTRY)
            if (settingsFile.exists()) {
                runCatching { importSettingsJson(app.settings, settingsFile.readText(Charsets.UTF_8)) }
            }

            // 6. Replace SQLite database, rebase attachment paths and notify observers
            Thumbs.clear()
            repo.replaceDatabaseAndReload(stagedDb)

            // 7. Re-sync reminders, notifications and pending AI queue
            Reminders.rescheduleAll(ctx)
            if (app.settings.notificationShortcut) Notifications.showShortcut(ctx) else Notifications.hideShortcut(ctx)
            com.craft.capturespace.shortcuts.EdgePanelService.sync(ctx)
            Models.refresh(ctx)
            if (app.settings.autoAnalyze && LocalAi.ready) {
                app.scope.launch { Pipeline.resumePending(ctx.applicationContext) }
            }
            return repo.cards().size to app.settings.appLanguage
        } finally {
            stageDir.deleteRecursively()
        }
    }

    private fun isValidSqliteDb(file: File): Boolean {
        if (!file.exists() || file.length() < 100L) return false
        val header = ByteArray(SQLITE_MAGIC.size)
        FileInputStream(file).use {
            if (it.read(header) != SQLITE_MAGIC.size) return false
        }
        if (!header.contentEquals(SQLITE_MAGIC)) return false
        return try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { checkDb ->
                val tables = HashSet<String>()
                checkDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                    while (c.moveToNext()) tables += c.getString(0)
                }
                "cards" in tables && "items" in tables && "collections" in tables
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isDeviceSpecificModelKey(key: String): Boolean =
        key.startsWith("model_ok_") || key.startsWith("engine_selftest_ok_") ||
            key in setOf("ai_key", "model", "embed_model", "api_base")

    private fun exportSettingsJson(settings: Settings): String {
        val root = JSONObject()
        val allPrefs = settings.prefs.all
        if (allPrefs != null) {
            for (rawKey in allPrefs.keys) {
                val k: String = rawKey ?: continue
                if (k == "avatar" || isDeviceSpecificModelKey(k)) continue
                val v: Any = allPrefs[k] ?: continue
                val entry = when (v) {
                    is Boolean -> JSONObject().put("type", "boolean").put("value", v)
                    is Int -> JSONObject().put("type", "int").put("value", v)
                    is Long -> JSONObject().put("type", "long").put("value", v)
                    is Float -> JSONObject().put("type", "float").put("value", v.toDouble())
                    is String -> JSONObject().put("type", "string").put("value", v)
                    else -> null
                }
                if (entry != null) root.put(k, entry)
            }
        }
        return root.toString(2)
    }

    private fun importSettingsJson(settings: Settings, rawJson: String) {
        val root = JSONObject(rawJson)
        val preserved = ArrayList<Pair<String, Any>>()
        val allPrefs = settings.prefs.all
        if (allPrefs != null) {
            for (rawKey in allPrefs.keys) {
                val k: String = rawKey ?: continue
                if (!isDeviceSpecificModelKey(k)) continue
                val v: Any = allPrefs[k] ?: continue
                preserved.add(Pair(k, v))
            }
        }
        val editor = settings.prefs.edit().clear()
        for (saved in preserved) {
            val k = saved.first
            when (val v = saved.second) {
                is Boolean -> editor.putBoolean(k, v)
                is Long -> editor.putLong(k, v)
                is Int -> editor.putInt(k, v)
                is Float -> editor.putFloat(k, v)
                is String -> editor.putString(k, v)
            }
        }
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "avatar" || isDeviceSpecificModelKey(k)) continue
            val entry = root.optJSONObject(k) ?: continue
            when (entry.optString("type")) {
                "boolean" -> editor.putBoolean(k, entry.optBoolean("value"))
                "int" -> editor.putInt(k, entry.optInt("value"))
                "long" -> editor.putLong(k, entry.optLong("value"))
                "float" -> editor.putFloat(k, entry.optDouble("value").toFloat())
                "string" -> editor.putString(k, entry.optString("value"))
            }
        }
        editor.commit()
    }

    private fun writeBytesEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun writeFileEntry(zip: ZipOutputStream, name: String, file: File) {
        zip.putNextEntry(ZipEntry(name))
        FileInputStream(file).use { it.copyTo(zip, 64 * 1024) }
        zip.closeEntry()
    }
}
