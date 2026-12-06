package com.trafficvision.engine

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Backup archive layout: `db/traffic.db` plus `captures/...` (photo paths in the DB are relative to the app files dir). */
object BackupZip {
    const val DB_ENTRY = "db/traffic.db"

    fun create(out: OutputStream, dbFile: File?, capturesDir: File?): Int {
        var n = 0
        ZipOutputStream(out).use { z ->
            if (dbFile != null && dbFile.exists()) { put(z, DB_ENTRY, dbFile); n++ }
            if (capturesDir != null && capturesDir.isDirectory) {
                capturesDir.walkTopDown().filter { it.isFile }.forEach { f ->
                    put(z, "captures/" + f.relativeTo(capturesDir).path.replace(File.separatorChar, '/'), f); n++
                }
            }
        }
        return n
    }

    private fun put(z: ZipOutputStream, name: String, f: File) {
        z.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
    }

    /** Extracts into [destDir]; rejects any entry that would land outside it (zip-slip). Returns the number of files written. */
    fun extract(input: InputStream, destDir: File): Int {
        destDir.mkdirs()
        val root = destDir.canonicalFile
        var n = 0
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val target = File(destDir, e.name).canonicalFile
                if (target != root && !target.path.startsWith(root.path + File.separator))
                    throw SecurityException("Blocked unsafe path in backup: ${e.name}")
                if (e.isDirectory) { target.mkdirs() } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { z.copyTo(it) }; n++
                }
            }
        }
        return n
    }
}

object Csv {
    fun esc(s: String?): String = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
}
