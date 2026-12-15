package com.example.timeback.domain

/**
 * Compares dot-separated semantic version tags such as "v1.0.1" vs "1.0" or "v1.2.0".
 */
object VersionComparator {

    fun normalize(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
    }

    fun parseSegments(version: String): List<Int> {
        val clean = normalize(version)
        if (clean.isEmpty()) return listOf(0)
        return clean.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    /**
     * Returns > 0 if [candidate] is newer than [current], 0 if equal, < 0 if older.
     */
    fun compare(candidate: String, current: String): Int {
        val a = parseSegments(candidate)
        val b = parseSegments(current)
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun isNewer(candidate: String, current: String): Boolean = compare(candidate, current) > 0
}
