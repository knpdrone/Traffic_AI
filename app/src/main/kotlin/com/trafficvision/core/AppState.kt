package com.trafficvision.core

import android.location.Location
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

data class LimitInfo(val kmh: Int?, val source: String, val road: String?)

/** Process-wide live state shared by the main screen, the detection screen and the pipeline. */
object AppState {
    @Volatile var location: Location? = null
    @Volatile var limit: LimitInfo = LimitInfo(null, "Waiting for GPS...", null)

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun notifyChanged() { main.post { for (l in listeners) l() } }
}
