package com.offlinemaps.data.update

import android.content.Context
import com.offlinemaps.core.update.AppUpdateInfo
import com.offlinemaps.core.update.GitAutoUpdater
import com.offlinemaps.core.update.GitRepoConfig
import com.offlinemaps.core.update.SemVerComparator
import com.offlinemaps.core.update.UpdateState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Checks and downloads APK releases from GitHub Releases REST API using stdlib HttpURLConnection.
 *
 * Strictly optional: when offline or in airplane mode, emits [UpdateState.Offline] without errors.
 */
@Singleton
class GitHubReleaseUpdater @Inject constructor(
    @ApplicationContext private val context: Context
) : GitAutoUpdater {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val updatesDir: File by lazy {
        File(context.filesDir, "updates").apply { mkdirs() }
    }
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    override fun getRepoConfig(): GitRepoConfig = GitRepoConfig(
        owner = prefs.getString(KEY_OWNER, DEFAULT_OWNER).orEmpty().ifBlank { DEFAULT_OWNER },
        repo = prefs.getString(KEY_REPO, DEFAULT_REPO).orEmpty().ifBlank { DEFAULT_REPO }
    )

    override fun setRepoConfig(config: GitRepoConfig) {
        prefs.edit()
            .putString(KEY_OWNER, config.owner.trim())
            .putString(KEY_REPO, config.repo.trim())
            .apply()
    }

    override suspend fun checkForUpdate(currentVersion: String) {
        val config = getRepoConfig()
        if (!config.isValid) {
            _state.value = UpdateState.Error("Укажите корректные GitHub owner и repo")
            return
        }

        _state.value = UpdateState.Checking
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                val endpoint = "https://api.github.com/repos/${config.owner}/${config.repo}/releases/latest"
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "OfflineMaps-Android-Updater")
                }

                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    _state.value = UpdateState.Error("Релизы не найдены (404) в ${config.owner}/${config.repo}")
                    return@withContext
                }
                if (code !in 200..299) {
                    _state.value = UpdateState.Error("Ошибка GitHub API: HTTP $code")
                    return@withContext
                }

                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val release = json.decodeFromString<GitHubReleaseDto>(body)
                val apkAsset = release.assets
                    .filter { it.name.endsWith(".apk", ignoreCase = true) }
                    .let { apks ->
                        apks.firstOrNull { it.name.contains("phone", ignoreCase = true) }
                            ?: apks.firstOrNull()
                    }

                if (apkAsset == null) {
                    _state.value = UpdateState.Error("В релизе ${release.tagName} нет APK-файла")
                    return@withContext
                }

                val normalizedVersion = SemVerComparator.normalize(release.tagName)
                if (!SemVerComparator.isNewer(normalizedVersion, currentVersion)) {
                    _state.value = UpdateState.UpToDate(currentVersion)
                    return@withContext
                }

                _state.value = UpdateState.Available(
                    AppUpdateInfo(
                        tagName = release.tagName,
                        versionName = normalizedVersion,
                        releaseNotes = release.body.orEmpty().ifBlank { "Без описания изменений." },
                        apkDownloadUrl = apkAsset.browserDownloadUrl,
                        apkSizeBytes = apkAsset.size,
                        publishedAt = release.publishedAt.orEmpty()
                    )
                )
            } catch (_: UnknownHostException) {
                _state.value = UpdateState.Offline
            } catch (_: ConnectException) {
                _state.value = UpdateState.Offline
            } catch (_: SocketTimeoutException) {
                _state.value = UpdateState.Offline
            } catch (t: Throwable) {
                _state.value = UpdateState.Error(t.message ?: "Не удалось проверить обновления")
            } finally {
                connection?.disconnect()
            }
        }
    }

    override suspend fun downloadUpdate(info: AppUpdateInfo) {
        _state.value = UpdateState.Downloading(info, bytesDownloaded = 0L, totalBytes = info.apkSizeBytes)
        withContext(Dispatchers.IO) {
            val safeTag = info.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val targetFile = File(updatesDir, "offlinemaps-$safeTag.apk")
            val tmpFile = File(updatesDir, "offlinemaps-$safeTag.apk.tmp")
            var connection: HttpURLConnection? = null

            try {
                connection = (URL(info.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                    setRequestProperty("User-Agent", "OfflineMaps-Android-Updater")
                }

                val code = connection.responseCode
                if (code !in 200..299) {
                    _state.value = UpdateState.Error("Ошибка загрузки APK: HTTP $code")
                    return@withContext
                }

                val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
                var downloaded = 0L
                var lastReportMs = 0L

                connection.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 120L) {
                                _state.value = UpdateState.Downloading(info, downloaded, totalBytes)
                                lastReportMs = now
                            }
                        }
                    }
                }

                if (!isValidApkZip(tmpFile)) {
                    tmpFile.delete()
                    _state.value = UpdateState.Error("Загруженный файл повреждён (неверный APK/ZIP заголовок)")
                    return@withContext
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    throw IllegalStateException("Не удалось сохранить APK во временный каталог")
                }

                _state.value = UpdateState.ReadyToInstall(info, targetFile.absolutePath)
            } catch (_: UnknownHostException) {
                tmpFile.delete()
                _state.value = UpdateState.Offline
            } catch (_: ConnectException) {
                tmpFile.delete()
                _state.value = UpdateState.Offline
            } catch (_: SocketTimeoutException) {
                tmpFile.delete()
                _state.value = UpdateState.Offline
            } catch (t: Throwable) {
                tmpFile.delete()
                _state.value = UpdateState.Error(t.message ?: "Ошибка загрузки обновления")
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun isValidApkZip(file: File): Boolean {
        if (file.length() < 4L) return false
        val magic = ByteArray(4)
        FileInputStream(file).use { it.read(magic) }
        // APK is a ZIP archive starting with PK\x03\x04
        return magic[0] == 0x50.toByte() &&
            magic[1] == 0x4B.toByte() &&
            magic[2] == 0x03.toByte() &&
            magic[3] == 0x04.toByte()
    }

    @Serializable
    private data class GitHubReleaseDto(
        @SerialName("tag_name") val tagName: String,
        val body: String? = null,
        @SerialName("published_at") val publishedAt: String? = null,
        val assets: List<GitHubAssetDto> = emptyList()
    )

    @Serializable
    private data class GitHubAssetDto(
        val name: String,
        val size: Long = 0L,
        @SerialName("browser_download_url") val browserDownloadUrl: String
    )

    companion object {
        private const val PREFS_NAME = "git_updater_prefs"
        private const val KEY_OWNER = "repo_owner"
        private const val KEY_REPO = "repo_name"
        private const val DEFAULT_OWNER = "Timofeymelehin"
        private const val DEFAULT_REPO = "offline-maps"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
    }
}
