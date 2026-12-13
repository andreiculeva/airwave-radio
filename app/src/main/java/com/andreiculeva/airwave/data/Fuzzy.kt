package com.andreiculeva.airwave.data

import java.text.Normalizer

/** Typo-tolerant matching of a search query against station names. */
object Fuzzy {
    private val marks = Regex("\\p{Mn}+")
    private val nonAlnum = Regex("[^a-z0-9]+")

    /** "Rádio Hot-Style!" -> "radio hot style" */
    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "").lowercase().replace(nonAlnum, " ").trim()

    /** "Rádio Hot-Style!" -> "radiohotstyle" */
    fun compact(s: String): String = normalize(s).replace(" ", "")

    /** How many typos we forgive for a word of this length. */
    private fun allowed(len: Int) = when {
        len <= 3 -> 0
        len <= 5 -> 1
        len <= 9 -> 2
        else -> 3
    }

    /**
     * Smallest edit distance between [p] and any substring of [t] (Sellers' algorithm),
     * so "hostyle" vs "radiohotstyle" = 1. Results above [max] are reported as max + 1.
     */
    fun substringDistance(p: String, t: String, max: Int = Int.MAX_VALUE): Int {
        if (p.isEmpty()) return 0
        val m = p.length
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        var best = prev[m]
        for (j in 1..t.length) {
            cur[0] = 0
            val tc = t[j - 1]
            for (i in 1..m) {
                val cost = if (p[i - 1] == tc) 0 else 1
                cur[i] = minOf(prev[i - 1] + cost, prev[i] + 1, cur[i - 1] + 1)
            }
            if (cur[m] < best) best = cur[m]
            if (best == 0) return 0
            val tmp = prev; prev = cur; cur = tmp
        }
        return if (best > max) max + 1 else best
    }

    /** Prepared query so scoring thousands of names stays fast. */
    class Query(raw: String) {
        val compact = compact(raw)
        val tokens = normalize(raw).split(' ').filter { it.length >= 2 }
        val isEmpty get() = compact.isEmpty()
    }

    /** 0 = no match; higher is better (about 0.5 – 1.3). [name] must already be compacted. */
    fun score(q: Query, compactName: String): Double {
        val qc = q.compact
        if (qc.isEmpty() || compactName.isEmpty()) return 0.0
        val idx = compactName.indexOf(qc)
        if (idx >= 0) {
            var s = 1.0
            if (idx == 0) s += 0.2
            if (compactName.length == qc.length) s += 0.1
            // shorter names that are mostly the query rank higher
            s += 0.1 * qc.length / compactName.length
            return s
        }
        val allow = allowed(qc.length)
        if (allow > 0 && compactName.length >= qc.length - allow) {
            val d = substringDistance(qc, compactName, allow)
            if (d <= allow) return 0.85 - 0.1 * d + 0.05 * qc.length / compactName.length
        }
        // several words in any order, each allowed its own typos ("style hot", "radoi deejay")
        if (q.tokens.size > 1) {
            var total = 0
            for (t in q.tokens) {
                val a = allowed(t.length)
                val d = if (compactName.contains(t)) 0 else substringDistance(t, compactName, a)
                if (d > a) return 0.0
                total += d
            }
            return 0.7 - 0.05 * total
        }
        return 0.0
    }
}
