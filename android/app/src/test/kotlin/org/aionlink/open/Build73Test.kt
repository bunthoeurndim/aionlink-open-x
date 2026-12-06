package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for build 73 (pure functions only — the Android halves are
 * wired to these and compile-verified; the car test proves them end to
 * end). One item: local music drops recordings and voice chats by path
 * (Samsung flags them IS_MUSIC=1, so the old filter let them in).
 */
class Build73Test {

    // -- Local music: path exclusion ----------------------------------------

    private fun row(
        id: Long = 1L,
        title: String? = "Midnight City",
        artist: String? = "M83",
        album: String? = "Hurry Up, We're Dreaming",
        albumId: Long = 7L,
        duration: Long = 243_000L,
        path: String? = "/storage/emulated/0/Music/M83/Midnight City.mp3",
    ): Map<String, Any?> = mapOf(
        "id" to id, "title" to title, "artist" to artist,
        "album" to album, "albumId" to albumId, "duration" to duration,
        "path" to path,
    )

    @Test
    fun whatsAppVoiceNoteIsExcluded() {
        assertTrue(isExcludedLocalAudioPath(
            "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/20261206/PTT-20261206-WA0001.opus"))
    }

    @Test
    fun whatsAppAudioIsExcluded() {
        assertTrue(isExcludedLocalAudioPath(
            "/storage/emulated/0/WhatsApp/Media/WhatsApp Audio/AUD-20261206-WA0002.mp3"))
    }

    @Test
    fun recordingsFolderIsExcluded() {
        assertTrue(isExcludedLocalAudioPath(
            "/storage/emulated/0/Recordings/Voice Recorder/2026-12-06.m4a"))
    }

    @Test
    fun voiceRecorderAndCallRecordingAreExcluded() {
        assertTrue(isExcludedLocalAudioPath("/storage/emulated/0/Samsung Voice Recorder/Call recording_2026.m4a"))
        assertTrue(isExcludedLocalAudioPath("/storage/emulated/0/Call Recordings/0123456789.amr"))
    }

    @Test
    fun realMusicPathIsKept() {
        assertFalse(isExcludedLocalAudioPath("/storage/emulated/0/Music/M83/Midnight City.mp3"))
        assertFalse(isExcludedLocalAudioPath("/storage/emulated/0/Download/song.flac"))
        assertFalse(isExcludedLocalAudioPath(""))
    }

    @Test
    fun exclusionIsCaseInsensitive() {
        assertTrue(isExcludedLocalAudioPath("/storage/emulated/0/WHATSAPP/Media/voice.MP3"))
    }

    @Test
    fun localTrackFromRowDropsExcludedPath() {
        val track = localTrackFromRow(row(
            path = "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/20261206/PTT-1.opus"))
        assertNull(track)
    }

    @Test
    fun localTrackFromRowKeepsMusicPath() {
        val track = localTrackFromRow(row())
        assertEquals(1L, track?.id)
        assertEquals("Midnight City", track?.title)
    }

    @Test
    fun localTrackFromRowKeepsRowWithoutPath() {
        val track = localTrackFromRow(row(path = null))
        assertEquals(1L, track?.id)
    }
}
