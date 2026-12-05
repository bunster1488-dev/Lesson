package app.lesson.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
