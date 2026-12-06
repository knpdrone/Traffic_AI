package com.trafficvision.detection

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.trafficvision.engine.Det
import com.trafficvision.engine.Geometry
import com.trafficvision.engine.ModelSpec
import com.trafficvision.engine.YoloDecoder
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer

/**
 * Runs one of the two bundled YOLO models (unchanged files from the original app) with ONNX Runtime.
 * Pre-processing mirrors the original: letterbox onto a grey (114) canvas, RGB, /255, CHW float.
 */
class OnnxDetector(ctx: Context, preferUvh: Boolean) : AutoCloseable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    val spec: ModelSpec
    private val session: OrtSession
    private val inputName: String

    private var canvasBmp: Bitmap? = null
    private var canvas: Canvas? = null
    private var cvW = 0
    private var cvH = 0
    private var pixels = IntArray(0)
    private var chw = FloatArray(0)
    private var outBuf = FloatArray(0)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    val label: String get() = spec.label

    init {
        val first = if (preferUvh) ModelSpec.INDIAN_CCTV else ModelSpec.GENERAL
        val second = if (preferUvh) ModelSpec.GENERAL else ModelSpec.INDIAN_CCTV
        var chosen = first
        val file: File = try { modelFile(ctx, first) } catch (e: IOException) { chosen = second; modelFile(ctx, second) }
        spec = chosen
        val opts = OrtSession.SessionOptions()
        opts.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        session = env.createSession(file.absolutePath, opts)
        inputName = session.inputNames.iterator().next()
    }

    private fun modelFile(ctx: Context, s: ModelSpec): File {
        val out = File(ctx.filesDir, "models/" + s.asset.substringAfterLast('/'))
        val expected = try { ctx.assets.openFd(s.asset).use { it.length } } catch (e: IOException) { -1L }
        if (!out.exists() || (expected >= 0 && out.length() != expected)) {
            out.parentFile?.mkdirs()
            val tmp = File(out.path + ".tmp")
            ctx.assets.open(s.asset).use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (!tmp.renameTo(out)) throw IOException("cannot install model " + s.asset)
        }
        return out
    }

    private fun ensureCanvas(w: Int, h: Int) {
        if (w == cvW && h == cvH && canvasBmp != null) return
        canvasBmp?.recycle()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        canvasBmp = b; canvas = Canvas(b)
        pixels = IntArray(w * h); chw = FloatArray(w * 3 * h)
        cvW = w; cvH = h
    }

    @Synchronized
    fun detect(bmp: Bitmap, conf: Float = -1f): List<Det> {
        val thr = if (conf < 0f) spec.conf else conf
        val lb = if (spec.square) Geometry.makeLetterbox(bmp.width, bmp.height, spec.longSide)
        else Geometry.makeLetterboxDyn(bmp.width, bmp.height, spec.longSide)
        val dw = lb.dstW; val dh = lb.dstH
        ensureCanvas(dw, dh)
        val cv = canvas!!
        cv.drawColor(Color.rgb(114, 114, 114))
        val nw = Math.round(bmp.width * lb.scale); val nh = Math.round(bmp.height * lb.scale)
        cv.drawBitmap(bmp, null, Rect(lb.padX.toInt(), lb.padY.toInt(), lb.padX.toInt() + nw, lb.padY.toInt() + nh), paint)
        canvasBmp!!.getPixels(pixels, 0, dw, 0, 0, dw, dh)
        val plane = dw * dh
        for (i in 0 until plane) {
            val p = pixels[i]
            chw[i] = ((p shr 16) and 255) / 255f
            chw[plane + i] = ((p shr 8) and 255) / 255f
            chw[2 * plane + i] = (p and 255) / 255f
        }
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, dh.toLong(), dw.toLong()))
        try {
            session.run(mapOf(inputName to tensor)).use { result ->
                val out = result.get(0) as OnnxTensor
                val shape = out.info.shape
                val channels = shape[1].toInt()
                val anchors = shape[2].toInt()
                if (outBuf.size != channels * anchors) outBuf = FloatArray(channels * anchors)
                out.floatBuffer.get(outBuf)
                val map = spec.classMap
                if (map != null && map.size != channels - 4)
                    throw IllegalStateException("Model has ${channels - 4} classes but the class map has ${map.size}: wrong model file?")
                return YoloDecoder.decode(outBuf, anchors, channels - 4, lb, thr, 0.5f, map, spec.crossIou)
            }
        } finally {
            tensor.close()
        }
    }

    override fun close() { try { session.close() } catch (_: Exception) { } }
}
