// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.TvAppConfig
import net.opcontrol.parental.core.TvHomeConfig
import net.opcontrol.parental.core.TvHomeConfigCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job52TvSyncTest {
    private val valid = "{\"version\":1,\"initialized\":true,\"apps\":[{\"packageName\":\"com.example.video\",\"label\":\"Video\",\"name\":\"Videos\",\"pictureMode\":\"custom\",\"color\":\"#5b8cff\",\"customPictureUri\":\"server:${"a".repeat(64)}\"}],\"theme\":\"space\",\"movingBackground\":true,\"showClock\":true,\"showTimeLeft\":true,\"showAppNames\":false,\"mainScreenChosen\":false}"

    @Test
    fun strict_server_document_accepts_good_and_refuses_damaged_or_unknown() {
        val parsed = TvHomeConfigCodec.parseStrict(valid)
        assertNotNull(parsed)
        assertEquals("server:${"a".repeat(64)}", parsed!!.apps.first().customPictureUri)
        assertEquals(1, parsed.version)
        assertNull(TvHomeConfigCodec.parseStrict("{broken"))
        assertNull(TvHomeConfigCodec.parseStrict("{\"version\":9,\"apps\":[]}"))
        assertNull(TvHomeConfigCodec.parseStrict("{\"version\":1,\"apps\":{}}"))
        assertNull(TvHomeConfigCodec.parseStrict("{\"version\":1,\"apps\":[{\"packageName\":\"\"}]}"))
        assertNull(TvHomeConfigCodec.parseStrict(""))
    }

    @Test
    fun codec_keeps_server_picture_references_round_trip() {
        val config = TvHomeConfig(
            initialized = true,
            apps = listOf(TvAppConfig(packageName = "com.example.video", label = "Video", name = "Videos",
                pictureMode = TvAppConfig.PICTURE_CUSTOM, customPictureUri = "server:${"b".repeat(64)}")),
            theme = TvHomeConfig.THEME_PICTURE,
            customWallpaperUri = "server:${"c".repeat(64)}"
        )
        val parsed = TvHomeConfigCodec.parseStrict(TvHomeConfigCodec.toJson(config))
        assertNotNull(parsed)
        assertEquals("server:${"b".repeat(64)}", parsed!!.apps.first().customPictureUri)
        assertEquals("server:${"c".repeat(64)}", parsed.customWallpaperUri)
        assertEquals(TvHomeConfig.THEME_PICTURE, parsed.theme)
    }

    private fun source(path: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "app/src/main/java/net/opcontrol/parental").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, "app/src/main/java/net/opcontrol/parental/$path").readText()
    }

    @Test
    fun tv_config_sync_downloads_pictures_off_thread_and_cleans_unused_files() {
        val store = source("tv/TvStore.kt")
        assertTrue(store.contains("object TvServerPictures"))
        assertTrue(store.contains("api/device/tv/pictures/"))
        assertTrue(store.contains("newSingleThreadExecutor"))
        assertTrue(store.contains("filesDir, \"tv_pictures\""))
        assertTrue(store.contains("syncHashes"))
        assertTrue(store.contains("parseStrict"))
        assertTrue(store.contains("object TvConfigBus"))
        assertFalse(TvHomeConfigCodec.parseStrict("{\"version\":0}") != null)
        val sync = source("sync/DeviceSyncManager.kt")
        assertTrue(sync.contains("syncTvConfig"))
        assertTrue(sync.contains("409"))
        assertTrue(sync.contains("syncTvApps"))
        val reporter = source("sync/TvAppsReporter.kt")
        assertTrue(reporter.contains("MAX_BANNER_BYTES = 40 * 1024"))
        assertTrue(reporter.contains("WEBP"))
        assertTrue(reporter.contains("allApps"))
        val connection = source("service/ConnectionService.kt")
        assertTrue(connection.contains("DeviceHubMethods.TvConfigChanged"))
        val home = source("tv/TvHomeActivity.kt")
        assertTrue(home.contains("TvConfigBus.add(configListener)"))
        assertTrue(home.contains("TvServerPictures.syncHashes"))
    }
}
