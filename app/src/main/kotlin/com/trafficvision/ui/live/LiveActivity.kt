package com.trafficvision.ui.live

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.trafficvision.alerts.AlertManager
import com.trafficvision.core.AppState
import com.trafficvision.core.Prefs
import com.trafficvision.detection.OnnxDetector
import com.trafficvision.engine.Calibration
import com.trafficvision.limit.LimitMonitor
import com.trafficvision.ui.Ui
import com.trafficvision.ui.widget.SpeedSignView
import java.util.concurrent.Executors

/** Live camera (or video file) detection screen: boxes, tracking ids, speed, plates, speed limit and overspeed alerts. */
class LiveActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var alerts: AlertManager
    private lateinit var overlay: OverlayView
    private lateinit var status: TextView
    private lateinit var limitText: TextView
    private lateinit var banner: TextView
    private lateinit var sign: SpeedSignView
    private lateinit var calPanel: LinearLayout
    private lateinit var distEdit: EditText
    private var previewView: PreviewView? = null
    private var imageView: ImageView? = null

    private var detector: OnnxDetector? = null
    private var processor: FrameProcessor? = null
    private var videoThread: Thread? = null
    private val analysisExec = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val hideBanner = Runnable { banner.visibility = View.GONE }
    @Volatile private var running = true
    private var videoUri: Uri? = null

    private val limitListener: () -> Unit = {
        sign.limit = AppState.limit.kmh
        limitText.text = "Limit: " + (AppState.limit.kmh?.let { "$it km/h" } ?: "unknown") + "  (" + AppState.limit.source + ")"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = Prefs(this)
        alerts = AlertManager(this, prefs)
        videoUri = intent.data
        buildUi()
        LimitMonitor.get(this).start()
        AppState.addListener(limitListener); limitListener()

        if (videoUri == null && checkSelfPermission(Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Camera permission is required", Toast.LENGTH_LONG).show(); finish(); return
        }
        status.text = "Loading detection model..."
        Thread {
            try {
                val det = OnnxDetector(this, prefs.useUvh)
                detector = det
                processor = FrameProcessor(this, det, if (videoUri != null) "video" else "camera") { ev -> onOverspeed(ev) }
                ui.post {
                    if (!running) return@post
                    status.text = "Model: " + det.label
                    if (videoUri != null) startVideo() else startCamera()
                }
            } catch (t: Throwable) {
                Log.e("Live", "model load failed", t)
                ui.post { status.text = "Could not load the model: " + t.message }
            }
        }.start()
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        if (videoUri != null) {
            imageView = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            root.addView(imageView, FrameLayout.LayoutParams(-1, -1))
        } else {
            previewView = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
            root.addView(previewView, FrameLayout.LayoutParams(-1, -1))
        }
        overlay = OverlayView(this)
        overlay.setCalibration(prefs.calibration)
        overlay.showLines = prefs.calibrated
        overlay.onLinesChanged = { _, _ -> }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        // top bar: status + live speed-limit sign
        val top = Ui.row(this).apply { setBackgroundColor(0x99000000.toInt()); setPadding(Ui.dp(context, 12), Ui.dp(context, 8), Ui.dp(context, 12), Ui.dp(context, 8)) }
        val tcol = Ui.column(this)
        status = Ui.text(this, "", 14f, Color.WHITE, true)
        limitText = Ui.text(this, "", 12f, 0xFFDDDDDD.toInt())
        tcol.addView(status); tcol.addView(limitText)
        top.addView(tcol, LinearLayout.LayoutParams(0, -2, 1f))
        sign = SpeedSignView(this)
        top.addView(sign, LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 64)))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        banner = Ui.text(this, "", 20f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; visibility = View.GONE; background = Ui.rounded(0xEEE53935.toInt(), 12f, context)
            setPadding(Ui.dp(context, 14), Ui.dp(context, 10), Ui.dp(context, 14), Ui.dp(context, 10))
        }
        root.addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = Ui.dp(this@LiveActivity, 92); leftMargin = Ui.dp(this@LiveActivity, 12); rightMargin = Ui.dp(this@LiveActivity, 12) })

        // bottom: calibration panel + buttons
        val bottom = Ui.column(this).apply { setBackgroundColor(0x99000000.toInt()); setPadding(Ui.dp(context, 12), Ui.dp(context, 8), Ui.dp(context, 12), Ui.dp(context, 12)) }
        calPanel = Ui.column(this).apply { visibility = View.GONE }
        calPanel.addView(Ui.text(this, "Drag the two yellow lines onto two marks across the road, then enter the real distance between them (measure it, or use road markings). Vehicles are timed between the lines.", 13f, Color.WHITE))
        val drow = Ui.row(this)
        drow.addView(Ui.text(this, "Distance (m): ", 14f, Color.WHITE))
        distEdit = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTextColor(Color.WHITE); setText(prefs.calibration.distanceM.toString()); setSingleLine(true)
        }
        drow.addView(distEdit, LinearLayout.LayoutParams(Ui.dp(this, 100), -2))
        calPanel.addView(drow)
        val crow = Ui.row(this)
        crow.addView(Ui.button(this, "Save calibration") { saveCalibration() }, LinearLayout.LayoutParams(0, -2, 1f))
        crow.addView(Ui.button(this, "Cancel", false) { closeCalibration() }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(this@LiveActivity, 8) })
        calPanel.addView(crow, Ui.lp(top = 6, c = this))
        bottom.addView(calPanel)
        val brow = Ui.row(this)
        brow.addView(Ui.button(this, "Calibrate speed", false) { openCalibration() }, LinearLayout.LayoutParams(0, -2, 1f))
        brow.addView(Ui.button(this, "Stop") { finish() }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(this@LiveActivity, 8) })
        bottom.addView(brow, Ui.lp(top = 6, c = this))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }

    private fun openCalibration() {
        overlay.editMode = true; overlay.showLines = true; calPanel.visibility = View.VISIBLE; overlay.invalidate()
    }

    private fun closeCalibration() {
        overlay.editMode = false; overlay.showLines = prefs.calibrated; calPanel.visibility = View.GONE; overlay.setCalibration(prefs.calibration)
    }

    private fun saveCalibration() {
        val d = distEdit.text.toString().toFloatOrNull()
        val cal = Calibration(minOf(overlay.lineA, overlay.lineB), maxOf(overlay.lineA, overlay.lineB), d ?: 0f)
        if (!cal.valid) { Toast.makeText(this, "Enter the distance in metres and place the lines apart", Toast.LENGTH_LONG).show(); return }
        prefs.saveCalibration(cal)
        processor?.setCalibration(cal)
        closeCalibration()
        Toast.makeText(this, "Speed calibration saved", Toast.LENGTH_SHORT).show()
    }

    private fun onOverspeed(ev: OverspeedEvent) {
        alerts.overspeed()
        ui.post {
            banner.text = "OVERSPEED  ${ev.speedKmh.toInt()} km/h  (limit ${ev.limitKmh})\n" + (ev.plate ?: ev.vehicleType)
            banner.visibility = View.VISIBLE
            ui.removeCallbacks(hideBanner); ui.postDelayed(hideBanner, 4000)
        }
    }

    private fun show(r: FrameResult) {
        overlay.show(r)
        status.text = r.summary + if (prefs.calibrated) "" else "   (speed: not calibrated)"
    }

    // ---------------- live camera ----------------
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val sel = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            val preview = Preview.Builder().setResolutionSelector(sel).build()
            preview.setSurfaceProvider(previewView!!.surfaceProvider)
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(sel)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(analysisExec) { img -> analyze(img) }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(img: ImageProxy) {
        try {
            val p = processor ?: return
            if (!running) return
            val raw = img.toBitmap()
            val rot = img.imageInfo.rotationDegrees
            val bmp = if (rot != 0) Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rot.toFloat()) }, true) else raw
            val res = p.process(bmp, img.imageInfo.timestamp / 1_000_000L)
            ui.post { if (running) show(res) }
        } catch (t: Throwable) {
            Log.e("Live", "analyze failed", t)
        } finally { img.close() }
    }

    // ---------------- video file ----------------
    private fun startVideo() {
        val uri = videoUri ?: return
        videoThread = Thread {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(this, uri)
                val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                var vw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
                var vh = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
                val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rot == 90 || rot == 270) { val t = vw; vw = vh; vh = t }
                val k = minOf(1f, 1280f / maxOf(vw, vh))
                val tw = (vw * k).toInt().coerceAtLeast(32); val th = (vh * k).toInt().coerceAtLeast(32)
                var t = 0L
                while (running && t < dur) {
                    val frame = mmr.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, tw, th)
                    if (frame != null) {
                        val res = processor!!.process(frame, t)
                        ui.post { if (running) { imageView?.setImageBitmap(frame); show(res) } }
                    }
                    t += 150
                }
                if (running) ui.post { status.text = "Video finished. " + status.text }
            } catch (e: Throwable) {
                Log.e("Live", "video failed", e)
                ui.post { status.text = "Video error: " + e.message }
            } finally { mmr.release() }
        }.also { it.start() }
    }

    override fun onDestroy() {
        super.onDestroy()
        running = false
        AppState.removeListener(limitListener)
        LimitMonitor.get(this).stop()
        ui.removeCallbacksAndMessages(null)
        val p = processor; val d = detector; val vt = videoThread
        analysisExec.shutdown()
        Thread {
            try { vt?.join(8000) } catch (_: InterruptedException) { }
            try { analysisExec.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS) } catch (_: InterruptedException) { }
            p?.close(); d?.close()
        }.start()
        alerts.release()
    }
}
