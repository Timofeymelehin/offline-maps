package com.offlinemaps.core.update

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
data class GitRepoConfig(
    val owner: String,
    val repo: String
) {
    val isValid: Boolean
        get() = owner.isNotBlank() && repo.isNotBlank() &&
            !owner.contains(' ') && !repo.contains(' ')
}

@Serializable
data class AppUpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val publishedAt: String
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersion: String) : UpdateState
    data class Available(val info: AppUpdateInfo) : UpdateState
    data class Downloading(
        val info: AppUpdateInfo,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : UpdateState {
        val fraction: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }
    data class ReadyToInstall(val info: AppUpdateInfo, val apkPath: String) : UpdateState
    data object Offline : UpdateState
    data class Error(val message: String) : UpdateState
}

/**
 * Optional Git-based (GitHub Releases) auto-updater contract.
 * Core offline navigation and GNSS tracking never depend on this interface.
 */
interface GitAutoUpdater {
    val state: StateFlow<UpdateState>

    fun getRepoConfig(): GitRepoConfig
    fun setRepoConfig(config: GitRepoConfig)
    suspend fun checkForUpdate(currentVersion: String)
    suspend fun downloadUpdate(info: AppUpdateInfo)
}

/**
 * Pure Kotlin semantic version comparator for Git release tags (e.g., "v1.2.0" > "1.1.9").
 */
object SemVerComparator {
    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = parse(remoteVersion)
        val currentParts = parse(currentVersion)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    fun normalize(raw: String): String = raw.trim().removePrefix("v").removePrefix("V")

    private fun parse(raw: String): List<Int> {
        val clean = normalize(raw).substringBefore('-').substringBefore('+')
        if (clean.isEmpty()) return listOf(0)
        return clean.split('.').map { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }
}
