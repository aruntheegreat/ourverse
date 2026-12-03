package com.lovenote.app.vibe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedYoutubeTrackTest {
    private val id = "abc-DEF_123"
    private val track = "https://music.youtube.com/watch?v=$id"

    @Test fun preservesTrackWhenSharedWithTitleAndPlaylist() {
        assertEquals(track, sharedYoutubeTrack("Song by Artist\n$track&list=album&si=token"))
        assertEquals(track, sharedYoutubeTrack("https://youtu.be/$id?si=token"))
    }

    @Test fun rejectsUnplayableAndUnrelatedLinks() {
        listOf("https://music.youtube.com/playlist?list=album", "https://example.com/watch?v=$id",
            "https://music.youtube.com@example.com/watch?v=$id", "https://youtu.be/short").forEach {
            assertNull(sharedYoutubeTrack(it))
        }
    }
}
