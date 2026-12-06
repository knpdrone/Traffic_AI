package com.trafficvision.ui.history

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.trafficvision.backup.BackupManager
import com.trafficvision.data.Captures
import com.trafficvision.data.Db
import com.trafficvision.engine.VehicleRecord
import com.trafficvision.ui.Ui
import com.trafficvision.ui.vehicle.VehicleActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class HistoryActivity : AppCompatActivity() {
    private class Row(val rec: VehicleRecord, var count: Int, var anyOver: Boolean)

    private lateinit var db: Db
    private lateinit var search: EditText
    private lateinit var onlyOver: CheckBox
    private lateinit var summary: TextView
    private lateinit var list: ListView
    private val rows = ArrayList<Row>()
    private val io = Executors.newSingleThreadExecutor()
    private val thumbs = Executors.newFixedThreadPool(2)
    private val cache = LruCache<String, Bitmap>(80)
    private val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault())
    private val REQ_BACKUP = 21
    private val REQ_RESTORE = 22
    @Volatile private var queryToken = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = Db.get(this)
        val root = Ui.column(this, 12).apply { setBackgroundColor(Ui.BG) }
        root.addView(Ui.text(this, "History", 24f, Ui.TEXT, true))

        search = EditText(this).apply {
            hint = "Search number plate (e.g. MH12AB1234)"; setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = Ui.rounded(Color.WHITE, 12f, context, 0xFFCFD6DD.toInt())
            setPadding(Ui.dp(context, 14), Ui.dp(context, 12), Ui.dp(context, 14), Ui.dp(context, 12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { refresh() }
            })
        }
        root.addView(search, Ui.lp(top = 8, c = this))
        onlyOver = CheckBox(this).apply { text = "Overspeed only"; setOnCheckedChangeListener { _, _ -> refresh() } }
        root.addView(onlyOver)
        summary = Ui.text(this, "", 13f, Ui.MUTED)
        root.addView(summary)

        list = ListView(this).apply { divider = null; dividerHeight = Ui.dp(context, 8); clipToPadding = false }
        list.adapter = Adapter()
        list.setOnItemClickListener { _, _, pos, _ ->
            val r = rows[pos].rec
            startActivity(Intent(this, VehicleActivity::class.java).putExtra(VehicleActivity.EXTRA_PLATE, r.plate).putExtra(VehicleActivity.EXTRA_ID, r.id))
        }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = Ui.dp(this@HistoryActivity, 6) })

        val b1 = Ui.row(this)
        b1.addView(Ui.button(this, "Export CSV", false) { exportCsv() }, LinearLayout.LayoutParams(0, -2, 1f))
        b1.addView(Ui.button(this, "Backup", false) { pickBackupTarget() }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(this@HistoryActivity, 6) })
        b1.addView(Ui.button(this, "Restore", false) { pickRestoreSource() }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(this@HistoryActivity, 6) })
        b1.addView(Ui.button(this, "Clear", false) { confirmClear() }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(this@HistoryActivity, 6) })
        root.addView(b1, Ui.lp(top = 8, c = this))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val token = ++queryToken
        val q = search.text.toString(); val over = onlyOver.isChecked
        io.execute {
            val recs = try { db.search(q, over) } catch (e: Exception) { emptyList() }
            val map = LinkedHashMap<String, Row>()
            for (r in recs) {
                val k = r.plate ?: "id:${r.id}"
                val e = map[k]
                if (e == null) map[k] = Row(r, 1, r.overspeed) else { e.count++; if (r.overspeed) e.anyOver = true }
            }
            runOnUiThread {
                if (token != queryToken) return@runOnUiThread
                rows.clear(); rows.addAll(map.values)
                (list.adapter as BaseAdapter).notifyDataSetChanged()
                summary.text = if (recs.isEmpty()) (if (q.isBlank() && !over) "No detections saved yet. Start live detection to build history." else "No matching vehicles.")
                else "${rows.size} vehicles  -  ${recs.size} detections"
            }
        }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = rows[i].rec.id

        private inner class H(val v: LinearLayout, val img: ImageView, val plate: TextView, val l2: TextView, val l3: TextView, val l4: TextView)

        override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
            val h = (cv?.tag as? H) ?: run {
                val v = Ui.row(this@HistoryActivity).apply { background = Ui.rounded(Ui.CARD, 14f, context); setPadding(Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10)) }
                val img = ImageView(this@HistoryActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFFE3E7EC.toInt()) }
                v.addView(img, LinearLayout.LayoutParams(Ui.dp(this@HistoryActivity, 84), Ui.dp(this@HistoryActivity, 84)))
                val c = Ui.column(this@HistoryActivity).apply { setPadding(Ui.dp(context, 12), 0, 0, 0) }
                val p = Ui.text(this@HistoryActivity, "", 18f, Ui.TEXT, true)
                val a = Ui.text(this@HistoryActivity, "", 14f, Ui.TEXT)
                val b = Ui.text(this@HistoryActivity, "", 12f, Ui.MUTED)
                val d = Ui.text(this@HistoryActivity, "", 12f, Ui.MUTED)
                c.addView(p); c.addView(a); c.addView(b); c.addView(d)
                v.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
                H(v, img, p, a, b, d).also { v.tag = it }
            }
            val row = rows[i]; val r = row.rec
            h.plate.text = r.plate ?: "No plate read"
            h.plate.setTextColor(if (r.plate == null) Ui.MUTED else Ui.TEXT)
            val sp = r.speedKmh?.let { "${it.toInt()} km/h" + (r.limitKmh?.let { l -> " (limit $l)" } ?: "") } ?: "speed not measured"
            h.l2.text = r.vehicleType.replace('_', ' ').replaceFirstChar { it.uppercase() } + "  -  " + sp
            h.l2.setTextColor(if (row.anyOver) Ui.DANGER else Ui.TEXT)
            h.l3.text = fmt.format(Date(r.ts))
            h.l4.text = (if (row.count > 1) "${row.count} detections   " else "") + (if (row.anyOver) "OVERSPEED   " else "") + (r.lat?.let { String.format(Locale.US, "%.4f, %.4f", it, r.lon ?: 0.0) } ?: "")
            h.l4.setTextColor(if (row.anyOver) Ui.DANGER else Ui.MUTED)
            val key = r.vehicleImage ?: ""
            h.img.tag = key
            val cached = cache.get(key)
            if (cached != null) h.img.setImageBitmap(cached)
            else { h.img.setImageDrawable(null); if (key.isNotEmpty()) thumbs.execute {
                val bmp = Captures.load(this@HistoryActivity, key, 200)
                if (bmp != null) { cache.put(key, bmp); runOnUiThread { if (h.img.tag == key) h.img.setImageBitmap(bmp) } }
            } }
            return h.v
        }
    }

    // ---------- export / backup / restore / clear ----------
    private fun exportCsv() {
        io.execute {
            try {
                val f = db.exportCsv(File(cacheDir, "exports"))
                val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
                runOnUiThread {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Export history"))
                }
            } catch (e: Exception) { toast("Export failed: " + e.message) }
        }
    }

    private fun pickBackupTarget() {
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, BackupManager.suggestedName()), REQ_BACKUP)
    }

    private fun pickRestoreSource() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_RESTORE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == REQ_BACKUP) {
            toast("Backing up...")
            io.execute { try { val n = BackupManager.backupTo(this, uri); toast("Backup saved ($n files). Choose Google Drive in the picker to keep it in the cloud.") } catch (e: Exception) { toast("Backup failed: " + e.message) } }
        } else if (requestCode == REQ_RESTORE) {
            AlertDialog.Builder(this).setTitle("Restore backup?")
                .setMessage("This replaces ALL current history and photos with the backup. Your current data is saved first and put back automatically if the restore fails.")
                .setPositiveButton("Restore") { _, _ ->
                    toast("Restoring...")
                    io.execute {
                        try { val n = BackupManager.restoreFrom(this, uri); cache.evictAll(); toast("Restored $n records"); runOnUiThread { refresh() } }
                        catch (e: Exception) { toast("Restore failed, nothing changed: " + e.message); runOnUiThread { refresh() } }
                    }
                }.setNegativeButton("Cancel", null).show()
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this).setTitle("Delete all history?")
            .setMessage("All records and photos will be deleted. A safety copy is kept inside the app, but use Backup first if you want to keep this data.")
            .setPositiveButton("Delete all") { _, _ ->
                io.execute {
                    try { BackupManager.safetyBackup(this, "pre_clear"); db.clearAll(); Captures.deleteAll(this); cache.evictAll(); toast("History cleared"); runOnUiThread { refresh() } }
                    catch (e: Exception) { toast("Could not clear: " + e.message) }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun toast(m: String) = runOnUiThread { Toast.makeText(this, m, Toast.LENGTH_LONG).show() }
}
