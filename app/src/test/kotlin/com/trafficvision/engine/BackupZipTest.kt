package com.trafficvision.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupZipTest {
    private fun tmp(): File = File.createTempFile("tvp", "").also { it.delete(); it.mkdirs() }

    @Test fun roundTripPreservesDatabaseAndPhotos() {
        val src = tmp(); val db = File(src, "traffic.db").apply { writeBytes(ByteArray(5000) { (it % 251).toByte() }) }
        val cap = File(src, "captures"); File(cap, "S1").mkdirs()
        File(cap, "S1/v_1.jpg").writeBytes(byteArrayOf(1, 2, 3)); File(cap, "S1/p_1.jpg").writeBytes(byteArrayOf(4, 5))
        val bos = ByteArrayOutputStream()
        assertEquals(3, BackupZip.create(bos, db, cap))
        val dest = tmp()
        assertEquals(3, BackupZip.extract(ByteArrayInputStream(bos.toByteArray()), dest))
        assertTrue(File(dest, BackupZip.DB_ENTRY).readBytes().contentEquals(db.readBytes()))
        assertEquals(listOf<Byte>(1, 2, 3), File(dest, "captures/S1/v_1.jpg").readBytes().toList())
    }

    @Test fun zipSlipIsBlocked() {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { it.putNextEntry(ZipEntry("../evil.txt")); it.write(1); it.closeEntry() }
        val dest = tmp()
        try { BackupZip.extract(ByteArrayInputStream(bos.toByteArray()), dest); fail("should have thrown") } catch (e: SecurityException) { }
        assertTrue(!File(dest.parentFile, "evil.txt").exists())
    }

    @Test fun csvEscaping() { assertEquals("\"a\"\"b,c\"", Csv.esc("a\"b,c")); assertEquals("\"\"", Csv.esc(null)) }
}
