package com.trafficvision.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Photo storage. Paths saved in the database are relative to the app files folder ("captures/<session>/x.jpg"). */
object Captures {
    fun dir(ctx: Context) = File(ctx.filesDir, "captures")

    fun save(ctx: Context, session: String, name: String, bmp: Bitmap, quality: Int = 90): String? = try {
        val f = File(dir(ctx), "$session/$name.jpg")
        f.parentFile?.mkdirs()
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        "captures/$session/$name.jpg"
    } catch (e: Exception) { null }

    /** Resolves a stored relative path, refusing anything that escapes the app files folder. */
    fun file(ctx: Context, rel: String?): File? {
        if (rel.isNullOrEmpty()) return null
        val f = File(ctx.filesDir, rel).canonicalFile
        return if (f.path.startsWith(ctx.filesDir.canonicalPath + File.separator)) f else null
    }

    fun delete(ctx: Context, rel: String?) { file(ctx, rel)?.delete() }

    fun deleteAll(ctx: Context) { dir(ctx).deleteRecursively() }

    /** Decodes a photo scaled down so its longer side is about [maxSide] px. */
    fun load(ctx: Context, rel: String?, maxSide: Int): Bitmap? {
        val f = file(ctx, rel) ?: return null
        if (!f.exists()) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }
}
