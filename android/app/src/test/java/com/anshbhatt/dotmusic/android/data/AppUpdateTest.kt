package com.anshbhatt.dotmusic.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    @Test
    fun compareVersions_ordersNumericallyAndIgnoresSuffix() {
        assertTrue(AppUpdate.compareVersions("0.1.10", "0.1.9") > 0)
        assertEquals(0, AppUpdate.compareVersions("0.2", "0.2.0"))
        assertEquals(0, AppUpdate.compareVersions("0.2.0-beta", "0.2.0"))
        assertTrue(AppUpdate.compareVersions("0.1.1", "0.1.2") < 0)
    }

    @Test
    fun isNewer_checksStrictGreaterThan() {
        assertTrue(AppUpdate.isNewer("0.1.2", "0.1.1"))
        assertFalse(AppUpdate.isNewer("0.1.1", "0.1.1"))
    }

    @Test
    fun pickLatest_filtersAndSelectsHighestVersion() {
        val json = """
            [
              {
                "tag_name": "v1.8.3",
                "draft": false,
                "prerelease": false,
                "html_url": "https://x/desktop",
                "body": "Desktop",
                "assets": []
              },
              {
                "tag_name": "android-v0.9.0",
                "draft": true,
                "prerelease": true,
                "html_url": "https://x/draft",
                "body": "Draft",
                "assets": []
              },
              {
                "tag_name": "android-v0.1.2",
                "draft": false,
                "prerelease": true,
                "html_url": "https://x/r2",
                "body": "Notes",
                "assets": [
                  {
                    "name": "dotmusic-0.1.2.apk",
                    "browser_download_url": "https://x/a.apk"
                  }
                ]
              },
              {
                "tag_name": "android-v0.1.10",
                "draft": false,
                "prerelease": true,
                "html_url": "https://x/r10",
                "body": "",
                "assets": []
              }
            ]
        """.trimIndent()

        val release = AppUpdate.pickLatest(json)
        assertNotNull(release)
        assertEquals("0.1.10", release!!.version)
        assertNull(release.apkUrl)
        assertEquals("https://x/r10", release.pageUrl)
    }

    @Test
    fun pickLatest_handlesEmptyAndInvalidJson() {
        assertNull(AppUpdate.pickLatest("[]"))
        assertNull(AppUpdate.pickLatest("nope"))
    }
}
