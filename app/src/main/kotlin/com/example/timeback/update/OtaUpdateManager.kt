package com.example.timeback.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.timeback.data.AppPreferences
import com.example.timeback.domain.VersionComparator
import com.example.timeback.notifications.TimebackNotifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class GitHubAsset(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long = 0L,
)

@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    val name: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAsset> = emptyList(),
)

sealed interface OtaUpdateState {
    data object Idle : OtaUpdateState
    data object Checking : OtaUpdateState
    data class UpToDate(val currentVersion: String) : OtaUpdateState
    data class UpdateAvailable(
        val version: String,
        val releaseNotes: String,
        val downloadUrl: String,
        val sizeBytes: Long,
    ) : OtaUpdateState

    data class Downloading(val version: String, val progressPercent: Int) : OtaUpdateState
    data class ReadyToInstall(
        val version: String,
        val apkPath: String,
        val releaseNotes: String = "",
    ) : OtaUpdateState

    data class Error(val message: String) : OtaUpdateState
}

class OtaUpdateManager(
    private val context: Context,
    private val preferences: AppPreferences,
) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow<OtaUpdateState>(initialReadyStateOrIdle())
    val state: StateFlow<OtaUpdateState> = _state.asStateFlow()

    private fun initialReadyStateOrIdle(): OtaUpdateState {
        val settings = preferences.current()
        val version = settings.otaDownloadedVersion
        val path = settings.otaDownloadedApkPath
        val current = currentAppVersionName()
        if (!version.isNullOrBlank() && !path.isNullOrBlank() && File(path).exists()) {
            return if (VersionComparator.isNewer(version, current)) {
                OtaUpdateState.ReadyToInstall(version = version, apkPath = path)
            } else {
                // Already installed this or newer version; clean up stale APK
                runCatching { File(path).delete() }
                OtaUpdateState.Idle
            }
        }
        return OtaUpdateState.Idle
    }

    fun currentAppVersionName(): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(
                    appContext.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            }
            info.versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
    }

    fun normalizeRepoSlug(rawInput: String): String? {
        val cleaned = rawInput.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removeSuffix(".git")
            .trim('/')
        val parts = cleaned.split('/')
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            "${parts[0]}/${parts[1]}"
        } else null
    }

    /**
     * Checks GitHub Releases for a newer APK. If [autoDownloadIfAvailable] is true,
     * immediately downloads the APK locally and notifies the user when ready to install.
     */
    suspend fun checkForUpdates(
        autoDownloadIfAvailable: Boolean = preferences.current().otaAutoDownloadEnabled,
        notifyIfDownloaded: Boolean = false,
    ): OtaUpdateState = withContext(Dispatchers.IO) {
        val repoSlug = normalizeRepoSlug(preferences.current().otaRepoSlug)
        if (repoSlug == null) {
            val err = OtaUpdateState.Error("Invalid GitHub repository format. Use owner/repo.")
            _state.value = err
            return@withContext err
        }

        _state.value = OtaUpdateState.Checking
        val currentVersion = currentAppVersionName()

        val release = try {
            fetchLatestRelease(repoSlug)
        } catch (e: NoReleaseException) {
            val upToDate = OtaUpdateState.Error("No published GitHub releases found on $repoSlug yet.")
            preferences.update { putLong(AppPreferences.KEY_OTA_LAST_CHECKED_MS, System.currentTimeMillis()) }
            _state.value = upToDate
            return@withContext upToDate
        } catch (e: Exception) {
            val err = OtaUpdateState.Error("Update check failed: ${e.message ?: "network error"}")
            _state.value = err
            return@withContext err
        }

        preferences.update { putLong(AppPreferences.KEY_OTA_LAST_CHECKED_MS, System.currentTimeMillis()) }

        val candidateVersion = VersionComparator.normalize(release.tagName)
        if (!VersionComparator.isNewer(candidateVersion, currentVersion)) {
            val upToDate = OtaUpdateState.UpToDate(currentVersion)
            _state.value = upToDate
            return@withContext upToDate
        }

        val apkAsset = release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
        if (apkAsset == null) {
            val err = OtaUpdateState.Error("Release ${release.tagName} has no APK asset attached.")
            _state.value = err
            return@withContext err
        }

        // Reuse already-downloaded APK if identical version exists on disk
        val existingPath = preferences.current().otaDownloadedApkPath
        val existingVer = preferences.current().otaDownloadedVersion
        if (existingVer == candidateVersion && existingPath != null && File(existingPath).exists()) {
            val ready = OtaUpdateState.ReadyToInstall(
                version = candidateVersion,
                apkPath = existingPath,
                releaseNotes = release.body,
            )
            _state.value = ready
            return@withContext ready
        }

        val available = OtaUpdateState.UpdateAvailable(
            version = candidateVersion,
            releaseNotes = release.body,
            downloadUrl = apkAsset.browserDownloadUrl,
            sizeBytes = apkAsset.size,
        )
        _state.value = available

        if (autoDownloadIfAvailable) {
            return@withContext downloadUpdate(
                version = candidateVersion,
                downloadUrl = apkAsset.browserDownloadUrl,
                expectedSize = apkAsset.size,
                releaseNotes = release.body,
                notifyOnComplete = notifyIfDownloaded,
            )
        }

        available
    }

    suspend fun downloadUpdate(
        version: String,
        downloadUrl: String,
        expectedSize: Long = 0L,
        releaseNotes: String = "",
        notifyOnComplete: Boolean = false,
    ): OtaUpdateState = withContext(Dispatchers.IO) {
        val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        // Clean older APKs
        updatesDir.listFiles()?.forEach { file ->
            if (file.name != "Timeback-$version.apk") {
                file.delete()
            }
        }
        val partFile = File(updatesDir, "Timeback-$version.apk.part")
        val targetFile = File(updatesDir, "Timeback-$version.apk")
        _state.value = OtaUpdateState.Downloading(version, 0)

        try {
            val conn = openFollowingRedirects(downloadUrl)
            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: expectedSize
            var downloaded = 0L
            var lastReportedPct = -1

            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                _state.value = OtaUpdateState.Downloading(version, pct)
                            }
                        }
                    }
                }
            }
            conn.disconnect()

            if (!partFile.exists() || partFile.length() == 0L) {
                partFile.delete()
                val err = OtaUpdateState.Error("Downloaded APK was empty.")
                _state.value = err
                return@withContext err
            }
            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            preferences.update {
                putString(AppPreferences.KEY_OTA_DOWNLOADED_VERSION, version)
                putString(AppPreferences.KEY_OTA_DOWNLOADED_APK_PATH, targetFile.absolutePath)
            }

            val ready = OtaUpdateState.ReadyToInstall(
                version = version,
                apkPath = targetFile.absolutePath,
                releaseNotes = releaseNotes,
            )
            _state.value = ready
            if (notifyOnComplete) {
                TimebackNotifications.sendOtaUpdateReady(appContext, version)
            }
            ready
        } catch (e: Exception) {
            partFile.delete()
            val err = OtaUpdateState.Error("Download failed: ${e.message ?: "network error"}")
            _state.value = err
            err
        }
    }

    fun canInstallPackages(): Boolean {
        return appContext.packageManager.canRequestPackageInstalls()
    }

    fun buildUnknownSourcesPermissionIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildInstallApkIntent(apkPath: String): Intent? {
        val file = File(apkPath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun clearCachedUpdates() {
        val dir = File(appContext.cacheDir, "updates")
        if (dir.exists()) dir.deleteRecursively()
        preferences.update {
            remove(AppPreferences.KEY_OTA_DOWNLOADED_VERSION)
            remove(AppPreferences.KEY_OTA_DOWNLOADED_APK_PATH)
        }
        _state.value = OtaUpdateState.Idle
    }

    private fun fetchLatestRelease(repoSlug: String): GitHubRelease {
        val url = URL("https://api.github.com/repos/$repoSlug/releases/latest")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Timeback-Android/${currentAppVersionName()}")
        }
        return try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                throw NoReleaseException()
            }
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            json.decodeFromString<GitHubRelease>(body)
        } finally {
            conn.disconnect()
        }
    }

    private fun openFollowingRedirects(urlStr: String): HttpURLConnection {
        var currentUrl = urlStr
        repeat(5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Timeback-Android/${currentAppVersionName()}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("Redirect missing location")
                currentUrl = location
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("HTTP $code")
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private class NoReleaseException : Exception()

    companion object {
        @Volatile
        private var INSTANCE: OtaUpdateManager? = null

        fun getInstance(context: Context): OtaUpdateManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: OtaUpdateManager(
                    context = context.applicationContext,
                    preferences = AppPreferences.getInstance(context.applicationContext),
                ).also { INSTANCE = it }
            }
        }
    }
}
