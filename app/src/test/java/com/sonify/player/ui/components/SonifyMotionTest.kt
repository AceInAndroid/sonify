package com.sonify.player.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SonifyMotionTest {

    @Test
    fun `elasticDragOffset is zero at origin and symmetric`() {
        assertEquals(0f, SonifyMotion.elasticDragOffset(0f), 1e-5f)

        val pos = SonifyMotion.elasticDragOffset(120f, maxVisualPx = 180f, resistance = 0.45f)
        val neg = SonifyMotion.elasticDragOffset(-120f, maxVisualPx = 180f, resistance = 0.45f)
        assertEquals(pos, -neg, 1e-5f)
        assertTrue(pos > 0f)
    }

    @Test
    fun `elasticDragOffset is monotonic and asymptotically bounded`() {
        var prev = 0f
        for (raw in listOf(20f, 80f, 200f, 500f, 2000f, 20_000f)) {
            val out = SonifyMotion.elasticDragOffset(raw, maxVisualPx = 180f, resistance = 0.45f)
            assertTrue("Expected monotonic increase at raw=$raw", out >= prev)
            assertTrue("Expected out < maxVisualPx at raw=$raw", out <= 180f)
            prev = out
        }
        assertTrue(prev > 170f && prev <= 180f)
    }

    @Test
    fun `collapseBackdropScale maps and clamps drag fraction cleanly`() {
        assertEquals(0.93f, SonifyMotion.collapseBackdropScale(-0.4f), 1e-5f)
        assertEquals(0.93f, SonifyMotion.collapseBackdropScale(0f), 1e-5f)
        assertEquals(0.965f, SonifyMotion.collapseBackdropScale(0.5f), 1e-5f)
        assertEquals(1.0f, SonifyMotion.collapseBackdropScale(1.0f), 1e-5f)
        assertEquals(1.0f, SonifyMotion.collapseBackdropScale(1.8f), 1e-5f)
    }

    @Test
    fun `collapseBackdropAlpha maps and clamps drag fraction cleanly`() {
        assertEquals(0.72f, SonifyMotion.collapseBackdropAlpha(-0.2f), 1e-5f)
        assertEquals(0.72f, SonifyMotion.collapseBackdropAlpha(0f), 1e-5f)
        assertEquals(0.86f, SonifyMotion.collapseBackdropAlpha(0.5f), 1e-5f)
        assertEquals(1.0f, SonifyMotion.collapseBackdropAlpha(1.0f), 1e-5f)
        assertEquals(1.0f, SonifyMotion.collapseBackdropAlpha(2.0f), 1e-5f)
    }

    @Test
    fun `landscapeEntranceMetrics staggers disc, lyrics, and utility layers monotonically`() {
        val start = SonifyMotion.landscapeEntranceMetrics(-0.1f)
        assertEquals(1f, start.discOffsetFraction, 1e-5f)
        assertEquals(0.88f, start.discScale, 1e-5f)
        assertEquals(0f, start.discAlpha, 1e-5f)
        assertEquals(-1f, start.lyricsOffsetFraction, 1e-5f)
        assertEquals(0f, start.lyricsAlpha, 1e-5f)
        assertEquals(0f, start.utilityAlpha, 1e-5f)

        val mid = SonifyMotion.landscapeEntranceMetrics(0.20f)
        assertTrue(mid.discAlpha > 0f)
        assertTrue(mid.discAlpha > mid.lyricsAlpha)
        assertEquals(0f, mid.utilityAlpha, 1e-5f)

        val end = SonifyMotion.landscapeEntranceMetrics(1.4f)
        assertEquals(0f, end.discOffsetFraction, 1e-5f)
        assertEquals(1f, end.discScale, 1e-5f)
        assertEquals(1f, end.discAlpha, 1e-5f)
        assertEquals(0f, end.lyricsOffsetFraction, 1e-5f)
        assertEquals(1f, end.lyricsAlpha, 1e-5f)
        assertEquals(1f, end.utilityAlpha, 1e-5f)
    }

    @Test
    fun `portraitReturnMetrics restores scale, rotation, and controls offset cleanly`() {
        val start = SonifyMotion.portraitReturnMetrics(0f)
        assertEquals(0.88f, start.artworkScale, 1e-5f)
        assertEquals(8f, start.artworkRotationDeg, 1e-5f)
        assertEquals(1f, start.controlsOffsetFraction, 1e-5f)
        assertEquals(0f, start.contentAlpha, 1e-5f)

        val end = SonifyMotion.portraitReturnMetrics(1f)
        assertEquals(1f, end.artworkScale, 1e-5f)
        assertEquals(0f, end.artworkRotationDeg, 1e-5f)
        assertEquals(0f, end.controlsOffsetFraction, 1e-5f)
        assertEquals(1f, end.contentAlpha, 1e-5f)
    }

    @Test
    fun `equalizerBarHeights produces 3 valid bars and freezes gracefully when paused`() {
        val pausedA = SonifyMotion.equalizerBarHeights(phaseRad = 0.2f, isPlaying = false)
        val pausedB = SonifyMotion.equalizerBarHeights(phaseRad = 2.4f, isPlaying = false)
        assertEquals(3, pausedA.size)
        assertEquals(pausedA[0], pausedB[0], 1e-5f)
        assertEquals(pausedA[1], pausedB[1], 1e-5f)
        assertEquals(pausedA[2], pausedB[2], 1e-5f)

        val playing0 = SonifyMotion.equalizerBarHeights(phaseRad = 0f, isPlaying = true)
        val playingPi2 = SonifyMotion.equalizerBarHeights(phaseRad = 1.57f, isPlaying = true)
        assertEquals(3, playing0.size)
        for (h in playing0 + playingPi2) {
            assertTrue("Height out of range: $h", h in 0.18f..1.0f)
        }
        assertTrue(abs(playing0[0] - playingPi2[0]) > 0.05f)
    }
}
