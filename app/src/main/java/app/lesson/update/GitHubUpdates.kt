package app.lesson.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

private const val repository = "bunster1488-dev/Lesson"
private const val releasesPath = "/$repository/releases"
private const val maxApkBytes = 200L * 1024 * 1024
private val tagPattern = Regex("""v(\d{1,6}(?:\.\d{1,6}){1,3})""")
internal fun isLessonReleaseVersion(value: String?) = value != null && tagPattern.matches("v$value")

private val sha256Pattern = Regex("[0-9a-f]{64}")

internal data class UpdateApk(val url: URI, val bytes: Long, val sha256: String)
internal data class LessonRelease(val version: String, val notes: String, val apk: UpdateApk?) {
    val page = "https://github.com$releasesPath/tag/v$version"
}

internal fun compareReleaseVersions(left: String, right: String): Int {
    val a = left.split('.')
    val b = right.split('.')
    for (index in 0 until maxOf(a.size, b.size)) {
        val order = (a.getOrNull(index)?.toIntOrNull() ?: 0)
            .compareTo(b.getOrNull(index)?.toIntOrNull() ?: 0)
        if (order != 0) return order
    }
    return 0
}

internal fun readLessonReleases(json: String, abis: List<String>): List<LessonRelease> {
    val list = JSONArray(json)
    return (0 until list.length()).mapNotNull { index ->
        val item = list.optJSONObject(index) ?: return@mapNotNull null
        if (item.optBoolean("draft") || item.optString("published_at").isBlank()) return@mapNotNull null
        val version = tagPattern.matchEntire(item.optString("tag_name"))?.groupValues?.get(1)
            ?: return@mapNotNull null
        val assets = item.optJSONArray("assets") ?: JSONArray()
        val apk = abis.firstNotNullOfOrNull { abi ->
            val filename = "Lesson-$version-$abi.apk"
            (0 until assets.length()).firstNotNullOfOrNull asset@{ assetIndex ->
                val asset = assets.optJSONObject(assetIndex) ?: return@asset null
                if (asset.optString("name") != filename || asset.optString("state") != "uploaded") return@asset null
                val expectedUrl = "https://github.com$releasesPath/download/v$version/$filename"
                if (asset.optString("browser_download_url") != expectedUrl) return@asset null
                val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:") ?: return@asset null
                val bytes = asset.optLong("size")
                if (!sha256Pattern.matches(digest) || bytes !in 1..maxApkBytes) return@asset null
                UpdateApk(URI(expectedUrl), bytes, digest)
            }
        }
        LessonRelease(version, item.optString("body").take(12000), apk)
    }
}

internal object GitHubUpdates {
    private val downloadLock = Mutex()
    suspend fun releases(): List<LessonRelease> = withContext(Dispatchers.IO) {
        val endpoint = URI("https://api.github.com/repos$releasesPath?per_page=20")
        val connection = connect(endpoint)
        try {
            check(connection.responseCode == 200)
            val json = connection.inputStream.use { input ->
                val result = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count == -1) break
                    total += count
                    check(total <= 2 * 1024 * 1024)
                    result.write(buffer, 0, count)
                }
                result.toString(Charsets.UTF_8.name())
            }
            readLessonReleases(json, Build.SUPPORTED_ABIS.toList()).also { check(it.isNotEmpty()) }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(
        context: Context,
        release: LessonRelease,
        onProgress: (Float) -> Unit
    ): File = withVerifiedApk(context, release, onProgress) { it }

    suspend fun <T> withVerifiedApk(
        context: Context,
        release: LessonRelease,
        onProgress: (Float) -> Unit = {},
        useApk: suspend (File) -> T,
    ): T = withContext(Dispatchers.IO) {
        downloadLock.withLock { useApk(verifiedDownload(context, release, onProgress)) }
    }

    private suspend fun verifiedDownload(
        context: Context,
        release: LessonRelease,
        onProgress: (Float) -> Unit,
    ): File {
        check(isLessonReleaseVersion(release.version))
        val asset = requireNotNull(release.apk)
        val directory = File(context.cacheDir, "lesson-updates")
        check(directory.isDirectory || directory.mkdirs())
        val partial = File(directory, "download.part.apk")
        val result = File(directory, "Lesson-${release.version}.apk")
        if (result.isFile) {
            try {
                verifyDigest(result, asset)
                verifyApk(context, result, release)
                onProgress(1f)
                return result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                result.delete()
            }
        }
        partial.delete()
        check(directory.usableSpace >= asset.bytes)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var lastPercent = -1
            openApk(asset.url) { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        total += count
                        check(total <= asset.bytes)
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        val percent = (total * 100 / asset.bytes).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent / 100f)
                        }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(total == asset.bytes && actual == asset.sha256)
            verifyApk(context, partial, release)
            check(partial.renameTo(result))
            return result
        } finally {
            partial.delete()
        }
    }

    private suspend fun verifyDigest(file: File, asset: UpdateApk) {
        check(file.length() == asset.bytes)
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count == -1) break
                total += count
                check(total <= asset.bytes)
                digest.update(buffer, 0, count)
            }
            check(total == asset.bytes && digest.digest().joinToString("") { "%02x".format(it) } == asset.sha256)
        }
    }

    private inline fun openApk(start: URI, consume: (InputStream) -> Unit) {
        var uri = start
        repeat(5) {
            check(uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1, 443))
            check(uri.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"))
            val connection = connect(uri)
            try {
                when (connection.responseCode) {
                    200 -> {
                        connection.inputStream.use(consume)
                        return
                    }
                    301, 302, 303, 307, 308 -> uri = uri.resolve(checkNotNull(connection.getHeaderField("Location")))
                    else -> error("APK download failed")
                }
            } finally {
                connection.disconnect()
            }
        }
        error("Too many redirects")
    }

    private fun connect(uri: URI): HttpsURLConnection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
        connectTimeout = 12000
        readTimeout = 20000
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", "Lesson-Android")
        if (uri.host == "api.github.com") setRequestProperty("Accept", "application/vnd.github+json")
    }

    @Suppress("DEPRECATION")
    private fun verifyApk(context: Context, file: File, release: LessonRelease) {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val pm = context.packageManager
        val installed = pm.getPackageInfo(context.packageName, flags)
        val incoming = checkNotNull(pm.getPackageArchiveInfo(file.absolutePath, flags))
        check(incoming.packageName == context.packageName && incoming.versionName == release.version)
        check(PackageInfoCompat.getLongVersionCode(incoming) > PackageInfoCompat.getLongVersionCode(installed))
        fun signers(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners
            else info.signatures
        val current = signers(installed)?.toSet().orEmpty()
        check(current.isNotEmpty() && signers(incoming)?.toSet() == current)
    }
}
