package com.trafficvision.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

/** A road-sign style speed limit: red ring, white face, bold number. Shows "--" in grey when the limit is unknown. */
class SpeedSignView(c: Context) : View(c) {
    var limit: Int? = null
        set(v) { field = v; invalidate() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f
        val cx = width / 2f; val cy = height / 2f
        val known = limit != null
        ring.color = if (known) 0xFFD32F2F.toInt() else 0xFF9AA3AD.toInt()
        canvas.drawCircle(cx, cy, r, ring)
        canvas.drawCircle(cx, cy, r * 0.80f, face)
        val s = limit?.toString() ?: "--"
        num.color = if (known) Color.BLACK else 0xFF9AA3AD.toInt()
        num.textSize = r * (if (s.length >= 3) 0.62f else 0.86f)
        canvas.drawText(s, cx, cy - (num.descent() + num.ascent()) / 2f, num)
    }
}
