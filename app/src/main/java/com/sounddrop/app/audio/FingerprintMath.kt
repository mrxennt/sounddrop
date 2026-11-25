package com.sounddrop.app.audio

/**
 * Pure-Kotlin fingerprint maths, kept free of Android imports so it can be
 * covered by JVM unit tests.
 *
 * A fingerprint is a loudness contour: the first seconds of audio are cut into
 * [LEVELS] equal windows, each window's RMS is quantised to 0..15 and written as
 * one hex digit. Two copies of the same sound produce contours that differ only
 * by encoding noise, so a small L1 distance between digits means a duplicate.
 */
object FingerprintMath {

    const val LEVELS = 32
    const val DEFAULT_MAX_DISTANCE = 46

    /** @param levels RMS levels in 0..15, one per window. */
    fun encode(levels: IntArray): String {
        val digits = "0123456789abcdef"
        return buildString(levels.size) {
            for (level in levels) {
                append(digits[level.coerceIn(0, 15)])
            }
        }
    }

    /** Sum of absolute differences between two fingerprints; -1 if incomparable. */
    fun distance(a: String?, b: String?): Int {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return -1
        if (a.length != b.length) return -1
        var total = 0
        for (i in a.indices) {
            val left = Character.digit(a[i], 16)
            val right = Character.digit(b[i], 16)
            if (left < 0 || right < 0) return -1
            total += kotlin.math.abs(left - right)
        }
        return total
    }

    fun isMatch(a: String?, b: String?, maxDistance: Int = DEFAULT_MAX_DISTANCE): Boolean {
        val distance = distance(a, b)
        return distance in 0..maxDistance
    }

    /** Turns raw per-window RMS values into 0..15 levels, scaled to the loudest window. */
    fun levelOf(values: DoubleArray): IntArray {
        val peak = values.maxOrNull()?.takeIf { it > 0.0 } ?: return IntArray(values.size)
        return IntArray(values.size) { index ->
            ((values[index] / peak) * 15.0).toInt().coerceIn(0, 15)
        }
    }
}
