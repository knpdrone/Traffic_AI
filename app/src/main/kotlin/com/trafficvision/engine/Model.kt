package com.trafficvision.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One detection in source-image pixel coordinates. [cls] indexes [Classes.NAMES]. */
data class Det(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val cls: Int, val conf: Float) {
    val label: String get() = Classes.NAMES[cls]
}

object Classes {
    /** Same class order as the original app. The UVH-26 model's 6 classes map 1:1 onto the first six. */
    val NAMES = listOf("car", "auto", "two_wheeler", "bus", "truck", "lcv", "bicycle")

    /** COCO class id -> app class (-1 = ignored). Same mapping as the original app: bicycle, car, motorcycle, bus, truck. */
    val COCO_TO_APP: IntArray = IntArray(80) { -1 }.also {
        it[1] = 6; it[2] = 0; it[3] = 2; it[5] = 3; it[7] = 4
    }

    /** Two-wheelers and bicycles are one family for tracking-association purposes (as in the original). */
    fun family(c: Int): Int = if (c == 2 || c == 6) 1 else 0
}

data class Letterbox(
    val scale: Float, val padX: Float, val padY: Float,
    val srcW: Int, val srcH: Int, val dstW: Int, val dstH: Int,
)

class ModelSpec(
    val asset: String,
    val label: String,
    val longSide: Int,
    val square: Boolean,
    val classMap: IntArray?,
    val conf: Float,
    val crossIou: Float,
) {
    companion object {
        val GENERAL = ModelSpec("models/yolo26s_coco.onnx", "General road model (YOLO26s)", 800, false, Classes.COCO_TO_APP, 0.30f, 0.70f)
        val INDIAN_CCTV = ModelSpec("models/yolo11s_uvh26.onnx", "Indian CCTV model (UVH-26)", 640, true, null, 0.35f, 0.85f)
    }
}

object Geometry {
    fun makeLetterbox(srcW: Int, srcH: Int, size: Int = 640): Letterbox {
        val s = size.toFloat() / max(srcW, srcH)
        val nw = (srcW * s).roundToInt()
        val nh = (srcH * s).roundToInt()
        return Letterbox(s, ((size - nw) / 2).toFloat(), ((size - nh) / 2).toFloat(), srcW, srcH, size, size)
    }

    fun makeLetterboxDyn(srcW: Int, srcH: Int, longSide: Int): Letterbox {
        val s = longSide.toFloat() / max(srcW, srcH)
        val nw = (srcW * s).roundToInt()
        val nh = (srcH * s).roundToInt()
        val dw = ((nw + 31) / 32) * 32
        val dh = ((nh + 31) / 32) * 32
        return Letterbox(s, ((dw - nw) / 2).toFloat(), ((dh - nh) / 2).toFloat(), srcW, srcH, dw, dh)
    }

    fun iouBox(ax1: Float, ay1: Float, ax2: Float, ay2: Float, bx1: Float, by1: Float, bx2: Float, by2: Float): Float {
        val iw = min(ax2, bx2) - max(ax1, bx1)
        val ih = min(ay2, by2) - max(ay1, by1)
        if (iw <= 0f || ih <= 0f) return 0f
        val inter = iw * ih
        val u = (ax2 - ax1) * (ay2 - ay1) + (bx2 - bx1) * (by2 - by1) - inter
        return if (u <= 0f) 0f else inter / u
    }

    fun iou(a: Det, b: Det) = iouBox(a.x1, a.y1, a.x2, a.y2, b.x1, b.y1, b.x2, b.y2)
}
