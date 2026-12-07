package app.lesson.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GitHubUpdatesTest {
    @Test fun numericVersionOrder() {
        assertTrue(compareReleaseVersions("8.100", "8.89") > 0)
        assertTrue(compareReleaseVersions("8.9", "8.89") < 0)
        assertEquals(0, compareReleaseVersions("8.89.0", "8.89"))
    }

    @Test fun prereleaseAvailableWithExactAssetForDevice() {
        val releases = readLessonReleases(feed(), listOf("armeabi-v7a", "arm64-v8a"))
        assertEquals(listOf("8.90"), releases.map { it.version })
        assertEquals("Notes", releases.single().notes)
        assertNotNull(releases.single().apk)
        assertNull(readLessonReleases(feed(), listOf("x86_64")).single().apk)
    }

    @Test fun rejectOffRepositoryAssetAndMissingDigest() {
        val abis = listOf("arm64-v8a")
        assertNull(readLessonReleases(feed(host = "example.org"), abis).single().apk)
        assertNull(readLessonReleases(feed(digest = ""), abis).single().apk)
    }

    @Test fun preservesExistingAutomaticPreferenceAndDefaultsInstallToOptIn() {
        val app = RuntimeEnvironment.getApplication()
        val store = app.getSharedPreferences("lesson-updates", Context.MODE_PRIVATE)
        store.edit().clear().putBoolean("automatic", false).putInt("check-minutes", 10).commit()
        try {
            val settings = UpdateAutomation.load(app)
            assertFalse(settings.automatic)
            assertTrue(settings.notifications)
            assertFalse(settings.autoInstall)
            assertEquals(15, settings.checkMinutes)
            assertEquals(720, UpdateSettings().checkMinutes)
        } finally {
            store.edit().clear().commit()
        }
    }

    @Test fun backgroundSelectionUsesNewestAvailableApkAndRejectsDowngrades() {
        val withApk = readLessonReleases(feed(), listOf("arm64-v8a")).single()
        val withoutApk = withApk.copy(version = "8.91", apk = null)
        assertEquals(withApk, latestInstallableRelease(listOf(withoutApk, withApk), "8.89"))
        assertNull(latestInstallableRelease(listOf(withoutApk, withApk), "8.90"))
    }

    @Test fun confirmationCallbackIsBoundToTheActiveSessionAndStaysAvailableInSettings() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = app.getSharedPreferences("lesson-updates", Context.MODE_PRIVATE)
        val version = "999999.1"
        store.edit().clear()
            .putBoolean("notifications", false)
            .putString("install-release", version)
            .putString("install-status", UpdateInstallStatus.STAGED.name)
            .putInt("install-session", 41)
            .commit()
        fun callback(session: Int, status: Int) = Intent(UpdateAutomation.installStatusAction)
            .putExtra(UpdateAutomation.versionExtra, version)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, session)
            .putExtra(PackageInstaller.EXTRA_STATUS, status)
        try {
            UpdateAutomation.receiveStatus(app, callback(42, PackageInstaller.STATUS_PENDING_USER_ACTION))
            assertEquals(UpdateInstallStatus.STAGED, UpdateAutomation.state(app).first().installState?.status)
            UpdateAutomation.receiveStatus(app, callback(41, PackageInstaller.STATUS_PENDING_USER_ACTION))
            UpdateAutomation.receiveStatus(app, callback(41, PackageInstaller.STATUS_SUCCESS))
            assertEquals(UpdateInstallState(version, UpdateInstallStatus.CONFIRMATION_REQUIRED),
                UpdateAutomation.state(app).first().installState)
        } finally {
            store.edit().clear().commit()
        }
    }

    private fun feed(host: String = "github.com", digest: String = "sha256:" + "a".repeat(64)) = """
        [
          {"tag_name":"v8.91","draft":true,"published_at":"2026-12-05T12:00:00Z"},
          {"tag_name":"v8.90","prerelease":true,"published_at":"2026-12-05T12:00:00Z","body":"Notes","assets":[
            {"name":"Lesson-8.90-arm64-v8a.apk","state":"uploaded","size":500,
             "digest":"$digest","browser_download_url":"https://$host/bunster1488-dev/Lesson/releases/download/v8.90/Lesson-8.90-arm64-v8a.apk"}
          ]},
          {"tag_name":"not-android","published_at":"2026-12-05T12:00:00Z"}
        ]
    """.trimIndent()
}
