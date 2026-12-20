package dev.meowback.android

import org.junit.Assert.*
import org.junit.Test

class ImageLimitsTest {
    @Test fun fitsBothAxesWithoutUpsampling() {
        assertEquals(1600 to 900, ImageLimits.fit(3840, 2160))
        assertEquals(900 to 1600, ImageLimits.fit(2160, 3840))
        assertEquals(29 to 35, ImageLimits.fit(29, 35))
        assertEquals(1 to 1600, ImageLimits.fit(1, 32768))
    }
    @Test fun blocksAbnormalDimensions() {
        for ((w,h) in listOf(0 to 3, 1 to -1, 20000 to 20000, Int.MAX_VALUE to 3)) {
            assertTrue(runCatching { ImageLimits.fit(w,h) }.isFailure)
        }
    }
    @Test fun boundedStreamRejectsEmptyAndOversized() {
        val sample = ByteArray(65001) { (it % 255).toByte() }
        assertArrayEquals(sample, ImageLimits.read(sample.inputStream()))
        assertTrue(runCatching { ImageLimits.read(byteArrayOf().inputStream()) }.isFailure)
        val large = ByteArray(ImageLimits.MAX_INPUT + 1)
        assertTrue(runCatching { ImageLimits.read(large.inputStream()) }.isFailure)
    }
}
