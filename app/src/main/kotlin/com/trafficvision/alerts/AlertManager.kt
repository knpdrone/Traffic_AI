package com.trafficvision.alerts

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator
import com.trafficvision.core.Prefs

/** Audio + haptic overspeed alert (the visual banner and red box are drawn by the live screen). */
class AlertManager(ctx: Context, private val prefs: Prefs) {
    private val tone: ToneGenerator? = try { ToneGenerator(AudioManager.STREAM_ALARM, 100) } catch (e: RuntimeException) { null }
    private val vibrator: Vibrator? = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    private var lastMs = 0L

    fun overspeed() {
        val now = System.currentTimeMillis()
        if (now - lastMs < 1500) return
        lastMs = now
        if (prefs.soundOn) tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 450)
        if (prefs.vibrateOn) vibrator?.vibrate(VibrationEffect.createOneShot(350, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun release() { try { tone?.release() } catch (_: Exception) { } }
}
