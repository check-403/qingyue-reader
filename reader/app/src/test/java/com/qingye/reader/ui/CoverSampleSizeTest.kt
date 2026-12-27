package com.qingye.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverSampleSizeTest {

    @Test
    fun returnsOneForSmallOrInvalidImages() {
        assertEquals(1, calculateInSampleSize(180, 240, 240, 320))
        assertEquals(1, calculateInSampleSize(0, 100, 240, 320))
        assertEquals(1, calculateInSampleSize(100, -10, 240, 320))
    }

    @Test
    fun downsamplesHighResCoverByPowerOfTwo() {
        assertEquals(8, calculateInSampleSize(3000, 4000, 240, 320))
        assertEquals(2, calculateInSampleSize(600, 800, 240, 320))
    }
}
