package com.trafficvision.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DecoderTest {
    @Test fun letterboxMath() {
        val sq = Geometry.makeLetterbox(1280, 720, 640)
        assertEquals(0.5f, sq.scale, 1e-6f); assertEquals(0f, sq.padX, 1e-6f); assertEquals(140f, sq.padY, 1e-6f)
        val dyn = Geometry.makeLetterboxDyn(1280, 720, 800)
        assertEquals(800, dyn.dstW); assertEquals(480, dyn.dstH)         // 800x450 padded up to multiples of 32
        assertEquals(15f, dyn.padY, 1e-6f)
    }

    @Test fun decodesBoxesMapsClassesAndSuppressesDuplicates() {
        val anchors = 4; val nc = 80
        val out = FloatArray((4 + nc) * anchors)
        fun put(a: Int, cx: Float, cy: Float, w: Float, h: Float, cls: Int, s: Float) {
            out[a] = cx; out[anchors + a] = cy; out[2 * anchors + a] = w; out[3 * anchors + a] = h; out[(4 + cls) * anchors + a] = s
        }
        put(0, 320f, 320f, 100f, 80f, 2, 0.9f)      // COCO car
        put(1, 322f, 321f, 100f, 80f, 2, 0.6f)      // duplicate of the car -> suppressed
        put(2, 100f, 100f, 40f, 40f, 0, 0.95f)      // COCO person -> ignored (not a vehicle)
        put(3, 500f, 200f, 60f, 90f, 3, 0.8f)       // COCO motorcycle -> two_wheeler
        val lb = Geometry.makeLetterbox(640, 640, 640)
        val d = YoloDecoder.decode(out, anchors, nc, lb, 0.3f, 0.5f, Classes.COCO_TO_APP, 0.7f)
        assertEquals(2, d.size)
        assertEquals(0, d[0].cls); assertEquals(270f, d[0].x1, 1e-3f); assertEquals(280f, d[0].y1, 1e-3f)
        assertEquals(2, d[1].cls)
    }

    @Test fun lowConfidenceIsDropped() {
        val out = FloatArray(10 * 1); out[0] = 50f; out[1] = 50f; out[2] = 20f; out[3] = 20f; out[4] = 0.2f
        assertTrue(YoloDecoder.decode(out, 1, 6, Geometry.makeLetterbox(100, 100, 100), 0.35f, 0.5f, null, 0.85f).isEmpty())
    }

    /** Runs the decoder on raw output tensors captured from the REAL bundled ONNX models and compares with an independent numpy decode. */
    @Test fun realModelFixtures() {
        for (name in listOf("yolo11s_uvh26", "yolo26s_coco")) {
            val meta = MiniJson.parse(javaClass.getResourceAsStream("/$name.json")!!.bufferedReader().readText()) as Map<*, *>
            val raw = javaClass.getResourceAsStream("/$name.bin")!!.readBytes()
            val bb = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(raw.size / 4) { bb.getFloat() }
            val anchors = (meta["anchors"] as Double).toInt(); val ch = (meta["channels"] as Double).toInt()
            val w = (meta["srcW"] as Double).toInt(); val h = (meta["srcH"] as Double).toInt()
            val spec = if (name.contains("uvh")) ModelSpec.INDIAN_CCTV else ModelSpec.GENERAL
            val lb = if (spec.square) Geometry.makeLetterbox(w, h, spec.longSide) else Geometry.makeLetterboxDyn(w, h, spec.longSide)
            assertEquals(spec.longSide.toFloat(), (meta["longSide"] as Double).toFloat(), 0f)
            val dets = YoloDecoder.decode(out, anchors, ch - 4, lb, spec.conf, 0.5f, spec.classMap, spec.crossIou)
            val exp = meta["expected"] as List<*>
            assertTrue("$name should find vehicles in the sample image", dets.size >= 3)
            assertEquals("$name detection count vs numpy reference", exp.size, dets.size)
            for (e in exp) {
                val m = e as Map<*, *>
                val cls = (m["cls"] as Double).toInt()
                val x1 = (m["x1"] as Double).toFloat(); val y1 = (m["y1"] as Double).toFloat()
                val match = dets.any { it.cls == cls && abs(it.x1 - x1) < 1.5f && abs(it.y1 - y1) < 1.5f }
                assertTrue("$name missing expected detection $m", match)
            }
        }
    }
}
