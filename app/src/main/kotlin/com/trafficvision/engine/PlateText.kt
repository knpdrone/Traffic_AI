package com.trafficvision.engine

enum class PlateMode { INDIAN, GENERIC }

data class PlateParse(val plate: String, val score: Float)

/** Normalises OCR text into a registration number and validates it. Pure logic, no Android. */
object PlateText {
    val STATE_CODES = setOf(
        "AN", "AP", "AR", "AS", "BR", "CH", "CG", "DD", "DL", "DN", "GA", "GJ", "HR", "HP", "JH", "JK", "KA", "KL", "LA", "LD",
        "MH", "ML", "MN", "MP", "MZ", "NL", "OD", "OR", "PB", "PY", "RJ", "SK", "TN", "TR", "TS", "TG", "UK", "UP", "WB",
    )
    private val TO_DIGIT = mapOf('O' to '0', 'Q' to '0', 'D' to '0', 'I' to '1', 'L' to '1', 'Z' to '2', 'S' to '5', 'G' to '6', 'T' to '7', 'B' to '8')
    private val TO_LETTER = mapOf('0' to 'O', '1' to 'I', '5' to 'S', '8' to 'B', '2' to 'Z', '6' to 'G')
    private val BH = Regex("^\\d{2}BH\\d{4}[A-Z]{1,2}$")

    fun normalize(raw: String): String = raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    fun isValidIndian(p: String): Boolean {
        if (BH.matches(p)) return true
        if (p.length !in 8..11 || p.substring(0, 2) !in STATE_CODES) return false
        return Regex("^[A-Z]{2}\\d{1,2}[A-Z]{0,3}\\d{4}$").matches(p)
    }

    fun isValidGeneric(p: String): Boolean =
        p.length in 5..10 && p.count { it.isLetter() } >= 1 && p.count { it.isDigit() } >= 2

    /** Best plate found anywhere inside [raw] OCR text, or null. */
    fun parse(raw: String, mode: PlateMode): PlateParse? {
        val s = normalize(raw)
        if (s.length < 5) return null
        return if (mode == PlateMode.GENERIC) {
            if (isValidGeneric(s)) PlateParse(s, 0.8f) else null
        } else parseIndian(s)
    }

    private class Cand(val plate: String, val score: Float, val fixes: Int, val coversAll: Boolean)

    /** A reading that explains the whole OCR string wins; otherwise fewer OCR corrections; otherwise the longer reading. */
    private fun better(a: Cand, b: Cand?): Boolean = b == null ||
        if (a.coversAll != b.coversAll) a.coversAll
        else if (a.fixes != b.fixes) a.fixes < b.fixes
        else a.plate.length > b.plate.length

    private fun parseIndian(s: String): PlateParse? {
        var best: Cand? = null
        for (start in 0 until s.length) for (len in 8..11) {
            if (start + len > s.length) continue
            val w = s.substring(start, start + len)
            val cover = start == 0 && len == s.length
            if (len >= 9 && BH.matches(w)) { val c = Cand(w, 1f, 0, cover); if (better(c, best)) best = c }
            for (d in 1..2) {
                val sl = len - 2 - d - 4
                if (sl !in 0..3) continue
                val types = "LL" + "D".repeat(d) + "L".repeat(sl) + "DDDD"
                var fixes = 0
                val out = StringBuilder()
                var ok = true
                for (i in w.indices) {
                    val ch = w[i]
                    if (types[i] == 'D') {
                        if (ch.isDigit()) out.append(ch)
                        else { val m = TO_DIGIT[ch]; if (m == null) { ok = false; break }; out.append(m); fixes++ }
                    } else {
                        if (ch.isLetter()) out.append(ch)
                        else { val m = TO_LETTER[ch]; if (m == null) { ok = false; break }; out.append(m); fixes++ }
                    }
                }
                if (!ok || fixes > 2) continue
                val cand = out.toString()
                if (!isValidIndian(cand)) continue
                val c = Cand(cand, 1f - 0.15f * fixes, fixes, cover)
                if (better(c, best)) best = c
            }
        }
        return best?.let { PlateParse(it.plate, it.score) }
    }
}

/** Collects plate reads for one tracked vehicle and picks the most consistent one. */
class PlateVoter {
    private class V(var count: Int = 0, var sum: Float = 0f)
    private val votes = LinkedHashMap<String, V>()
    var attempts = 0
        private set

    fun noteAttempt() { attempts++ }

    fun add(p: PlateParse) { val v = votes.getOrPut(p.plate) { V() }; v.count++; v.sum += p.score }

    /** Most-voted plate (ties broken by summed score), or null if none read. */
    fun best(): Pair<String, Int>? =
        votes.entries.maxWithOrNull(compareBy<Map.Entry<String, V>> { it.value.count }.thenBy { it.value.sum })
            ?.let { it.key to it.value.count }

    /** Confirmed once the same reading has been seen at least [minVotes] times. */
    fun confirmed(minVotes: Int = 2): String? = best()?.takeIf { it.second >= minVotes }?.first
}
