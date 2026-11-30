package com.sonify.player.audio

import com.sonify.player.data.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSourceQualityTest {

    private fun track(
        path: String = "/music/test.flac",
        format: String = "FLAC",
        sampleRate: Int = 44_100,
        bitDepth: Int = 16,
        bitrateKbps: Int = 861,
        channels: Int = 2,
        fileSize: Long = 0L,
        durationMs: Long = 0L,
    ) = TrackEntity(
        path = path,
        title = "Test",
        artist = "Artist",
        album = "Album",
        format = format,
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        bitrateKbps = bitrateKbps,
        channels = channels,
        fileSize = fileSize,
        durationMs = durationMs,
    )

    @Test
    fun `cd quality flac resolves as lossless compressed`() {
        val spec = AudioSourceQualityResolver.resolve(track())
        assertEquals("FLAC", spec.codecName)
        assertEquals(AudioCompressionType.LOSSLESS_COMPRESSED, spec.compressionType)
        assertEquals(AudioQualityTier.CD_LOSSLESS, spec.qualityTier)
        assertEquals("44.1 kHz", spec.formattedSampleRate())
        assertEquals("16-bit", spec.formattedBitDepth())
        assertEquals("861 kbps", spec.formattedBitrate())
        assertFalse(spec.isLossy)
    }

    @Test
    fun `hi-res flac 96k 24bit resolves as hi-res lossless`() {
        val spec = AudioSourceQualityResolver.resolve(
            track(format = "FLAC", sampleRate = 96_000, bitDepth = 24, bitrateKbps = 2945)
        )
        assertEquals("FLAC", spec.codecName)
        assertEquals(AudioCompressionType.LOSSLESS_COMPRESSED, spec.compressionType)
        assertEquals(AudioQualityTier.HI_RES_LOSSLESS, spec.qualityTier)
        assertEquals("96 kHz", spec.formattedSampleRate())
        assertEquals("24-bit", spec.formattedBitDepth())
        assertEquals("2,945 kbps", spec.formattedBitrate())
    }

    @Test
    fun `wav resolves as uncompressed pcm`() {
        val spec = AudioSourceQualityResolver.resolve(
            track(format = "WAV", sampleRate = 44_100, bitDepth = 16, bitrateKbps = 1411)
        )
        assertEquals("WAV (PCM)", spec.codecName)
        assertEquals(AudioCompressionType.UNCOMPRESSED_PCM, spec.compressionType)
        assertEquals(AudioQualityTier.CD_LOSSLESS, spec.qualityTier)
        assertEquals("1,411 kbps", spec.formattedBitrate())
    }

    @Test
    fun `m4a distinguishes alac lossless vs aac lossy via live exoplayer mime`() {
        val m4aTrack = track(path = "/music/song.m4a", format = "M4A", sampleRate = 48_000, bitDepth = 0, bitrateKbps = 920)

        val alacLive = LiveAudioSourceInfo(
            mediaId = "/music/song.m4a",
            sampleRate = 48_000,
            bitDepth = 24,
            sampleMimeType = "audio/alac",
            containerMimeType = "audio/mp4",
        )
        val alacSpec = AudioSourceQualityResolver.resolve(m4aTrack, alacLive)
        assertEquals("ALAC", alacSpec.codecName)
        assertEquals(AudioCompressionType.LOSSLESS_COMPRESSED, alacSpec.compressionType)
        assertEquals(AudioQualityTier.HI_RES_LOSSLESS, alacSpec.qualityTier)
        assertEquals("24-bit", alacSpec.formattedBitDepth())

        val aacLive = LiveAudioSourceInfo(
            mediaId = "/music/song.m4a",
            sampleRate = 48_000,
            bitDepth = 16,
            bitrateKbps = 256,
            sampleMimeType = "audio/mp4a-latm",
            containerMimeType = "audio/mp4",
        )
        val aacSpec = AudioSourceQualityResolver.resolve(m4aTrack.copy(bitrateKbps = 256), aacLive)
        assertEquals("AAC (M4A)", aacSpec.codecName)
        assertEquals(AudioCompressionType.LOSSY_COMPRESSED, aacSpec.compressionType)
        assertEquals(AudioQualityTier.LOSSY, aacSpec.qualityTier)
        assertTrue(aacSpec.isLossy)
        assertEquals("", aacSpec.formattedBitDepth())
    }

    @Test
    fun `mp3 lossy hides fixed bit depth and formats bitrate`() {
        val spec = AudioSourceQualityResolver.resolve(
            track(format = "MP3", sampleRate = 44_100, bitDepth = 16, bitrateKbps = 320)
        )
        assertEquals("MP3", spec.codecName)
        assertEquals(AudioCompressionType.LOSSY_COMPRESSED, spec.compressionType)
        assertEquals(AudioQualityTier.LOSSY, spec.qualityTier)
        assertEquals(0, spec.bitDepth)
        assertEquals("", spec.formattedBitDepth())
        assertEquals("320 kbps", spec.formattedBitrate())
    }

    @Test
    fun `missing bitrate falls back to file size and duration estimate`() {
        // 30,000,000 bytes over 240,000 ms => (30_000_000 * 8) / 240_000 = 1000 kbps
        val spec = AudioSourceQualityResolver.resolve(
            track(format = "FLAC", bitrateKbps = 0, fileSize = 30_000_000L, durationMs = 240_000L)
        )
        assertEquals(1000, spec.bitrateKbps)
        assertEquals("1,000 kbps", spec.formattedBitrate())
    }

    @Test
    fun `subsonic cellular transcoded live stream overrides lossless track metadata`() {
        val remoteFlac = track(
            path = "subsonic://srv/123",
            format = "FLAC",
            sampleRate = 96_000,
            bitDepth = 24,
            bitrateKbps = 2800,
        )
        val transcodedLive = LiveAudioSourceInfo(
            mediaId = "subsonic://srv/123",
            sampleRate = 48_000,
            bitDepth = 16,
            bitrateKbps = 192,
            sampleMimeType = "audio/opus",
        )
        val spec = AudioSourceQualityResolver.resolve(remoteFlac, transcodedLive)
        assertEquals("Opus", spec.codecName)
        assertEquals(AudioCompressionType.LOSSY_COMPRESSED, spec.compressionType)
        assertEquals(AudioQualityTier.LOSSY, spec.qualityTier)
        assertEquals("48 kHz", spec.formattedSampleRate())
        assertEquals("192 kbps", spec.formattedBitrate())
        assertTrue(spec.isLossy)
    }

    @Test
    fun `mismatched live mediaId is ignored`() {
        val t = track(path = "/music/a.flac", sampleRate = 44_100, bitDepth = 16, bitrateKbps = 800)
        val staleLive = LiveAudioSourceInfo(
            mediaId = "/music/other.mp3",
            sampleRate = 48_000,
            bitrateKbps = 128,
            sampleMimeType = "audio/mpeg",
        )
        val spec = AudioSourceQualityResolver.resolve(t, staleLive)
        assertEquals("FLAC", spec.codecName)
        assertEquals(AudioCompressionType.LOSSLESS_COMPRESSED, spec.compressionType)
        assertEquals("44.1 kHz", spec.formattedSampleRate())
    }
}
