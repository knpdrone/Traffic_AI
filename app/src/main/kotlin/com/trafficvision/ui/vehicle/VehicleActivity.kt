package com.trafficvision.ui.vehicle

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.trafficvision.data.Captures
import com.trafficvision.data.Db
import com.trafficvision.engine.VehicleRecord
import com.trafficvision.ui.Ui
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Complete record of one vehicle: every detection with photos, plate, type, speed, time and location. */
class VehicleActivity : AppCompatActivity() {
    companion object { const val EXTRA_PLATE = "plate"; const val EXTRA_ID = "id" }

    private val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault())
    private val io = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG) }
        val col = Ui.column(this, 14); scroll.addView(col)
        setContentView(scroll)
        val plate = intent.getStringExtra(EXTRA_PLATE)
        val id = intent.getLongExtra(EXTRA_ID, -1)
        col.addView(Ui.text(this, "Loading...", 14f, Ui.MUTED))
        io.execute {
            val db = Db.get(this)
            val recs = if (plate != null) db.byPlate(plate) else listOfNotNull(db.byId(id))
            runOnUiThread { col.removeAllViews(); build(col, plate, recs) }
        }
    }

    private fun build(col: LinearLayout, plate: String?, recs: List<VehicleRecord>) {
        if (recs.isEmpty()) { col.addView(Ui.text(this, "Record not found.", 16f)); return }
        // ---- header ----
        val head = Ui.card(this)
        val plateView = TextView(this).apply {
            text = plate ?: "NO PLATE READ"; textSize = 28f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD); gravity = Gravity.CENTER
            setTextColor(Color.BLACK); background = Ui.rounded(if (plate != null) 0xFFFFEE58.toInt() else 0xFFE3E7EC.toInt(), 8f, context, Color.BLACK)
            setPadding(Ui.dp(context, 18), Ui.dp(context, 10), Ui.dp(context, 18), Ui.dp(context, 10))
        }
        head.addView(plateView, Ui.lp(-2))
        val types = recs.map { it.vehicleType.replace('_', ' ') }.groupingBy { it }.eachCount().entries.joinToString(", ") { it.key + (if (it.value > 1) " x${it.value}" else "") }
        val speeds = recs.mapNotNull { it.speedKmh }
        val over = recs.count { it.overspeed }
        head.addView(Ui.text(this, "${recs.size} detection" + (if (recs.size > 1) "s" else "") + "  -  " + types, 15f, Ui.TEXT, true), Ui.lp(top = 10, c = this))
        head.addView(Ui.text(this, "First seen: " + fmt.format(Date(recs.minOf { it.ts })), 13f, Ui.MUTED))
        head.addView(Ui.text(this, "Last seen: " + fmt.format(Date(recs.maxOf { it.ts })), 13f, Ui.MUTED))
        head.addView(Ui.text(this, if (speeds.isEmpty()) "Speed: not measured" else "Highest speed: ${speeds.max().toInt()} km/h   Average: ${speeds.average().toInt()} km/h", 13f, Ui.MUTED))
        head.addView(Ui.text(this, if (over > 0) "Overspeed: $over of ${recs.size} detections" else "No overspeed recorded", 14f, if (over > 0) Ui.DANGER else Ui.OK, true), Ui.lp(top = 4, c = this))
        col.addView(head)

        // ---- each detection ----
        col.addView(Ui.text(this, "Detection records", 18f, Ui.TEXT, true), Ui.lp(top = 16, c = this))
        for (r in recs) col.addView(recordCard(r), Ui.lp(top = 10, c = this))
    }

    private fun recordCard(r: VehicleRecord): LinearLayout {
        val c = Ui.card(this)
        c.addView(Ui.text(this, fmt.format(Date(r.ts)), 16f, Ui.TEXT, true))
        val photos = Ui.row(this)
        val v = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true; setBackgroundColor(0xFFE3E7EC.toInt()) }
        photos.addView(v, LinearLayout.LayoutParams(0, Ui.dp(this, 190), 2f))
        val p = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true; setBackgroundColor(0xFFF1F3F5.toInt()) }
        photos.addView(p, LinearLayout.LayoutParams(0, Ui.dp(this, 190), 1f).apply { leftMargin = Ui.dp(this@VehicleActivity, 8) })
        c.addView(photos, Ui.lp(top = 8, c = this))
        io.execute {
            val vb = Captures.load(this, r.vehicleImage, 900); val pb = Captures.load(this, r.plateImage, 500)
            runOnUiThread { vb?.let { v.setImageBitmap(it) }; if (pb != null) p.setImageBitmap(pb) else p.visibility = android.view.View.GONE }
        }
        fun line(label: String, value: String, color: Int = Ui.TEXT) = c.addView(
            Ui.text(this, "$label  $value", 14f, color), Ui.lp(top = 3, c = this))
        line("Type:", r.vehicleType.replace('_', ' '))
        line("Plate:", r.plate ?: "not read" + if (r.plateImage == null) "" else "")
        if (r.speedKmh != null) line("Speed:", "${r.speedKmh!!.toInt()} km/h" + (r.limitKmh?.let { "   (limit $it km/h)" } ?: "   (limit unknown)"), if (r.overspeed) Ui.DANGER else Ui.TEXT)
        else line("Speed:", "not measured (calibrate speed on the detection screen)", Ui.MUTED)
        if (r.overspeed) line("Status:", "OVERSPEED", Ui.DANGER)
        line("Seen until:", fmt.format(Date(r.lastTs)))
        line("Detection confidence:", "${(r.confidence * 100).toInt()}%")
        line("Source:", r.source + (if (r.model.isNotEmpty()) "  -  " + r.model else ""), Ui.MUTED)
        if (r.lat != null && r.lon != null) {
            line("Location:", String.format(Locale.US, "%.5f, %.5f", r.lat, r.lon))
            c.addView(Ui.button(this, "Open in Maps", false) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${r.lat},${r.lon}?q=${r.lat},${r.lon}(Detection)")))
            }, Ui.lp(top = 6, c = this))
        } else line("Location:", "not available (no GPS fix)", Ui.MUTED)
        return c
    }
}
