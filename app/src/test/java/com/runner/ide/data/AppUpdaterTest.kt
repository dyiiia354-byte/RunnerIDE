package com.runner.ide.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppUpdaterTest {

    @Test
    fun `isNewerVersion compares semver and prerelease tags`() {
        assertTrue(AppUpdater.isNewerVersion("v1.2.0", "1.1.9"))
        assertTrue(AppUpdater.isNewerVersion("1.2.1", "1.2.0"))
        assertTrue(AppUpdater.isNewerVersion("1.2.0", "1.2.0-beta.1"))
        assertFalse(AppUpdater.isNewerVersion("1.2.0-beta.1", "1.2.0"))
        assertFalse(AppUpdater.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(AppUpdater.isNewerVersion("1.0.9", "1.1.0"))
    }

    @Test
    fun `parseSha256Text extracts hash from sha256sum and bare hex`() {
        val hash = "a".repeat(64)
        val sumFile = "$hash  RunnerIDE-v1.2.0.apk\n"
        assertEquals(hash, AppUpdater.parseSha256Text(sumFile, "RunnerIDE-v1.2.0.apk"))
        assertEquals(hash, AppUpdater.parseSha256Text(hash.uppercase()))
        assertNull(AppUpdater.parseSha256Text("not-a-hash"))
    }

    @Test
    fun `computeFileSha256 matches known empty file digest`() {
        val tmp = File.createTempFile("runner_updater_test", ".bin")
        try {
            assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                AppUpdater.computeFileSha256(tmp)
            )
        } finally {
            tmp.delete()
        }
    }
}
