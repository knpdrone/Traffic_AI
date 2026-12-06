package com.trafficvision.ui.settings

import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.trafficvision.core.Prefs
import com.trafficvision.engine.PlateMode
import com.trafficvision.limit.LimitMonitor
import com.trafficvision.ui.Ui

class SettingsActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var calText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG) }
        val col = Ui.column(this, 16); scroll.addView(col)
        col.addView(Ui.text(this, "Settings", 24f, Ui.TEXT, true))

        // --- speed & limit ---
        col.addView(section("Speed and limit"))
        val a = Ui.card(this)
        a.addView(number("Overspeed tolerance (km/h)", "Alert only when speed is above limit + this value", prefs.toleranceKmh, 0, 50) { prefs.toleranceKmh = it })
        a.addView(number("Manual speed limit (km/h)", "0 = automatic from GPS and map data", prefs.manualLimit, 0, 200) { prefs.manualLimit = it; LimitMonitor.get(this).refresh() })
        a.addView(switch("Look up limits online", "Uses OpenStreetMap when internet is available; results are saved for offline use", prefs.onlineLimit) { prefs.onlineLimit = it; LimitMonitor.get(this).refresh() })
        col.addView(a, Ui.lp(top = 6, c = this))

        // --- calibration ---
        col.addView(section("Speed calibration"))
        val b = Ui.card(this)
        calText = Ui.text(this, "", 14f, Ui.TEXT)
        b.addView(calText)
        b.addView(Ui.text(this, "Calibrate on the detection screen: drag two lines onto marks a known distance apart. Speeds are estimates and depend on camera position and calibration accuracy.", 12f, Ui.MUTED), Ui.lp(top = 4, c = this))
        b.addView(Ui.button(this, "Reset calibration", false) { prefs.resetCalibration(); showCal() }, Ui.lp(top = 8, c = this))
        col.addView(b, Ui.lp(top = 6, c = this))
        showCal()

        // --- plates ---
        col.addView(section("Number plates"))
        val c = Ui.card(this)
        c.addView(switch("Read number plates automatically", "On-device OCR, works offline", prefs.anprOn) { prefs.anprOn = it })
        c.addView(Ui.text(this, "Plate format", 14f, Ui.TEXT, true), Ui.lp(top = 8, c = this))
        val rg = RadioGroup(this)
        val r1 = RadioButton(this).apply { text = "Indian registration format (strictest, fewest false reads)"; id = View.generateViewId() }
        val r2 = RadioButton(this).apply { text = "Any format (letters + digits, 5 to 10 characters)"; id = View.generateViewId() }
        rg.addView(r1); rg.addView(r2)
        rg.check(if (prefs.plateMode == PlateMode.GENERIC) r2.id else r1.id)
        rg.setOnCheckedChangeListener { _, id -> prefs.plateMode = if (id == r2.id) PlateMode.GENERIC else PlateMode.INDIAN }
        c.addView(rg)
        c.addView(number("Merge same plate within (seconds)", "Prevents duplicate history rows when a vehicle is lost and found again", prefs.mergeWindowSec, 10, 600) { prefs.mergeWindowSec = it })
        col.addView(c, Ui.lp(top = 6, c = this))

        // --- alerts ---
        col.addView(section("Overspeed alerts"))
        val d = Ui.card(this)
        d.addView(switch("Alert sound", "", prefs.soundOn) { prefs.soundOn = it })
        d.addView(switch("Vibration", "", prefs.vibrateOn) { prefs.vibrateOn = it })
        col.addView(d, Ui.lp(top = 6, c = this))

        col.addView(Ui.text(this, "Number plates and location are personal data. Store, share and delete them in line with the laws that apply where you use this app. Changes here apply the next time detection starts.", 12f, Ui.MUTED), Ui.lp(top = 16, c = this))
        setContentView(scroll)
    }

    private fun showCal() {
        val cal = prefs.calibration
        calText.text = if (prefs.calibrated) "Calibrated: %.1f m between the two lines".format(cal.distanceM) else "Not calibrated: speed is not measured yet"
        calText.setTextColor(if (prefs.calibrated) Ui.OK else Ui.DANGER)
    }

    private fun section(t: String) = Ui.text(this, t.uppercase(), 12f, Ui.MUTED, true).also { it.setPadding(0, Ui.dp(this, 16), 0, 0) }

    private fun switch(title: String, desc: String, value: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val box = Ui.column(this).apply { setPadding(0, Ui.dp(context, 4), 0, Ui.dp(context, 4)) }
        box.addView(SwitchCompat(this).apply { text = title; isChecked = value; setOnCheckedChangeListener { _, on -> onChange(on) } })
        if (desc.isNotEmpty()) box.addView(Ui.text(this, desc, 12f, Ui.MUTED))
        return box
    }

    private fun number(title: String, desc: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit): LinearLayout {
        val box = Ui.column(this).apply { setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 6)) }
        box.addView(Ui.text(this, title, 14f, Ui.TEXT, true))
        val et = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(value.toString()); setSingleLine(true) }
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { s?.toString()?.toIntOrNull()?.let { onChange(it.coerceIn(min, max)) } }
        })
        box.addView(et, Ui.lp(Ui.dp(this, 120)))
        box.addView(Ui.text(this, desc, 12f, Ui.MUTED))
        return box
    }
}
