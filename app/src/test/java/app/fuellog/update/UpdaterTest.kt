package app.fuellog.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun newerVersions() {
        assertTrue(Updater.newer("1.4.1", "1.4.0"))
        assertTrue(Updater.newer("1.10.0", "1.9.2"))
        assertTrue(Updater.newer("2.0", "1.9.9"))
        assertTrue(Updater.newer("1.4.0.1", "1.4.0"))
        assertFalse(Updater.newer("1.4.0", "1.4.0"))
        assertFalse(Updater.newer("1.3.0", "1.4.0"))
        assertFalse(Updater.newer("1.4.0", "1.4.0-beta"))
    }

    private val body = "**What's new**\\r\\n\\r\\n- **A new home screen.** Tiles.\\r\\n- **Fixed:** see the [issue](https://github.com/x/y/issues/1) and `Settings`.\\r\\n\\r\\nSHA-256: `abc`"
    private fun json(tag: String, asset: String) = """
        {"tag_name":"$tag","name":"Fuel Log","body":"$body",
         "assets":[{"name":"FuelLog-1.4.0.aab","size":5,"browser_download_url":"https://x/aab"},
                   {"name":"$asset","size":2581177,"browser_download_url":"https://x/apk"}]}
    """

    @Test fun readsGitHubRelease() {
        val r = Updater.parse(json("v1.4.1", "FuelLog-1.4.1.apk"))!!
        assertEquals("1.4.1", r.version)
        assertEquals("https://x/apk", r.apkUrl)
        assertEquals(2581177L, r.size)
        assertEquals(listOf("A new home screen. Tiles.", "Fixed: see the issue and Settings."), r.notes)
    }

    @Test fun noFileNoUpdate() {
        assertNull(Updater.parse(json("v1.4.1", "FuelLog-1.4.0.apk")))
    }
}
