package com.harbor.tv.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import com.harbor.tv.data.db.HarborDatabase
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.sources.smb.SmbClientManager
import com.harbor.tv.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DatabaseBackupManager(
    private val context: Context,
    private val smbClientManager: SmbClientManager,
) {
    companion object {
        private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        private val REQUIRED_TABLES = setOf("media_sources", "media_items", "metadata")
        private const val MAX_SUPPORTED_SCHEMA_VERSION = HarborDatabase.SCHEMA_VERSION

        fun defaultBackupFilename(): String {
            val fmt = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
            return "harbor-backup-${fmt.format(Date())}.db"
        }
    }

    suspend fun exportToUri(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val snapshot = createAtomicSnapshot()
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    snapshot.inputStream().use { input ->
                        input.copyTo(out)
                    }
                    out.flush()
                } ?: error("Unable to open destination URI for writing")
                snapshot.length()
            } finally {
                snapshot.delete()
            }
        }
    }

    suspend fun importFromUri(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val tempFile = File.createTempFile("harbor-restore-", ".db", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Unable to open backup URI for reading")
                restoreFromValidatedFile(tempFile)
            } finally {
                tempFile.delete()
            }
        }
    }

    suspend fun exportToSmb(source: MediaSourceEntity, remotePath: String): Result<String> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val snapshot = createAtomicSnapshot()
            try {
                val targetPath = remotePath.trim('/').ifBlank { defaultBackupFilename() }
                smbClientManager.writeFile(source, targetPath, snapshot)
                targetPath
            } finally {
                snapshot.delete()
            }
        }
    }

    suspend fun importFromSmb(source: MediaSourceEntity, remotePath: String): Result<Unit> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val tempFile = File.createTempFile("harbor-smb-restore-", ".db", context.cacheDir)
            try {
                smbClientManager.readFileTo(source, remotePath.trim('/'), tempFile)
                restoreFromValidatedFile(tempFile)
            } finally {
                tempFile.delete()
            }
        }
    }

    private fun createAtomicSnapshot(): File {
        val db = HarborDatabase.getInstance(context)
        val writable = db.openHelper.writableDatabase
        val snapshot = File.createTempFile("harbor-export-", ".db", context.cacheDir)
        // VACUUM INTO requires the destination file to not exist
        snapshot.delete()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val escapedPath = snapshot.absolutePath.replace("'", "''")
            val vacuumOk = runCatching {
                writable.execSQL("VACUUM INTO '$escapedPath'")
                snapshot.exists() && snapshot.length() > 0L
            }.getOrDefault(false)
            if (vacuumOk) return snapshot
            snapshot.delete()
        }

        // Fallback for API 28-29 or if VACUUM INTO is unavailable
        writable.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
            cursor.moveToFirst()
        }
        val dbFile = context.getDatabasePath(HarborDatabase.DB_NAME)
        check(dbFile.exists() && dbFile.length() > 0L) { "Database file does not exist" }
        dbFile.copyTo(snapshot, overwrite = true)
        return snapshot
    }

    private fun validateCandidateDatabase(candidate: File) {
        require(candidate.exists() && candidate.length() >= 100) { "Backup file is too small or missing" }
        val header = ByteArray(SQLITE_MAGIC.size)
        candidate.inputStream().use { input ->
            val read = input.read(header)
            require(read == SQLITE_MAGIC.size && header.contentEquals(SQLITE_MAGIC)) {
                "Selected file is not a valid SQLite database"
            }
        }
        val roDb = SQLiteDatabase.openDatabase(
            candidate.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        try {
            roDb.rawQuery("PRAGMA quick_check", null).use { c ->
                val result = if (c.moveToFirst()) c.getString(0) else null
                require(result.equals("ok", ignoreCase = true)) {
                    "Backup database failed integrity check ($result)"
                }
            }
            roDb.rawQuery("PRAGMA user_version", null).use { c ->
                val version = if (c.moveToFirst()) c.getInt(0) else 0
                require(version in 1..MAX_SUPPORTED_SCHEMA_VERSION) {
                    "Unsupported Harbor backup schema version: $version"
                }
            }
            val foundTables = mutableSetOf<String>()
            roDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                while (c.moveToNext()) {
                    foundTables += c.getString(0)
                }
            }
            require(REQUIRED_TABLES.all { it in foundTables }) {
                "Selected SQLite file is not a Harbor database"
            }
        } finally {
            roDb.close()
        }
    }

    private fun restoreFromValidatedFile(candidate: File) {
        validateCandidateDatabase(candidate)

        val destFile = context.getDatabasePath(HarborDatabase.DB_NAME)
        val destWal = File("${destFile.absolutePath}-wal")
        val destShm = File("${destFile.absolutePath}-shm")
        val backupFile = File("${destFile.absolutePath}.bak")
        val backupWal = File("${destFile.absolutePath}-wal.bak")
        val backupShm = File("${destFile.absolutePath}-shm.bak")

        HarborDatabase.closeAndReset()
        destFile.parentFile?.mkdirs()

        // Preserve existing DB files for rollback if schema verification fails
        backupFile.delete()
        backupWal.delete()
        backupShm.delete()
        val hadExisting = destFile.exists()
        if (hadExisting) destFile.copyTo(backupFile, overwrite = true)
        if (destWal.exists()) destWal.copyTo(backupWal, overwrite = true)
        if (destShm.exists()) destShm.copyTo(backupShm, overwrite = true)

        try {
            destWal.delete()
            destShm.delete()
            candidate.copyTo(destFile, overwrite = true)
            // Force Room to open and run migrations immediately to verify integrity
            HarborDatabase.getInstance(context).openHelper.writableDatabase
            backupFile.delete()
            backupWal.delete()
            backupShm.delete()
            HarborDatabase.notifyRestored()
        } catch (t: Throwable) {
            HarborDatabase.closeAndReset()
            destFile.delete()
            destWal.delete()
            destShm.delete()
            if (hadExisting && backupFile.exists()) {
                backupFile.copyTo(destFile, overwrite = true)
                if (backupWal.exists()) backupWal.copyTo(destWal, overwrite = true)
                if (backupShm.exists()) backupShm.copyTo(destShm, overwrite = true)
            }
            backupFile.delete()
            backupWal.delete()
            backupShm.delete()
            runCatching { HarborDatabase.getInstance(context).openHelper.writableDatabase }
            HarborDatabase.notifyRestored()
            throw t
        }
    }
}
