package fr.plys.fire

import fr.plys.tv.BuildConfig
import fr.plys.tv.data.USER_AGENT
import fr.plys.tv.update.AvailableUpdate
import fr.plys.tv.update.GithubAsset
import fr.plys.tv.update.GithubRelease
import fr.plys.tv.update.RELEASE_APK
import fr.plys.tv.update.availableUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** What the Fire TV build changes in the TV app's sources. */
class FireBuildTest {
    private fun release(vararg assets: String) =
        GithubRelease("0.9.0", false, false, assets.map { GithubAsset(it, "https://example.test/$it", 1234) })

    @Test fun updatesFromTheFireApkOnly() {
        assertEquals("plys-fire.apk", RELEASE_APK)
        assertEquals(AvailableUpdate("0.9.0", "https://example.test/plys-fire.apk", 1234),
            availableUpdate(release("plys-tv.apk", "plys-fire.apk", "plys-mobile.apk"), "0.8.0"))
        assertNull(availableUpdate(release("plys-tv.apk", "plys-mobile.apk"), "0.8.0"))
    }

    @Test fun watchNextIsOff() {
        assertFalse(BuildConfig.WATCH_NEXT)
    }

    @Test fun namesItselfToTheServer() {
        assertEquals("Plys-Fire/${BuildConfig.VERSION_NAME}", USER_AGENT)
    }

    @Test fun hasItsOwnApplicationId() {
        assertEquals("fr.plys.fire", BuildConfig.APPLICATION_ID.removeSuffix(".debug"))
    }
}
