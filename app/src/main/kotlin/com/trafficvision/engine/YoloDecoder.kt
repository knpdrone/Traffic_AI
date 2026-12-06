package com.trafficvision.engine

/** Decodes raw Ultralytics YOLO output (layout [channels][anchors], channels = 4 box + classes) and applies NMS. */
object YoloDecoder {
    fun decode(
        out: FloatArray, anchors: Int, numClasses: Int, lb: Letterbox,
        confThr: Float, iouThr: Float, classMap: IntArray?, crossIou: Float,
    ): List<Det> {
        val srcCls = ArrayList<Int>()
        val dstCls = ArrayList<Int>()
        for (c in 0 until numClasses) {
            val m = if (classMap == null) c else if (c < classMap.size) classMap[c] else -1
            if (m >= 0) { srcCls.add(c); dstCls.add(m) }
        }
        val cand = ArrayList<Det>()
        for (a in 0 until anchors) {
            var best = -1
            var bestS = confThr
            for (k in srcCls.indices) {
                val s = out[(srcCls[k] + 4) * anchors + a]
                if (s > bestS) { bestS = s; best = dstCls[k] }
            }
            if (best < 0) continue
            val cx = out[a]
            val cy = out[anchors + a]
            val w = out[2 * anchors + a]
            val h = out[3 * anchors + a]
            val x1 = ((cx - w / 2f) - lb.padX) / lb.scale
            val y1 = ((cy - h / 2f) - lb.padY) / lb.scale
            val x2 = ((cx + w / 2f) - lb.padX) / lb.scale
            val y2 = ((cy + h / 2f) - lb.padY) / lb.scale
            val cx1 = x1.coerceIn(0f, lb.srcW.toFloat())
            val cx2 = x2.coerceIn(0f, lb.srcW.toFloat())
            val cy1 = y1.coerceIn(0f, lb.srcH.toFloat())
            val cy2 = y2.coerceIn(0f, lb.srcH.toFloat())
            if (cx2 - cx1 >= 2f && cy2 - cy1 >= 2f) cand.add(Det(cx1, cy1, cx2, cy2, best, bestS))
        }
        return nms(cand, iouThr, crossIou)
    }

    fun nms(dets: List<Det>, iouThr: Float, crossIou: Float = 0.85f): List<Det> {
        val sorted = dets.sortedByDescending { it.conf }
        val keep = ArrayList<Det>()
        for (d in sorted) {
            var ok = true
            for (k in keep) {
                val v = Geometry.iou(d, k)
                if ((k.cls == d.cls && v > iouThr) || v > crossIou) { ok = false; break }
            }
            if (ok) keep.add(d)
        }
        return keep
    }
}
