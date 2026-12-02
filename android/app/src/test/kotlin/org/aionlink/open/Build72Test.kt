package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for build 72 (pure functions only — the Android halves are
 * wired to these and compile-verified; the car test proves them end to
 * end). Two items:
 *  1. Local music: the MediaStore row mapping, the list/state JSON
 *     shapes, next/prev stepping through repeat + shuffle, and the
 *     permission name by SDK.
 *  2. Lite share fix: the gate still never fires for LITE, and the
 *     share notice names the mode (the button/hint hiding is Compose
 *     UI — verified by code inspection, see docs/PROGRESS.md).
 */
class Build72Test {

    // -- Local music: row mapping -------------------------------------------

    private fun row(
        id: Long = 1L,
        title: String? = "Midnight City",
        artist: String? = "M83",
        album: String? = "Hurry Up, We're Dreaming",
        albumId: Long = 7L,
        duration: Long = 243_000L,
    ): Map<String, Any?> = mapOf(
        "id" to id, "title" to title, "artist" to artist,
        "album" to album, "albumId" to albumId, "duration" to duration,
    )

    @Test
    fun localTrackFromRowKeepsARealFile() {
        val track = localTrackFromRow(row())
        assertEquals(1L, track?.id)
        assertEquals("Midnight City", track?.title)
        assertEquals("M83", track?.artist)
        assertEquals("Hurry Up, We're Dreaming", track?.album)
        assertEquals(243L, track?.durationSec)
        assertEquals("content://media/external/audio/media/1", track?.uri)
    }

    @Test
    fun localTrackFromRowDropsUnplayableRows() {
        // No title, no id, or a sub-second duration (ringtone) is not
        // a track the list may show — the list never shows a row it
        // cannot play.
        assertNull(localTrackFromRow(row(title = null)))
        assertNull(localTrackFromRow(row(title = "   ")))
        assertNull(localTrackFromRow(row(id = 0L).minus("id")))
        assertNull(localTrackFromRow(row(duration = 500L)))
        assertNull(localTrackFromRow(row(duration = 0L)))
    }

    @Test
    fun localTrackFromRowNormalisesUnknownArtist() {
        val track = localTrackFromRow(row(artist = "<unknown>", album = "<unknown>"))
        assertEquals("", track?.artist)
        assertEquals("", track?.album)
    }

    // -- Local music: JSON shapes -------------------------------------------

    @Test
    fun localTracksJsonListsOnlyRealFields() {
        val json = localTracksJson(listOf(
            LocalTrack(1, "A", "X", "", -1, 200, "content://media/external/audio/media/1"),
            LocalTrack(2, "B", "", "Alb", 3, 60, "content://media/external/audio/media/2"),
        ))
        assertTrue(json.startsWith("["))
        assertTrue(json.contains("\"title\":\"A\""))
        assertTrue(json.contains("\"durationSec\":200"))
        assertTrue(json.contains("\"id\":2"))
        // No URI in the list JSON: the page cannot play content://
        // itself, so it never sees one.
        assertFalse(json.contains("content://"))
    }

    @Test
    fun localNowPlayingJsonCarriesState() {
        val json = localNowPlayingJson(
            title = "A", artist = "X", album = "", isPlaying = true,
            positionSec = 42, durationSec = 200, hasTrack = true, index = 0,
            art = "", repeatMode = REPEAT_MODE_ALL, shuffleMode = SHUFFLE_MODE_ALL,
            upNext = listOf(1, 2), permission = "granted", error = "",
        )
        assertTrue(json.contains("\"app\":\"Local music\""))
        assertTrue(json.contains("\"isPlaying\":true"))
        assertTrue(json.contains("\"positionSec\":42"))
        assertTrue(json.contains("\"repeatMode\":2"))
        assertTrue(json.contains("\"upNext\":[1,2]"))
        assertTrue(json.contains("\"permission\":\"granted\""))
    }

    // -- Local music: next / prev -------------------------------------------

