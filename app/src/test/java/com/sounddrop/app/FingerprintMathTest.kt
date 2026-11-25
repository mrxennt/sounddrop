package com.sounddrop.app

import com.sounddrop.app.audio.FingerprintMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerprintMathTest {

    @Test
    fun `identical contours encode to the same fingerprint`() {
        val levels = IntArray(FingerprintMath.LEVELS) { it % 16 }
        val a = FingerprintMath.encode(levels)
        val b = FingerprintMath.encode(levels.copyOf())
        assertEquals(a, b)
        assertEquals(0, FingerprintMath.distance(a, b))
        assertTrue(FingerprintMath.isMatch(a, b))
    }

    @Test
    fun `level encoding clamps out of range values`() {
        val encoded = FingerprintMath.encode(intArrayOf(-4, 3, 15, 99))
        assertEquals("03ff", encoded)
    }

    @Test
    fun `near identical contours match and distant ones do not`() {
        val base = IntArray(FingerprintMath.LEVELS) { 8 }
        val near = base.copyOf().also { it[0] = 9; it[1] = 7 }
        val far = IntArray(FingerprintMath.LEVELS) { 15 }

        val basePrint = FingerprintMath.encode(base)
        assertTrue(FingerprintMath.isMatch(basePrint, FingerprintMath.encode(near)))
        assertFalse(FingerprintMath.isMatch(basePrint, FingerprintMath.encode(far)))
    }

    @Test
    fun `missing or mismatched fingerprints never match`() {
        assertFalse(FingerprintMath.isMatch(null, "abcdef"))
        assertFalse(FingerprintMath.isMatch("abc", "abcd"))
        assertEquals(-1, FingerprintMath.distance("abc", "abcd"))
    }

    @Test
    fun `levels scale against the loudest window`() {
        val levels = FingerprintMath.levelOf(doubleArrayOf(0.0, 0.5, 1.0))
        assertEquals(0, levels[0])
        assertEquals(7, levels[1])
        assertEquals(15, levels[2])
    }
}
