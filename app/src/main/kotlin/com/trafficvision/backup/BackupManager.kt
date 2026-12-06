package com.trafficvision.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.trafficvision.data.Captures
import com.trafficvision.data.Db
import com.trafficvision.engine.BackupZip
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local backup/restore of the whole history (database + photos) as one zip. Saving through the system file picker lets the
 * user put the zip on Google Drive or any other cloud provider; restoring reads it back from there.
 */
object BackupManager {
    fun suggestedName(): String = "trafficvision_backup_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".zip"

    /** Writes a backup to [uri]. Returns the number of files stored. */
    fun backupTo(ctx: Context, uri: Uri): Int {
        val db = Db.get(ctx)
        db.close() // flush so the copied file is complete; reopened automatically on next use
        val os = ctx.contentResolver.openOutputStream(uri) ?: throw java.io.IOException("Cannot open the chosen location")
        return os.use { BackupZip.create(it, db.dbFile(), Captures.dir(ctx)) }
    }

    /** Safety copy kept inside the app (used before restore and before clearing history). */
    fun safetyBackup(ctx: Context, tag: String): File {
        val dir = File(ctx.filesDir, "backups"); dir.mkdirs()
        // keep only the 3 newest safety copies
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() }
        val f = File(dir, "${tag}_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".zip")
        val db = Db.get(ctx); db.close()
        f.outputStream().use { BackupZip.create(it, db.dbFile(), Captures.dir(ctx)) }
        return f
    }

    /** Restores from [uri]. The current data is saved first and put back automatically if anything fails. */
    fun restoreFrom(ctx: Context, uri: Uri): Int {
        val safety = safetyBackup(ctx, "pre_restore")
        val tmp = File(ctx.cacheDir, "restore_" + System.currentTimeMillis())
        try {
            val input = ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Cannot read the chosen file")
            input.use { BackupZip.extract(it, tmp) }
            val newDb = File(tmp, BackupZip.DB_ENTRY)
            if (!newDb.exists()) throw IllegalArgumentException("This file is not a Traffic Vision Pro backup")
            val rows = validate(newDb)
            install(ctx, tmp)
            return rows
        } catch (e: Exception) {
            try { val back = File(ctx.cacheDir, "rollback_" + System.currentTimeMillis()); safety.inputStream().use { BackupZip.extract(it, back) }; install(ctx, back); back.deleteRecursively() } catch (_: Exception) { }
            throw e
        } finally { tmp.deleteRecursively() }
    }

    private fun validate(f: File): Int {
        val d = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY)
        try { d.rawQuery("SELECT COUNT(*) FROM detections", null).use { c -> c.moveToFirst(); return c.getInt(0) } } finally { d.close() }
    }

    private fun install(ctx: Context, dir: File) {
        val db = Db.get(ctx); db.close()
        val target = db.dbFile()
        File(target.path + "-journal").delete(); File(target.path + "-wal").delete(); File(target.path + "-shm").delete()
        File(dir, BackupZip.DB_ENTRY).copyTo(target, overwrite = true)
        Captures.deleteAll(ctx)
        val caps = File(dir, "captures")
        if (caps.isDirectory) caps.copyRecursively(Captures.dir(ctx), overwrite = true)
    }
}
