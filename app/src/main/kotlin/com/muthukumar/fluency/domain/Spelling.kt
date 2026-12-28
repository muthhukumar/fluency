package com.muthukumar.fluency.domain

import kotlin.math.abs

/** Helpers for words that are typed, not picked: how far off a spelling is, and where an inflected form comes from. */
object Spelling {
    /**
     * Letters to add, drop, change or swap with their neighbour to get from [a] to [b];
     * null when it takes more than [max].
     */
    fun distance(a: String, b: String, max: Int): Int? {
        if (abs(a.length - b.length) > max) return null
        var beforeLast = IntArray(b.length + 1)
        var last = IntArray(b.length + 1) { it }
        var row = IntArray(b.length + 1)
        for (i in 1..a.length) {
            row[0] = i
            var best = i
            for (j in 1..b.length) {
                val same = a[i - 1] == b[j - 1]
                var d = minOf(row[j - 1] + 1, last[j] + 1, last[j - 1] + if (same) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d = minOf(d, beforeLast[j - 2] + 1)
                row[j] = d
                if (d < best) best = d
            }
            if (best > max) return null
            val spare = beforeLast
            beforeLast = last
            last = row
            row = spare
        }
        return last[b.length].takeIf { it <= max }
    }

    /** Words that [form] could be a regular form of, likeliest first: "parties" → party, "stopped" → stop. */
    fun baseForms(form: String): List<String> {
        val out = LinkedHashSet<String>()
        fun strip(ending: String, y: Boolean = false) {
            if (!form.endsWith(ending) || form.length < ending.length + 2) return
            val stem = form.dropLast(ending.length)
            if (y && stem.endsWith("i")) out += stem.dropLast(1) + "y"
            if (stem.length > 2 && stem.last() == stem[stem.length - 2]) out += stem.dropLast(1)
            out += stem
            out += stem + "e"
        }
        strip("'s")
        strip("ing")
        strip("ed", y = true)
        strip("est", y = true)
        strip("er", y = true)
        strip("es", y = true)
        strip("ly", y = true)
        if (form.endsWith("s") && !form.endsWith("ss") && form.length > 3) out += form.dropLast(1)
        out -= form
        return out.toList()
    }
}
