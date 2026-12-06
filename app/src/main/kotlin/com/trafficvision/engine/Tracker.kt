package com.trafficvision.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Port of the original app's track state. Behaviour (velocity smoothing, class voting, coasting) is unchanged. */
class Track(val id: Int, d: Det) {
    var x1 = d.x1; var y1 = d.y1; var x2 = d.x2; var y2 = d.y2
    var vx = 0f; var vy = 0f
    var hits = 1
    var missed = 0
    var lastConf = d.conf
    var sumConf = d.conf
    val classScore = FloatArray(Classes.NAMES.size).also { it[d.cls] += d.conf }
    var confirmed = false
    var counted = false
    var bestConf = d.conf
    var bestDet: Det = d
    private var obsCx = (d.x1 + d.x2) / 2f
    private var obsCy = (d.y1 + d.y2) / 2f

    val cls: Int get() {
        var best = 0
        for (i in classScore.indices) if (classScore[best] < classScore[i]) best = i
        return best
    }
    val meanConf: Float get() = sumConf / hits
    val cx: Float get() = (x1 + x2) / 2f
    val cy: Float get() = (y1 + y2) / 2f

    fun predicted() = floatArrayOf(x1 + vx, y1 + vy, x2 + vx, y2 + vy)

    fun update(d: Det) {
        val ncx = (d.x1 + d.x2) / 2f
        val ncy = (d.y1 + d.y2) / 2f
        val dt = (missed + 1).toFloat()
        val ivx = (ncx - obsCx) / dt
        val ivy = (ncy - obsCy) / dt
        if (hits == 1) { vx = ivx; vy = ivy } else { vx = vx * 0.4f + ivx * 0.6f; vy = vy * 0.4f + ivy * 0.6f }
        obsCx = ncx; obsCy = ncy
        x1 = d.x1; y1 = d.y1; x2 = d.x2; y2 = d.y2
        classScore[d.cls] += d.conf
        lastConf = d.conf
        sumConf += d.conf
        hits++
        missed = 0
        if (d.conf > bestConf) { bestConf = d.conf; bestDet = d }
    }

    fun coast() {
        x1 += vx; x2 += vx; y1 += vy; y2 += vy
        vx *= 0.9f; vy *= 0.9f
        missed++
    }

    fun asDet() = Det(x1, y1, x2, y2, cls, lastConf)
}

class Tracker(
    private val minHits: Int = 3,
    private val maxMissed: Int = 8,
    private val matchIou: Float = 0.25f,
    private val fastConfirmConf: Float = 0.6f,
    private val showMissed: Int = 2,
    private val gateNew: Float = 1.2f,
    private val gateKnown: Float = 0.75f,
    private val gateGrow: Float = 0.2f,
) {
    private var nextId = 1
    val tracks = ArrayList<Track>()
    val counts = IntArray(Classes.NAMES.size)
    val totalCount: Int get() = counts.sum()

    /** Tracks dropped during the most recent [update] call (lost for more than maxMissed frames). */
    val removed = ArrayList<Track>()

    private class Pair(val t: Int, val d: Int, val v: Float)

    private fun score(t: Track, d: Det): Float {
        val p = t.predicted()
        val v = Geometry.iouBox(p[0], p[1], p[2], p[3], d.x1, d.y1, d.x2, d.y2)
        if (v >= matchIou) return 0.5f + v
        if (Classes.family(t.cls) != Classes.family(d.cls)) return -1f
        if (!t.confirmed && (d.conf < 0.5f || t.meanConf < 0.5f)) return -1f
        val pw = p[2] - p[0]; val ph = p[3] - p[1]
        val dw = d.x2 - d.x1; val dh = d.y2 - d.y1
        val pa = pw * ph; val da = dw * dh
        if (pa > 0f && da > 0f) {
            val ratio = da / pa
            if (ratio < 0.25f || ratio > 4f) return -1f
            val size = max(max(pw, ph), max(dw, dh))
            val dx = (d.x1 + d.x2) / 2f - (p[0] + p[2]) / 2f
            val dy = (d.y1 + d.y2) / 2f - (p[1] + p[3]) / 2f
            val nd = sqrt(dx * dx + dy * dy) / size
            val gate = min((if (t.hits < 2) gateNew else gateKnown) + gateGrow * t.missed, 2f)
            if (nd > gate) return -1f
            return (1f - nd / gate) * 0.5f * 0.5f + v
        }
        return -1f
    }

    /** Returns tracks that became confirmed on this frame. */
    fun update(dets: List<Det>): List<Track> {
        removed.clear()
        val usedDet = BooleanArray(dets.size)
        val usedTrk = BooleanArray(tracks.size)
        val pairs = ArrayList<Pair>()
        for (ti in tracks.indices) for (di in dets.indices) {
            val sc = score(tracks[ti], dets[di])
            if (sc >= 0f) pairs.add(Pair(ti, di, sc))
        }
        pairs.sortByDescending { it.v }
        for (p in pairs) {
            if (!usedTrk[p.t] && !usedDet[p.d]) {
                usedTrk[p.t] = true; usedDet[p.d] = true
                tracks[p.t].update(dets[p.d])
            }
        }
        for (ti in tracks.indices) if (!usedTrk[ti]) tracks[ti].coast()
        for (di in dets.indices) {
            if (usedDet[di]) continue
            val d = dets[di]
            var dup = false
            for (t in tracks) {
                if (Geometry.iouBox(t.x1, t.y1, t.x2, t.y2, d.x1, d.y1, d.x2, d.y2) > 0.55f) { dup = true; break }
            }
            if (!dup) tracks.add(Track(nextId++, d))
        }
        val newly = ArrayList<Track>()
        for (t in tracks) {
            if (!t.confirmed && (t.hits >= minHits || (t.hits >= 2 && t.meanConf >= fastConfirmConf))) {
                t.confirmed = true
                if (!t.counted) { t.counted = true; counts[t.cls]++; newly.add(t) }
            }
        }
        val it = tracks.iterator()
        while (it.hasNext()) { val t = it.next(); if (t.missed > maxMissed) { removed.add(t); it.remove() } }
        return newly
    }

    fun visibleTracks(): List<Track> = tracks.filter { it.confirmed && it.missed <= showMissed }
}
