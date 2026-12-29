package io.github.bazzz01010101.unforget

import org.junit.Assert.*
import org.junit.Test

class VoiceWaveTest {
    @Test fun meterHandlesQuietSpeechAndDoesNotModifyAudio() {
        val meter = SpeechLevel()
        val silence = FloatArray(1600)
        assertEquals(0f, meter.measure(silence), 0f)
        val quiet = FloatArray(1600) { if (it % 2 == 0) 0.002f else -0.002f }
        val original = quiet.copyOf()
        assertTrue(meter.measure(quiet) > 0.4f)
        assertArrayEquals(original, quiet, 0f)
        assertEquals(1f, meter.measure(FloatArray(1600) { 0.95f }), 0.001f)
        val afterPeak = meter.measure(quiet)
        repeat(40) { meter.measure(silence) }
        assertTrue(meter.measure(quiet) > afterPeak)
    }

    @Test fun pulseTravelsOutwardThenSettlesEvenIfCaptureStops() {
        val h = WaveHistory()
        assertEquals(0f, h.height(1000, 0), 0f)
        h.push(1000, 1f)
        assertTrue(h.height(1040, 0) in 0.1f..0.9f)
        assertEquals(0f, h.height(1040, 1), 0f)
        assertEquals(1f, h.height(1090, 0), 0.001f)
        h.push(1100, 0f)
        assertEquals(0.79f, h.height(1140, 1), 0.001f)
        assertEquals(0.37f, h.height(1240, 3), 0.001f)
        for (i in 0..3) assertEquals(0f, h.height(1450, i), 0f)
    }
}
