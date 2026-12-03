package com.lovenote.app.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    private val url = "https://github.com/Arun125arun/ourverse/releases/download/v0.57/OurVerse-v0.57.apk"

    @Test
    fun acceptsTheTaggedAsset() {
        val update = UpdateChecker.parseRelease(57, "0.57", url)
        assertEquals(UpdateChecker.UpdateInfo(57, "0.57", url), update)
    }

    @Test
    fun rejectsMismatchedVersionsAndUntrustedDownloads() {
        assertNull(UpdateChecker.parseRelease(0, "0.57", url))
        assertNull(UpdateChecker.parseRelease(58, "0.58", url))
        assertNull(UpdateChecker.parseRelease(57, "0.57", url.replace("https:", "http:")))
        assertNull(UpdateChecker.parseRelease(57, "0.57", url.replace("github.com", "github.com.example.com")))
        assertNull(UpdateChecker.parseRelease(57, "0.57", url.replace("/ourverse/", "/other/")))
        assertNull(UpdateChecker.parseRelease(57, "0.57", url.replace("download/v0.57", "latest/download")))
        assertNull(UpdateChecker.parseRelease(57, "0.57", "$url?redirect=https://example.com"))
    }

    @Test
    fun showsReleaseNotesAfterAnUpgradeUntilTheVersionIsSeen() {
        assertTrue(isNewVersion(lastSeen = 56, installed = 57, packageWasUpdated = true))
        assertTrue(isNewVersion(lastSeen = -1, installed = 57, packageWasUpdated = true))
        assertFalse(isNewVersion(lastSeen = 0, installed = 57, packageWasUpdated = false))
        assertFalse(isNewVersion(lastSeen = 57, installed = 57, packageWasUpdated = true))
        assertFalse(isNewVersion(lastSeen = 58, installed = 57, packageWasUpdated = true))
    }
}
