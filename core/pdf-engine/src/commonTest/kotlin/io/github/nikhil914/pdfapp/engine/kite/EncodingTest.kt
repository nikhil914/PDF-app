package io.github.nikhil914.pdfapp.engine.kite

import io.github.yuroyami.kitepdf.core.compression.Zlib
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EncodingTest {
    @Test
    fun writesNumbersTheWayPdfWantsThem() {
        assertEquals("0", decimal(0.0))
        assertEquals("0", decimal(-0.00001))
        assertEquals("-0.5", decimal(-0.5))
        assertEquals("12.3457", decimal(12.34567))
        assertEquals("100", decimal(100.0))
        assertEquals("1000000", decimal(1e6))
        assertEquals("0.0001", decimal(0.0001))
        assertFailsWith<IllegalArgumentException> { decimal(Double.NaN) }
    }

    @Test
    fun knowsTheLettersOfTheStandardFonts() {
        assertContentEquals(byteArrayOf(0x41, 0xE9.toByte(), 0x80.toByte(), 0x9F.toByte(), 0x3F), WinAnsi.encode("Aé€Ÿж"))
        assertEquals("41E980", hex(WinAnsi.encode("Aé€")))
        assertTrue("Café – €5".all(WinAnsi::canEncode))
        for (char in "ж中\u0081\ufffd") assertFalse(WinAnsi.canEncode(char))
    }

    @Test
    fun writesTextOutsideAscii() {
        assertContentEquals(byteArrayOf(-2, -1, 0x09, 0x28, 0xD8.toByte(), 0x3D, 0xDE.toByte(), 0x00), utf16("न😀"))
        assertEquals(listOf(0x928, 0x1F600), codePoints("न😀"))
    }

    @Test
    fun packsWhatItCanUnpack() {
        val data = ByteArray(5000) { (it % 7).toByte() }
        assertTrue(deflate(data).size < 200)
        assertContentEquals(data, Zlib.decode(deflate(data)))
    }

    @Test
    fun drawsRandomNumbersOfEverySize() {
        val drawn = List(64) { secureRandom.nextInt() }
        assertTrue(drawn.distinct().size > 60)
        assertEquals(0, secureRandom.nextBits(0))
        assertTrue(List(200) { secureRandom.nextBits(3) }.toSet() == (0..7).toSet())
    }
}
