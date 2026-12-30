package com.offlinemaps.data.repository

import android.content.Context
import android.os.StatFs
import com.offlinemaps.core.contract.InstallProgress
import com.offlinemaps.core.contract.OfflineMapRepository
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.RegionStatus
import com.offlinemaps.core.model.TileFormat
import com.offlinemaps.data.db.OfflineRegionDao
import com.offlinemaps.data.db.OfflineRegionEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages regional MBTiles / PMTiles / MapLibre-offline packages in app-private storage.
 * Supports:
 * 1) Direct HTTP(S) streaming download with cancellation, disk-space guard & SHA-256 verification.
 * 2) Local file import (via SAF/storage) with atomic temp-to-final rename.
 * 3) Registering MapLibre OfflineManager bounding-box caches.
 */
@Singleton
class OfflineMapRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val regionDao: OfflineRegionDao
) : OfflineMapRepository {

    private val mapsRootDir: File by lazy {
        File(context.filesDir, "offline_maps").apply { mkdirs() }
    }

    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()

    override fun observeRegions(): Flow<List<OfflineRegion>> =
        regionDao.observeRegions().map { list -> list.map { it.toDomain() } }

    override fun installRegion(regionId: String): Flow<InstallProgress> = flow {
        val entity = regionDao.getRegionById(regionId)
        if (entity == null) {
            emit(InstallProgress(regionId, 0L, 0L, InstallProgress.Phase.FAILED, "Регион не найден"))
            return@flow
        }

        val localSource = entity.localPath?.let(::File)
        val hasLocalFile = localSource != null && localSource.exists()

        // If no local package exists yet, fall back to direct HTTP download when configured.
        if (!hasLocalFile && !entity.downloadUrl.isNullOrBlank()) {
            downloadRegionInternal(
                regionId = entity.id,
                url = entity.downloadUrl,
                regionName = entity.name,
                bounds = BoundingBox(entity.minLat, entity.minLon, entity.maxLat, entity.maxLon),
                minZoom = entity.minZoom,
                maxZoom = entity.maxZoom
            ).collect { emit(it) }
            return@flow
        }

        emit(InstallProgress(regionId, 0L, entity.sizeBytes, InstallProgress.Phase.PREPARING))

        val availableBytes = StatFs(mapsRootDir.absolutePath).availableBytes
        val requiredBytes = entity.sizeBytes + MIN_FREE_SPACE_MARGIN_BYTES
        if (availableBytes < requiredBytes) {
            emit(
                InstallProgress(
                    regionId = regionId,
                    bytesProcessed = 0L,
                    totalBytes = entity.sizeBytes,
                    phase = InstallProgress.Phase.FAILED,
                    errorMessage = "Недостаточно свободного места"
                )
            )
            return@flow
        }

        if (localSource == null || !localSource.exists()) {
            regionDao.updateProgress(regionId, RegionStatus.AVAILABLE.name, 0L, System.currentTimeMillis())
            emit(
                InstallProgress(
                    regionId = regionId,
                    bytesProcessed = 0L,
                    totalBytes = entity.sizeBytes,
                    phase = InstallProgress.Phase.FAILED,
                    errorMessage = "Нет локального файла и не указана ссылка загрузки"
                )
            )
            return@flow
        }

        val regionDir = File(mapsRootDir, regionId).apply { mkdirs() }
        val targetFile = File(regionDir, "$regionId.${entity.format.lowercase()}")
        val tmpFile = File(regionDir, "$regionId.${entity.format.lowercase()}.tmp")

        try {
            regionDao.updateProgress(regionId, RegionStatus.DOWNLOADING.name, 0L, System.currentTimeMillis())

            if (localSource.canonicalPath != targetFile.canonicalPath) {
                var copied = 0L
                val total = localSource.length()
                FileInputStream(localSource).use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            emit(InstallProgress(regionId, copied, total, InstallProgress.Phase.COPYING))
                        }
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    throw IllegalStateException("Atomic rename failed for ${targetFile.name}")
                }
            }

            emit(InstallProgress(regionId, targetFile.length(), targetFile.length(), InstallProgress.Phase.VERIFYING))
            val valid = isHeaderValid(targetFile, TileFormat.valueOf(entity.format)) &&
                (entity.sha256Checksum == null || computeSha256(targetFile).equals(entity.sha256Checksum, ignoreCase = true))

            if (!valid) {
                regionDao.updateProgress(regionId, RegionStatus.CORRUPTED.name, targetFile.length(), System.currentTimeMillis())
                emit(
                    InstallProgress(
                        regionId = regionId,
                        bytesProcessed = targetFile.length(),
                        totalBytes = targetFile.length(),
                        phase = InstallProgress.Phase.FAILED,
                        errorMessage = "Повреждён заголовок или контрольная сумма пакета"
                    )
                )
                return@flow
            }

            emit(InstallProgress(regionId, targetFile.length(), targetFile.length(), InstallProgress.Phase.INDEXING))
            regionDao.upsertRegion(
                entity.copy(
                    sizeBytes = targetFile.length(),
                    downloadedBytes = targetFile.length(),
                    status = RegionStatus.INSTALLED.name,
                    localPath = targetFile.absolutePath,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            emit(InstallProgress(regionId, targetFile.length(), targetFile.length(), InstallProgress.Phase.COMPLETED))
        } catch (t: Throwable) {
            tmpFile.delete()
            regionDao.updateProgress(regionId, RegionStatus.CORRUPTED.name, 0L, System.currentTimeMillis())
            emit(
                InstallProgress(
                    regionId = regionId,
                    bytesProcessed = 0L,
                    totalBytes = entity.sizeBytes,
                    phase = InstallProgress.Phase.FAILED,
                    errorMessage = t.message
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    override fun downloadRegionFromUrl(
        url: String,
        regionName: String,
        bounds: BoundingBox?
    ): Flow<InstallProgress> {
        val cleanName = regionName.trim().ifBlank { "Регион" }
        val regionId = cleanName.lowercase().replace(Regex("[^a-z0-9_-]"), "_")
            .trim('_')
            .ifBlank { "region_${System.currentTimeMillis() / 1000}" }
        return downloadRegionInternal(
            regionId = regionId,
            url = url.trim(),
            regionName = cleanName,
            bounds = bounds ?: BoundingBox(-85.0, -180.0, 85.0, 180.0),
            minZoom = 0,
            maxZoom = 14
        )
    }

    private fun downloadRegionInternal(
        regionId: String,
        url: String,
        regionName: String,
        bounds: BoundingBox,
        minZoom: Int,
        maxZoom: Int
    ): Flow<InstallProgress> = flow {
        val format = when {
            url.substringBefore('?').endsWith(".pmtiles", ignoreCase = true) -> TileFormat.PMTILES
            url.substringBefore('?').endsWith(".mbtiles", ignoreCase = true) -> TileFormat.MBTILES
            else -> {
                emit(
                    InstallProgress(
                        regionId = regionId,
                        bytesProcessed = 0L,
                        totalBytes = 0L,
                        phase = InstallProgress.Phase.FAILED,
                        errorMessage = "Поддерживаются только прямые ссылки на .mbtiles или .pmtiles"
                    )
                )
                return@flow
            }
        }

        val cancelFlag = AtomicBoolean(false)
        cancelFlags[regionId] = cancelFlag

        val regionDir = File(mapsRootDir, regionId).apply { mkdirs() }
        val targetFile = File(regionDir, "$regionId.${format.extension}")
        val tmpFile = File(regionDir, "$regionId.${format.extension}.tmp")

        var connection: HttpURLConnection? = null
        try {
            emit(InstallProgress(regionId, 0L, 0L, InstallProgress.Phase.PREPARING))
            regionDao.upsertRegion(
                OfflineRegionEntity(
                    id = regionId,
                    name = regionName,
                    minLat = bounds.minLat,
                    minLon = bounds.minLon,
                    maxLat = bounds.maxLat,
                    maxLon = bounds.maxLon,
                    sizeBytes = 0L,
                    downloadedBytes = 0L,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    format = format.name,
                    status = RegionStatus.DOWNLOADING.name,
                    hasRoutingGraph = false,
                    sha256Checksum = null,
                    localPath = null,
                    routingGraphPath = null,
                    downloadUrl = url,
                    styleUrl = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            )

            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "OfflineMaps-Android")
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Сервер вернул HTTP $code")
            }

            val totalBytes = connection.contentLengthLong.coerceAtLeast(0L)
            val availableBytes = StatFs(mapsRootDir.absolutePath).availableBytes
            if (totalBytes > 0L && availableBytes < totalBytes + MIN_FREE_SPACE_MARGIN_BYTES) {
                throw IllegalStateException("Недостаточно места для загрузки (${totalBytes / (1024 * 1024)} МБ)")
            }

            var downloaded = 0L
            var lastEmitMs = 0L
            connection.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        if (cancelFlag.get()) {
                            throw InterruptedException("Загрузка отменена")
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 150L) {
                            emit(InstallProgress(regionId, downloaded, totalBytes, InstallProgress.Phase.COPYING))
                            regionDao.updateProgress(regionId, RegionStatus.DOWNLOADING.name, downloaded, now)
                            lastEmitMs = now
                        }
                    }
                }
            }

            emit(InstallProgress(regionId, downloaded, downloaded, InstallProgress.Phase.VERIFYING))
            if (!isHeaderValid(tmpFile, format)) {
                tmpFile.delete()
                throw IllegalStateException("Загруженный файл не является корректным ${format.name}")
            }

            if (targetFile.exists()) targetFile.delete()
            check(tmpFile.renameTo(targetFile)) { "Не удалось сохранить загруженный пакет" }

            val sha = computeSha256(targetFile)
            emit(InstallProgress(regionId, targetFile.length(), targetFile.length(), InstallProgress.Phase.INDEXING))

            regionDao.upsertRegion(
                OfflineRegionEntity(
                    id = regionId,
                    name = regionName,
                    minLat = bounds.minLat,
                    minLon = bounds.minLon,
                    maxLat = bounds.maxLat,
                    maxLon = bounds.maxLon,
                    sizeBytes = targetFile.length(),
                    downloadedBytes = targetFile.length(),
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    format = format.name,
                    status = RegionStatus.INSTALLED.name,
                    hasRoutingGraph = File(regionDir, "$regionId.ghz").exists() ||
                        File(regionDir, "$regionId.rd5").exists(),
                    sha256Checksum = sha,
                    localPath = targetFile.absolutePath,
                    routingGraphPath = File(regionDir, "$regionId.ghz").takeIf { it.exists() }?.absolutePath,
                    downloadUrl = url,
                    styleUrl = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            emit(InstallProgress(regionId, targetFile.length(), targetFile.length(), InstallProgress.Phase.COMPLETED))
        } catch (_: InterruptedException) {
            tmpFile.delete()
            regionDao.updateProgress(regionId, RegionStatus.AVAILABLE.name, 0L, System.currentTimeMillis())
            emit(InstallProgress(regionId, 0L, 0L, InstallProgress.Phase.FAILED, "Загрузка отменена"))
        } catch (_: UnknownHostException) {
            tmpFile.delete()
            regionDao.updateProgress(regionId, RegionStatus.AVAILABLE.name, 0L, System.currentTimeMillis())
            emit(InstallProgress(regionId, 0L, 0L, InstallProgress.Phase.FAILED, "Нет подключения к интернету"))
        } catch (_: ConnectException) {
            tmpFile.delete()
            regionDao.updateProgress(regionId, RegionStatus.AVAILABLE.name, 0L, System.currentTimeMillis())
            emit(InstallProgress(regionId, 0L, 0L, InstallProgress.Phase.FAILED, "Не удалось подключиться к серверу"))
        } catch (_: SocketTimeoutException) {
            tmpFile.delete()
            regionDao.updateProgress(regionId, RegionStatus.AVAILABLE.name, 0L, System.currentTimeMillis())
            emit(InstallProgress(regionId, 0L, 0L, InstallProgress.Phase.FAILED, "Превышено время ожидания"))
        } catch (t: Throwable) {
            tmpFile.delete()
            regionDao.updateProgress(regionId, RegionStatus.CORRUPTED.name, 0L, System.currentTimeMillis())
            emit(InstallProgress(regionId, 0L, 0L, InstallProgress.Phase.FAILED, t.message ?: "Ошибка загрузки"))
        } finally {
            connection?.disconnect()
            cancelFlags.remove(regionId)
        }
    }.flowOn(Dispatchers.IO)

    override fun cancelDownload(regionId: String) {
        cancelFlags[regionId]?.set(true)
    }

    override suspend fun seedDefaultCatalogIfEmpty() = withContext(Dispatchers.IO) {
        val current = regionDao.observeRegions().first()
        if (current.isNotEmpty()) return@withContext

        val now = System.currentTimeMillis()
        val starter = listOf(
            OfflineRegionEntity(
                id = "monaco_sample_pmtiles",
                name = "Монако (PMTiles тест)",
                minLat = 43.724,
                minLon = 7.409,
                maxLat = 43.752,
                maxLon = 7.440,
                sizeBytes = 6L * 1024L * 1024L,
                downloadedBytes = 0L,
                minZoom = 0,
                maxZoom = 14,
                format = TileFormat.PMTILES.name,
                status = RegionStatus.AVAILABLE.name,
                hasRoutingGraph = false,
                sha256Checksum = null,
                localPath = null,
                routingGraphPath = null,
                downloadUrl = "https://protomaps.github.io/PMTiles/data/monaco.pmtiles",
                styleUrl = null,
                updatedAtMs = now
            )
        )
        starter.forEach { regionDao.upsertRegion(it) }
    }

    override suspend fun registerOfflineRegion(region: OfflineRegion): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                regionDao.upsertRegion(region.toEntity())
            }
        }

    override suspend fun importLocalPackage(filePath: String, regionName: String?): Result<OfflineRegion> =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(filePath)
                require(src.exists() && src.isFile) { "Файл не найден: $filePath" }
                val ext = src.extension.lowercase()
                val format = when (ext) {
                    "mbtiles" -> TileFormat.MBTILES
                    "pmtiles" -> TileFormat.PMTILES
                    else -> throw IllegalArgumentException("Неподдерживаемый формат: .$ext (нужен .mbtiles или .pmtiles)")
                }
                require(isHeaderValid(src, format)) { "Неверный заголовок файла $format" }

                val regionId = src.nameWithoutExtension.lowercase().replace(Regex("[^a-z0-9_-]"), "_")
                    .trim('_')
                    .ifBlank { "import_${System.currentTimeMillis() / 1000}" }
                val regionDir = File(mapsRootDir, regionId).apply { mkdirs() }
                val dest = File(regionDir, "$regionId.${format.extension}")
                val tmp = File(regionDir, "$regionId.${format.extension}.tmp")

                src.copyTo(tmp, overwrite = true)
                if (dest.exists()) dest.delete()
                check(tmp.renameTo(dest)) { "Не удалось переместить пакет во внутреннюю память" }

                val sha = computeSha256(dest)
                val entity = OfflineRegionEntity(
                    id = regionId,
                    name = regionName ?: src.nameWithoutExtension.replace('_', ' '),
                    minLat = -85.0,
                    minLon = -180.0,
                    maxLat = 85.0,
                    maxLon = 180.0,
                    sizeBytes = dest.length(),
                    downloadedBytes = dest.length(),
                    minZoom = 0,
                    maxZoom = 14,
                    format = format.name,
                    status = RegionStatus.INSTALLED.name,
                    hasRoutingGraph = File(regionDir, "$regionId.ghz").exists() ||
                        File(regionDir, "$regionId.rd5").exists(),
                    sha256Checksum = sha,
                    localPath = dest.absolutePath,
                    routingGraphPath = File(regionDir, "$regionId.ghz").takeIf { it.exists() }?.absolutePath,
                    downloadUrl = null,
                    styleUrl = null,
                    updatedAtMs = System.currentTimeMillis()
                )
                regionDao.upsertRegion(entity)
                entity.toDomain()
            }
        }

    override suspend fun deleteRegion(regionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            cancelDownload(regionId)
            val regionDir = File(mapsRootDir, regionId)
            if (regionDir.exists()) {
                regionDir.deleteRecursively()
            }
            regionDao.deleteRegion(regionId)
        }
    }

    override suspend fun verifyIntegrity(regionId: String): Boolean = withContext(Dispatchers.IO) {
        val entity = regionDao.getRegionById(regionId) ?: return@withContext false
        if (entity.format == TileFormat.MAPLIBRE_OFFLINE.name) {
            return@withContext entity.status == RegionStatus.INSTALLED.name
        }
        val path = entity.localPath ?: return@withContext false
        val file = File(path)
        if (!file.exists() || !file.isFile) {
            regionDao.updateProgress(regionId, RegionStatus.CORRUPTED.name, 0L, System.currentTimeMillis())
            return@withContext false
        }
        val format = runCatching { TileFormat.valueOf(entity.format) }.getOrDefault(TileFormat.MBTILES)
        val headerOk = isHeaderValid(file, format)
        val checksumOk = entity.sha256Checksum == null ||
            computeSha256(file).equals(entity.sha256Checksum, ignoreCase = true)

        val valid = headerOk && checksumOk
        if (!valid) {
            regionDao.updateProgress(regionId, RegionStatus.CORRUPTED.name, file.length(), System.currentTimeMillis())
        }
        valid
    }

    override suspend fun getTileSourcePath(regionId: String): String? = withContext(Dispatchers.IO) {
        val entity = regionDao.getRegionById(regionId) ?: return@withContext null
        val path = entity.localPath ?: return@withContext null
        if (File(path).exists() && entity.status == RegionStatus.INSTALLED.name) path else null
    }

    override suspend fun getTotalUsedBytes(): Long = withContext(Dispatchers.IO) {
        mapsRootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun isHeaderValid(file: File, format: TileFormat): Boolean {
        if (format == TileFormat.MAPLIBRE_OFFLINE) return true
        if (file.length() < 16L) return false
        val header = ByteArray(16)
        FileInputStream(file).use { it.read(header) }
        return when (format) {
            TileFormat.MBTILES -> header.decodeToString(0, 15) == "SQLite format 3"
            TileFormat.PMTILES -> header.decodeToString(0, 7) == "PMTiles"
            TileFormat.MAPLIBRE_OFFLINE -> true
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(8192)
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun OfflineRegionEntity.toDomain(): OfflineRegion = OfflineRegion(
        id = id,
        name = name,
        bounds = BoundingBox(minLat, minLon, maxLat, maxLon),
        sizeBytes = sizeBytes,
        downloadedBytes = downloadedBytes,
        minZoom = minZoom,
        maxZoom = maxZoom,
        format = runCatching { TileFormat.valueOf(format) }.getOrDefault(TileFormat.MBTILES),
        status = runCatching { RegionStatus.valueOf(status) }.getOrDefault(RegionStatus.AVAILABLE),
        hasRoutingGraph = hasRoutingGraph,
        sha256Checksum = sha256Checksum,
        localPath = localPath,
        routingGraphPath = routingGraphPath,
        downloadUrl = downloadUrl,
        styleUrl = styleUrl,
        updatedAtMs = updatedAtMs
    )

    private fun OfflineRegion.toEntity(): OfflineRegionEntity = OfflineRegionEntity(
        id = id,
        name = name,
        minLat = bounds.minLat,
        minLon = bounds.minLon,
        maxLat = bounds.maxLat,
        maxLon = bounds.maxLon,
        sizeBytes = sizeBytes,
        downloadedBytes = downloadedBytes,
        minZoom = minZoom,
        maxZoom = maxZoom,
        format = format.name,
        status = status.name,
        hasRoutingGraph = hasRoutingGraph,
        sha256Checksum = sha256Checksum,
        localPath = localPath,
        routingGraphPath = routingGraphPath,
        downloadUrl = downloadUrl,
        styleUrl = styleUrl,
        updatedAtMs = updatedAtMs
    )

    companion object {
        private const val MIN_FREE_SPACE_MARGIN_BYTES = 50L * 1024L * 1024L
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}
