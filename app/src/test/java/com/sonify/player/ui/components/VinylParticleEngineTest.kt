package com.sonify.player.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VinylParticleEngineTest {

    @Test
    fun generatesDeterministicParticleCountsAndBounds() {
        val p1 = VinylParticleField.generate(ParticleLayoutMode.PORTRAIT_LYRICS)
        val p2 = VinylParticleField.generate(ParticleLayoutMode.PORTRAIT_LYRICS)
        val land = VinylParticleField.generate(ParticleLayoutMode.LANDSCAPE_VINYL)

        assertEquals(VinylParticleField.PORTRAIT_COUNT, p1.size)
        assertEquals(p1, p2)
        assertEquals(VinylParticleField.LANDSCAPE_COUNT, land.size)

        listOf(0f, 1.5f, 12.3f, 240.9f, 3599.5f).forEach { t ->
            p1.forEach { pt ->
                val s = VinylParticleField.sample(pt, t, ParticleLayoutMode.PORTRAIT_LYRICS)
                assertTrue(s.x in 0f..1f)
                assertTrue(s.y in 0f..1f)
                assertTrue(s.alpha in 0f..0.42f)
            }
            land.forEach { pt ->
                val s = VinylParticleField.sample(pt, t, ParticleLayoutMode.LANDSCAPE_VINYL)
                assertTrue(s.x in 0f..1f)
                assertTrue(s.y in 0f..1f)
                assertTrue(s.alpha in 0f..0.42f)
            }
        }
    }

    @Test
    fun portraitAttenuatesCenterLyricReadingCorridor() {
        val centerAtten = VinylParticleField.spatialAttenuation(0.50f, 0.50f, ParticleLayoutMode.PORTRAIT_LYRICS)
        val edgeAtten = VinylParticleField.spatialAttenuation(0.06f, 0.12f, ParticleLayoutMode.PORTRAIT_LYRICS)
        assertTrue("Expected center attenuation ($centerAtten) < 0.25", centerAtten < 0.25f)
        assertTrue("Expected edge attenuation ($edgeAtten) > 0.85", edgeAtten > 0.85f)
    }

    @Test
    fun landscapeAttenuatesLeftLyricsColumnAndHighlightsVinylRim() {
        val leftLyricsAtten = VinylParticleField.spatialAttenuation(0.22f, 0.50f, ParticleLayoutMode.LANDSCAPE_VINYL)
        val vinylRimAtten = VinylParticleField.spatialAttenuation(0.62f, 0.50f, ParticleLayoutMode.LANDSCAPE_VINYL)
        assertTrue("Left lyric zone ($leftLyricsAtten) should be strongly attenuated", leftLyricsAtten < 0.10f)
        assertTrue("Vinyl rim zone ($vinylRimAtten) should be luminous", vinylRimAtten > 0.90f)
    }

    @Test
    fun pausedTimeProducesIdenticalSamples() {
        val particles = VinylParticleField.generate(ParticleLayoutMode.LANDSCAPE_VINYL)
        val s1 = particles.map { VinylParticleField.sample(it, 8.25f, ParticleLayoutMode.LANDSCAPE_VINYL) }
        val s2 = particles.map { VinylParticleField.sample(it, 8.25f, ParticleLayoutMode.LANDSCAPE_VINYL) }
        assertEquals(s1, s2)
    }
}
