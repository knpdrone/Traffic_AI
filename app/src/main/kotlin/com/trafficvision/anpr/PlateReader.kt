package com.trafficvision.anpr

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.trafficvision.engine.PlateMode
import com.trafficvision.engine.PlateParse
import com.trafficvision.engine.PlateText

/**
 * Offline number-plate reader: on-device ML Kit text recognition finds text in a vehicle crop; every text line (and
 * adjacent line pairs, for two-row plates) is validated as a registration number. The matching text box becomes the plate photo.
 */
class PlateReader(private val mode: () -> PlateMode) {
    class Read(val parse: PlateParse, val plateImage: Bitmap?)

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** [cb] is invoked on the main thread with the best plate found in [crop], or null. */
    fun read(crop: Bitmap, cb: (Read?) -> Unit) {
        val img = if (crop.width < 480) Bitmap.createScaledBitmap(crop, crop.width * 2, crop.height * 2, true) else crop
        recognizer.process(InputImage.fromBitmap(img, 0))
            .addOnSuccessListener { t -> cb(try { extract(img, t) } catch (e: Exception) { null }) }
            .addOnFailureListener { cb(null) }
    }

    private fun union(a: Rect?, b: Rect?): Rect? = if (a == null || b == null) a ?: b else Rect(a).also { it.union(b) }

    private fun extract(img: Bitmap, t: Text): Read? {
        val cands = ArrayList<Pair<String, Rect?>>()
        for (b in t.textBlocks) {
            val lines = b.lines
            for (i in lines.indices) {
                cands.add(lines[i].text to lines[i].boundingBox)
                if (i + 1 < lines.size) cands.add((lines[i].text + lines[i + 1].text) to union(lines[i].boundingBox, lines[i + 1].boundingBox))
            }
            if (lines.size > 2) cands.add(b.text to b.boundingBox)
        }
        var best: Triple<PlateParse, Rect?, Int>? = null
        for ((txt, box) in cands) {
            val p = PlateText.parse(txt, mode()) ?: continue
            val area = box?.let { it.width() * it.height() } ?: 0
            val cur = best
            if (cur == null || p.score > cur.first.score || (p.score == cur.first.score && area < cur.third)) best = Triple(p, box, area)
        }
        val b = best ?: return null
        val plateBmp = b.second?.let { r ->
            val padX = (r.width() * 0.12f).toInt() + 4; val padY = (r.height() * 0.25f).toInt() + 4
            val l = (r.left - padX).coerceAtLeast(0); val tp = (r.top - padY).coerceAtLeast(0)
            val rr = (r.right + padX).coerceAtMost(img.width); val bt = (r.bottom + padY).coerceAtMost(img.height)
            if (rr - l > 8 && bt - tp > 8) Bitmap.createBitmap(img, l, tp, rr - l, bt - tp) else null
        }
        return Read(b.first, plateBmp)
    }

    fun close() { try { recognizer.close() } catch (_: Exception) { } }
}