    private val size = 4

    @Test
    fun localNextStepsTheLibrary() {
        assertEquals(1, localNextIndex(0, size, REPEAT_MODE_NONE, emptyList()))
        assertEquals(3, localNextIndex(2, size, REPEAT_MODE_NONE, emptyList()))
        assertNull(localNextIndex(3, size, REPEAT_MODE_NONE, emptyList()))
    }

    @Test
    fun localNextWrapsUnderEitherRepeatMode() {
        assertEquals(0, localNextIndex(3, size, REPEAT_MODE_ALL, emptyList()))
        // Repeat one still steps on an explicit Next tap (it only
        // affects the natural end, where the player replays the track).
        assertEquals(0, localNextIndex(3, size, REPEAT_MODE_ONE, emptyList()))
    }

    @Test
    fun localPrevStepsBackwardsAndWrapsOnRepeatAll() {
        assertEquals(1, localPrevIndex(2, size, REPEAT_MODE_NONE, emptyList()))
        assertNull(localPrevIndex(0, size, REPEAT_MODE_NONE, emptyList()))
        assertEquals(3, localPrevIndex(0, size, REPEAT_MODE_ALL, emptyList()))
    }

    @Test
    fun localNextFollowsTheShuffleOrder() {
        // Shuffle order [2, 0, 3, 1]: from track 0 the next is 3, from
        // 3 the next is 1, and the last in the order wraps only on
        // repeat-all.
        val order = listOf(2, 0, 3, 1)
        assertEquals(3, localNextIndex(0, size, REPEAT_MODE_NONE, order))
        assertEquals(1, localNextIndex(3, size, REPEAT_MODE_NONE, order))
        assertNull(localNextIndex(1, size, REPEAT_MODE_NONE, order))
        assertEquals(2, localNextIndex(1, size, REPEAT_MODE_ALL, order))
        assertEquals(2, localPrevIndex(0, size, REPEAT_MODE_NONE, order))
    }

    @Test
    fun localNextIgnoresABrokenShuffleOrder() {
        // A shuffle order that is not a permutation of the list (wrong
        // size, duplicates) falls back to the library order instead of
        // stepping nowhere.
        assertEquals(1, localNextIndex(0, size, REPEAT_MODE_NONE, listOf(0, 1)))
        assertEquals(1, localNextIndex(0, size, REPEAT_MODE_NONE, listOf(0, 0, 1, 1)))
    }

    // -- Local music: permission name ---------------------------------------

    @Test
    fun localMusicPermissionNameFollowsTheSdk() {
        assertEquals(
            "android.permission.READ_MEDIA_AUDIO",
            localMusicPermissionName(33))
        assertEquals(
            "android.permission.READ_MEDIA_AUDIO",
            localMusicPermissionName(35))
        assertEquals(
            "android.permission.READ_EXTERNAL_STORAGE",
            localMusicPermissionName(32))
    }

    // -- Lite share fix ------------------------------------------------------

    @Test
    fun shareGateStillNeverFiresForLite() {
        // The gate itself is unchanged in build 72 — the fix hides the
        // button/hint and names the mode in the notice. The gate must
        // still return false for LITE in every state, so a prompt while
        // connecting can never be the gate's doing.
        assertFalse(shareGateNeeded(
            ProjectionMode.LITE, hasGrant = false, audioPermitted = true,
            gateReleased = false, declinedThisAttempt = false))
        assertFalse(shareGateNeeded(
            ProjectionMode.LITE, hasGrant = false, audioPermitted = false,
            gateReleased = false, declinedThisAttempt = false))
    }

    @Test
    fun modeDisplayNameNamesEachMode() {
        assertEquals("Mirror mode", modeDisplayName(ProjectionMode.MIRROR))
        assertEquals("Dashboard mode", modeDisplayName(ProjectionMode.DASHBOARD))
        assertEquals("Lite mode", modeDisplayName(ProjectionMode.LITE))
    }
}
