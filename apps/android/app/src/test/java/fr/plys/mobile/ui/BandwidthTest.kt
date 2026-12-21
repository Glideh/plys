package fr.plys.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class BandwidthTest {
    @Test
    fun storedChoiceFallsBackToAuto() {
        assertNull(bandwidthChoiceOf(null))
        assertNull(bandwidthChoiceOf("auto"))
        assertNull(bandwidthChoiceOf("1234"))
        assertEquals(4_000_000L, bandwidthChoiceOf("4000000"))
        assertEquals(0L, bandwidthChoiceOf("0"))
    }

    @Test
    fun limitsFollowTheDetectedBandwidth() {
        assertEquals(7_500_000L, limitFor(10_000_000))
        assertEquals(500_000L, limitFor(200_000))
        assertEquals(0L, limitFor(100_000_000))
    }

    @Test
    fun autoStartsWithoutLimitUntilAStall() {
        assertEquals(0L, autoStartLimit(AutoBandwidth(3_000_000, 0)))
        assertEquals(2_300_000L, autoStartLimit(AutoBandwidth(3_000_000, 2_000_000)))
        assertEquals(15_000_000L, autoStartLimit(AutoBandwidth(20_000_000, 2_000_000)))
        assertEquals(2_000_000L, autoStartLimit(AutoBandwidth(0, 2_000_000)))
        assertEquals(8_000_000L, maxBitrateFor(8_000_000, AutoBandwidth(1, 1)))
        assertEquals(0L, maxBitrateFor(0, AutoBandwidth(1_000_000, 1_000_000)))
    }

    @Test
    fun stallsLowerTheQualityOnlyAboveTheBandwidth() {
        assertEquals(3_000_000L, limitAfterStall(4_000_000, 10_000_000, 0))
        assertNull(limitAfterStall(20_000_000, 10_000_000, 0))
        assertNull(limitAfterStall(0, 10_000_000, 0))
        assertNull(limitAfterStall(4_000_000, 0, 0))
        assertNull(limitAfterStall(4_000_000, 10_000_000, 3_000_000))
        assertEquals(1_500_000L, limitAfterStall(2_000_000, 3_000_000, 3_000_000))
    }

    @Test
    fun metersMeasureBandwidthAndStream() {
        val meter = BandwidthMeter()
        meter.add(1_000_000, 1000)
        assertEquals(0L, meter.estimate)
        meter.add(1_000_000, 1000)
        assertEquals(8_000_000L, meter.estimate)
        meter.add(1_000_000, 4000)
        assertTrue(meter.estimate < 8_000_000)
        meter.add(100, 1)
        assertEquals(3, meter.samples)

        val stream = StreamBitrateMeter()
        assertEquals(0L, stream.bitrate)
        stream.add(2_000_000, 4000)
        stream.add(1_000_000, 4000)
        assertEquals(3_000_000L, stream.bitrate)
        stream.reset()
        assertEquals(0L, stream.bitrate)
    }

    @Test
    fun formatsBitrates() {
        assertEquals("8.5 Mb/s", formatBitrate(8_500_000, Locale.US))
        assertEquals("12 Mb/s", formatBitrate(12_300_000, Locale.US))
        assertEquals("850 kb/s", formatBitrate(850_000, Locale.US))
    }
}
