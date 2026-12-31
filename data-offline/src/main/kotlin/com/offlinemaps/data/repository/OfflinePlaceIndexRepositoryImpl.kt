package com.offlinemaps.data.repository

import com.offlinemaps.core.contract.OfflinePlaceIndexRepository
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.CachedPlace
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.SavedPlaceSlot
import com.offlinemaps.core.model.SearchHistoryEntry
import com.offlinemaps.data.db.CachedPlaceDao
import com.offlinemaps.data.db.CachedPlaceEntity
import com.offlinemaps.data.db.SearchHistoryDao
import com.offlinemaps.data.db.SearchHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfflinePlaceIndexRepositoryImpl @Inject constructor(
    private val placeDao: CachedPlaceDao,
    private val historyDao: SearchHistoryDao
) : OfflinePlaceIndexRepository {

    override suspend fun indexPlaces(places: List<CachedPlace>) = withContext(Dispatchers.IO) {
        val filtered = places.filterNot { isSpeedCamera(it.categoryKey, it.name) }
        if (filtered.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        placeDao.upsertAll(
            filtered.map {
                CachedPlaceEntity(
                    id = it.id,
                    name = it.name,
                    nameLower = it.name.lowercase(),
                    categoryKey = it.categoryKey,
                    categoryLabelRu = it.categoryLabelRu,
                    latitude = it.point.latitude,
                    longitude = it.point.longitude,
                    subtitle = it.subtitle,
                    slot = it.slot?.name,
                    updatedAtMs = if (it.updatedAtMs > 0L) it.updatedAtMs else now
                )
            }
        )
    }

    override suspend fun searchOffline(query: String, limit: Int): List<CachedPlace> =
        withContext(Dispatchers.IO) {
            placeDao.search(query.trim().lowercase(), limit).map { it.toDomain() }
        }

    override fun observePlacesInBounds(bounds: BoundingBox, limit: Int): Flow<List<CachedPlace>> =
        placeDao.observeInBounds(
            minLat = bounds.minLat,
            maxLat = bounds.maxLat,
            minLon = bounds.minLon,
            maxLon = bounds.maxLon,
            limit = limit
        ).map { list ->
            list.filterNot { isSpeedCamera(it.categoryKey, it.name) }.map { it.toDomain() }
        }

    override suspend fun getPlacesInBounds(bounds: BoundingBox, limit: Int): List<CachedPlace> =
        withContext(Dispatchers.IO) {
            placeDao.getInBounds(
                minLat = bounds.minLat,
                maxLat = bounds.maxLat,
                minLon = bounds.minLon,
                maxLon = bounds.maxLon,
                limit = limit
            ).filterNot { isSpeedCamera(it.categoryKey, it.name) }.map { it.toDomain() }
        }

    override fun observeSearchHistory(): Flow<List<SearchHistoryEntry>> =
        historyDao.observeRecent().map { list -> list.map { SearchHistoryEntry(it.query, it.timestampMs) } }

    override suspend fun recordSearchQuery(query: String) = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext
        historyDao.upsert(SearchHistoryEntity(query = clean, timestampMs = System.currentTimeMillis()))
    }

    override suspend fun saveSlot(slot: SavedPlaceSlot, name: String, point: GeoPoint, subtitle: String?) =
        withContext(Dispatchers.IO) {
            val slotLabel = when (slot) {
                SavedPlaceSlot.HOME -> "Дом"
                SavedPlaceSlot.WORK -> "Работа"
                SavedPlaceSlot.PARKING -> "Парковка"
            }
            val displayName = name.ifBlank { slotLabel }
            placeDao.clearSlot(slot.name)
            placeDao.upsert(
                CachedPlaceEntity(
                    id = "slot_${slot.name.lowercase()}",
                    name = displayName,
                    nameLower = displayName.lowercase(),
                    categoryKey = slot.name.lowercase(),
                    categoryLabelRu = slotLabel,
                    latitude = point.latitude,
                    longitude = point.longitude,
                    subtitle = subtitle,
                    slot = slot.name,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

    override fun observeSlot(slot: SavedPlaceSlot): Flow<CachedPlace?> =
        placeDao.observeBySlot(slot.name).map { it?.toDomain() }

    override suspend fun getSlot(slot: SavedPlaceSlot): CachedPlace? = withContext(Dispatchers.IO) {
        placeDao.getBySlot(slot.name)?.toDomain()
    }

    override suspend fun clearSlot(slot: SavedPlaceSlot) = withContext(Dispatchers.IO) {
        placeDao.clearSlot(slot.name)
    }

    override suspend fun purgeSpeedCameras() = withContext(Dispatchers.IO) {
        placeDao.deleteSpeedCameras()
    }

    private fun isSpeedCamera(categoryKey: String, name: String): Boolean =
        categoryKey.equals("speed_camera", ignoreCase = true) ||
            name.contains("камера скорости", ignoreCase = true)

    private fun CachedPlaceEntity.toDomain(): CachedPlace = CachedPlace(
        id = id,
        name = name,
        categoryKey = categoryKey,
        categoryLabelRu = categoryLabelRu,
        point = GeoPoint(latitude, longitude),
        subtitle = subtitle,
        slot = slot?.let { runCatching { SavedPlaceSlot.valueOf(it) }.getOrNull() },
        updatedAtMs = updatedAtMs
    )
}
