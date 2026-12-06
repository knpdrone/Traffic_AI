package com.trafficvision.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.trafficvision.core.AppState
import com.trafficvision.core.Prefs
import com.trafficvision.data.Db
import com.trafficvision.detection.OnnxDetector
import com.trafficvision.engine.Classes
import com.trafficvision.limit.LimitMonitor
import com.trafficvision.ui.Ui
import com.trafficvision.ui.history.HistoryActivity
import com.trafficvision.ui.live.LiveActivity
import com.trafficvision.ui.settings.SettingsActivity
import com.trafficvision.ui.widget.SpeedSignView

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var sign: SpeedSignView
    private lateinit var limitSource: TextView
    private lateinit var limitRoad: TextView
    private lateinit var gps: TextView
    private lateinit var selfTest: TextView
    private lateinit var historyInfo: TextView
    private var started = false
    private var askedLocation = false
    private val REQ_LOC = 11
    private val REQ_CAM = 12
    private val REQ_VIDEO = 13
    private val limitListener: () -> Unit = { refreshLimit() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG) }
        val col = Ui.column(this, 16)
        scroll.addView(col)

        col.addView(Ui.text(this, "Traffic Vision Pro", 26f, Ui.TEXT, true))
        col.addView(Ui.text(this, "Vehicle detection, speed, number plates and history. Works offline.", 14f, Ui.MUTED))

        // ---- live speed limit ----
        val limitCard = Ui.card(this)
        limitCard.addView(Ui.text(this, "CURRENT SPEED LIMIT", 12f, Ui.MUTED, true))
        val lrow = Ui.row(this)
        sign = SpeedSignView(this)
        lrow.addView(sign, LinearLayout.LayoutParams(Ui.dp(this, 128), Ui.dp(this, 128)))
        val info = Ui.column(this).apply { setPadding(Ui.dp(context, 16), 0, 0, 0) }
        limitSource = Ui.text(this, "", 15f, Ui.TEXT, true)
        limitRoad = Ui.text(this, "", 14f, Ui.MUTED)
        gps = Ui.text(this, "", 13f, Ui.MUTED)
        info.addView(limitSource); info.addView(limitRoad); info.addView(gps)
        info.addView(Ui.button(this, "Set manual limit", false) { manualLimitDialog() }, Ui.lp(top = 8, c = this))
        lrow.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        limitCard.addView(lrow, Ui.lp(top = 8, c = this))
        col.addView(limitCard, Ui.lp(top = 16, c = this))

        // ---- actions ----
        col.addView(Ui.button(this, "Start live camera detection") { requestCameraThen { startActivity(Intent(this, LiveActivity::class.java)) } }, Ui.lp(h = Ui.dp(this, 56), top = 16, c = this))
        col.addView(Ui.button(this, "Detect in a video file", false) { pickVideo() }, Ui.lp(top = 10, c = this))
        col.addView(Ui.button(this, "History and number plate search", false) { startActivity(Intent(this, HistoryActivity::class.java)) }, Ui.lp(top = 10, c = this))
        historyInfo = Ui.text(this, "", 13f, Ui.MUTED)
        col.addView(historyInfo, Ui.lp(top = 4, c = this))

        // ---- model ----
        val modelCard = Ui.card(this)
        val sw = SwitchCompat(this).apply {
            text = "Use Indian CCTV model (UVH-26)"; isChecked = prefs.useUvh
            setOnCheckedChangeListener { _, on -> prefs.useUvh = on }
        }
        modelCard.addView(sw)
        modelCard.addView(Ui.text(this, "Off: general road model (YOLO26s, COCO). On: model trained on Indian traffic (cars, autos, two-wheelers, buses, trucks, LCVs). Applies the next time detection starts.", 12f, Ui.MUTED))
        col.addView(modelCard, Ui.lp(top = 16, c = this))

        col.addView(Ui.button(this, "Settings and speed calibration", false) { startActivity(Intent(this, SettingsActivity::class.java)) }, Ui.lp(top = 10, c = this))
        col.addView(Ui.button(this, "Run self-test on sample image", false) { runSelfTest() }, Ui.lp(top = 10, c = this))
        selfTest = Ui.text(this, "", 13f, Ui.TEXT)
        col.addView(selfTest, Ui.lp(top = 6, c = this))
        setContentView(scroll)
    }

    override fun onStart() {
        super.onStart()
        AppState.addListener(limitListener)
        val mon = LimitMonitor.get(this)
        if (!mon.hasPermission() && !askedLocation) {
            askedLocation = true
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOC)
        }
        mon.start(); started = true
        refreshLimit()
        historyInfo.text = "${Db.get(this).count()} vehicle records saved on this phone"
    }

    override fun onStop() {
        super.onStop()
        AppState.removeListener(limitListener)
        if (started) { LimitMonitor.get(this).stop(); started = false }
    }

    private fun refreshLimit() {
        val l = AppState.limit
        sign.limit = l.kmh
        limitSource.text = if (l.kmh != null) "${l.kmh} km/h  -  ${l.source}" else l.source
        limitRoad.text = l.road ?: ""
        limitRoad.visibility = if (l.road == null) View.GONE else View.VISIBLE
        val loc = AppState.location
        gps.text = if (loc != null) "GPS fix, accuracy about ${loc.accuracy.toInt()} m" else "No GPS fix yet"
    }

    private fun manualLimitDialog() {
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER; hint = "km/h (0 = automatic)"
            setText(prefs.manualLimit.toString())
        }
        AlertDialog.Builder(this).setTitle("Manual speed limit")
            .setMessage("Use this when map data is missing or wrong. Enter 0 to go back to automatic.")
            .setView(et)
            .setPositiveButton("Set") { _, _ ->
                prefs.manualLimit = (et.text.toString().toIntOrNull() ?: 0).coerceIn(0, 200)
                LimitMonitor.get(this).refresh()
            }.setNegativeButton("Cancel", null).show()
    }

    private var pendingAfterCamera: (() -> Unit)? = null
    private fun requestCameraThen(go: () -> Unit) {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) go()
        else { pendingAfterCamera = go; requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAM) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOC) { LimitMonitor.get(this).let { if (started) { it.stop(); it.start() } } }
        if (requestCode == REQ_CAM) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) pendingAfterCamera?.invoke()
            else Toast.makeText(this, "Camera permission is needed for live detection", Toast.LENGTH_LONG).show()
            pendingAfterCamera = null
        }
    }

    private fun pickVideo() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "video/*" }, REQ_VIDEO)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VIDEO && resultCode == RESULT_OK && data?.data != null) {
            startActivity(Intent(this, LiveActivity::class.java).apply { this.data = data.data; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) })
        }
    }

    private fun runSelfTest() {
        selfTest.setTextColor(Ui.TEXT); selfTest.text = "Running..."
        Thread {
            val msg = try {
                val bmp = assets.open("samples/sample_traffic.jpg").use { BitmapFactory.decodeStream(it) }
                OnnxDetector(this, prefs.useUvh).use { det ->
                    det.detect(bmp)
                    val t0 = System.nanoTime()
                    val d = det.detect(bmp)
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    val counts = d.groupingBy { Classes.NAMES[it.cls] }.eachCount().entries.joinToString(", ") { "${it.key}: ${it.value}" }
                    "OK  ${det.label}\n${d.size} vehicles found in ${ms} ms\n$counts"
                }
            } catch (t: Throwable) { "FAILED: " + t.message }
            runOnUiThread { selfTest.text = msg; selfTest.setTextColor(if (msg.startsWith("OK")) Ui.OK else Ui.DANGER) }
        }.start()
    }
}
