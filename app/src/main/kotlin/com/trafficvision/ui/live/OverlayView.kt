package com.trafficvision.ui.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.trafficvision.engine.Calibration
import kotlin.math.abs

/** Draws boxes, labels and the two speed-calibration lines over the camera/video image (fit-centred like the original). */
class OverlayView(c: Context) : View(c) {
    private var items: List<Shown> = emptyList()
    private var fw = 1
    private var fh = 1
    private val colors = intArrayOf(0xFF00C853.toInt(), 0xFFFFAB00.toInt(), 0xFF2979FF.toInt(), 0xFFD500F9.toInt(), 0xFF00B8D4.toInt(), 0xFFFF6D00.toInt(), 0xFF76FF03.toInt())
    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 30f }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFEB3B.toInt(); strokeWidth = 4f; pathEffect = DashPathEffect(floatArrayOf(24f, 14f), 0f) }
    private val lineTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFEB3B.toInt(); textSize = 32f }

    var lineA = 0.4f
    var lineB = 0.7f
    var showLines = false
    var editMode = false
    var onLinesChanged: ((Float, Float) -> Unit)? = null
    private var dragging = 0

    fun setCalibration(cal: Calibration) { lineA = cal.lineA; lineB = cal.lineB; invalidate() }

    fun show(r: FrameResult) { items = r.shown; fw = r.frameW; fh = r.frameH; invalidate() }

    private fun scale() = minOf(width.toFloat() / fw, height.toFloat() / fh)

    override fun onDraw(canvas: Canvas) {
        val s = scale(); val ox = (width - fw * s) / 2f; val oy = (height - fh * s) / 2f
        for (it in items) {
            val d = it.det
            val col = if (it.alert) 0xFFE53935.toInt() else colors[d.cls % colors.size]
            box.color = col; fill.color = col; box.strokeWidth = if (it.alert) 8f else 4f
            val l = ox + d.x1 * s; val t = oy + d.y1 * s
            canvas.drawRect(l, t, ox + d.x2 * s, oy + d.y2 * s, box)
            val tw = txt.measureText(it.label)
            canvas.drawRect(l, t - 40f, l + tw + 12f, t, fill)
            canvas.drawText(it.label, l + 6f, t - 10f, txt)
        }
        if (showLines || editMode) {
            for ((i, f) in listOf(lineA, lineB).withIndex()) {
                val y = oy + f * fh * s
                canvas.drawLine(ox, y, ox + fw * s, y, linePaint)
                canvas.drawText(if (i == 0) "LINE A" else "LINE B", ox + 12f, y - 10f, lineTxt)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!editMode) return false
        val s = scale(); val oy = (height - fh * s) / 2f
        val f = ((e.y - oy) / (fh * s)).coerceIn(0.03f, 0.97f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> dragging = if (abs(f - lineA) <= abs(f - lineB)) 1 else 2
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = 0; return true }
        }
        if (dragging == 1) lineA = f else if (dragging == 2) lineB = f
        onLinesChanged?.invoke(lineA, lineB)
        invalidate()
        return true
    }
}
