package cn.wangstares.starveil.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveformMathTest {
    @Test fun peaksFromPcmProducesNormalizedBins() {
        val samples = ShortArray(1000) { i -> if (i < 500) 0 else 16384 }
        val peaks = waveformPeaksFromPcm(samples, 10)
        assertEquals(10, peaks.size)
        assertTrue(peaks.take(5).all { it == 0f })
        assertTrue(peaks.drop(5).all { it > 0.2f && it <= 1f })
        assertTrue(waveformPeaksFromPcm(ShortArray(0), 10).isEmpty())
        assertTrue(waveformPeaksFromPcm(samples, 0).isEmpty())
    }

    @Test fun monoDownmixAveragesStereoChannels() {
        val bytes = byteArrayOf(
            0x00, 0x40, 0x00, 0x40, // L=16384 R=16384 -> 16384
            0x00, 0x00, 0x00, 0x40, // L=0 R=16384 -> 8192
        )
        val dst = ArrayList<Short>()
        appendMonoSamples(dst, bytes, bytes.size, 2)
        assertEquals(listOf<Short>(16384, 8192), dst)
    }

    @Test fun peaksJsonIsValidShape() {
        val json = peaksJson(listOf(0f, 0.5f, 1f))
        assertTrue(json.startsWith("{\"version\":1,\"peaks\":["))
        assertTrue(json.contains("0.000,0.500,1.000"))
        assertTrue(json.endsWith("]}"))
    }
}
