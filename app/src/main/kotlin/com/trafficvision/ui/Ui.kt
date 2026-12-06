package com.trafficvision.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Small helpers so every screen shares one clean light theme without needing XML layouts. */
object Ui {
    const val PRIMARY = 0xFF1565C0.toInt()
    const val BG = 0xFFF3F5F9.toInt()
    const val CARD = 0xFFFFFFFF.toInt()
    const val TEXT = 0xFF1B1F23.toInt()
    const val MUTED = 0xFF6A737D.toInt()
    const val DANGER = 0xFFD32F2F.toInt()
    const val OK = 0xFF2E7D32.toInt()

    fun dp(c: Context, v: Float) = (v * c.resources.displayMetrics.density + 0.5f).toInt()
    fun dp(c: Context, v: Int) = dp(c, v.toFloat())

    fun rounded(color: Int, radiusDp: Float, c: Context, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(c, radiusDp).toFloat(); if (stroke != 0) setStroke(dp(c, 1.5f), stroke)
    }

    fun text(c: Context, s: CharSequence, sizeSp: Float = 15f, color: Int = TEXT, bold: Boolean = false) = TextView(c).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    fun column(c: Context, pad: Int = 0) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(c, pad), dp(c, pad), dp(c, pad), dp(c, pad)) }
    fun row(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun card(c: Context, pad: Int = 14) = column(c, pad).apply { background = rounded(CARD, 14f, c) }

    fun button(c: Context, label: String, primary: Boolean = true, onClick: () -> Unit) = Button(c).apply {
        text = label; isAllCaps = false; setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(if (primary) Color.WHITE else PRIMARY)
        background = if (primary) rounded(PRIMARY, 12f, c) else rounded(Color.WHITE, 12f, c, PRIMARY)
        minimumHeight = dp(c, 48); setOnClickListener { onClick() }
    }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0, c: Context? = null, weight: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight).apply { if (c != null) topMargin = dp(c, top) }

    fun gap(c: Context, h: Int) = View(c).apply { layoutParams = LinearLayout.LayoutParams(1, dp(c, h)) }
}
