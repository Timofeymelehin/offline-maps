package com.offlinemaps.data.repository

import com.offlinemaps.core.contract.RecordingState
import com.offlinemaps.core.contract.TrackRecorder
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.gpx.GpxCodec
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.Track
import com.offlinemaps.core.model.TrackPoint
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.data.db.TrackDao
import com.offlinemaps.data.db.TrackEntity
import com.offlinemaps.data.db.TrackPointEntity
import com.offlinemaps.data.db.WaypointDao
import com.offlinemaps.data.db.WaypointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TrackRecorderImpl @Inject constructor(
    private val trackDao: TrackDao,
    private val waypointDao: WaypointDao
) : TrackRecorder {

    private val mutex = Mutex()
    private val _recordingState = MutableStateFlow<RecordingState>(RecordingState.Idle)
    override val recordingState: StateFlow<RecordingState> = _recordingState.asStateFlow()

    private val activeTrackId = MutableStateFlow<Long?>(null)
    private var lastRecordedPoint: GeoPoint? = null
    private var startedAtMs: Long = 0L

    override suspend fun startRecording(name: String): Result<Long> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val now = System.currentTimeMillis()
                val trackId = trackDao.insertTrack(
                    TrackEntity(
                        name = name.ifBlank { "Track ${now / 1000}" },
                        startedAtMs = now,
                        isActive = true
                    )
                )
                startedAtMs = now
                lastRecordedPoint = null
                activeTrackId.value = trackId
                _recordingState.value = RecordingState.Recording(
                    trackId = trackId,
                    trackName = name,
                    distanceMeters = 0.0,
                    elevationGainMeters = 0.0,
                    elapsedSeconds = 0L,
                    pointCount = 0,
                    isPaused = false
                )
                trackId
            }
        }
    }

    override suspend fun pauseRecording() {
        mutex.withLock {
            val current = _recordingState.value
            if (current is RecordingState.Recording) {
                _recordingState.value = current.copy(isPaused = true)
            }
        }
    }

    override suspend fun resumeRecording() {
        mutex.withLock {
            val current = _recordingState.value
            if (current is RecordingState.Recording) {
                _recordingState.value = current.copy(isPaused = false)
            }
        }
    }

    override suspend fun stopRecording(): Result<Track> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val current = _recordingState.value as? RecordingState.Recording
                    ?: throw IllegalStateException("No active track recording")

                val now = System.currentTimeMillis()
                val existing = trackDao.getTrackById(current.trackId)
                    ?: throw IllegalStateException("Track ${current.trackId} missing in DB")

                val finalized = existing.copy(
                    endedAtMs = now,
                    distanceMeters = current.distanceMeters,
                    elevationGainMeters = current.elevationGainMeters,
                    pointCount = current.pointCount,
                    isActive = false
                )
                trackDao.updateTrack(finalized)

                val points = trackDao.getPointsForTrack(current.trackId).map { it.toDomain() }
                val waypoints = waypointDao.getWaypointsForTrack(current.trackId).map { it.toDomain() }

                activeTrackId.value = null
                lastRecordedPoint = null
                _recordingState.value = RecordingState.Idle

                finalized.toDomain(points, waypoints)
            }
        }
    }

    override suspend fun ingestLocationFix(fix: LocationFix) {
        if (fix.isStale) return
        mutex.withLock {
            val current = _recordingState.value as? RecordingState.Recording ?: return
            if (current.isPaused) return

            val prev = lastRecordedPoint
            if (prev != null) {
                val deltaDist = GeoMath.distanceMeters(prev, fix.point)
                // Suppress stationary GPS drift smaller than 3m unless accuracy is very sharp.
                if (deltaDist < MIN_STEP_METERS && fix.accuracyMeters > 6f) return

                val eleGain = if (prev.altitudeMeters != null && fix.point.altitudeMeters != null) {
                    val diff = fix.point.altitudeMeters!! - prev.altitudeMeters!!
                    if (diff >= MIN_ELEVATION_DELTA_METERS) diff else 0.0
                } else 0.0

                persistPoint(current, fix, deltaDist, eleGain)
            } else {
                persistPoint(current, fix, deltaDist = 0.0, eleGain = 0.0)
            }
        }
    }

    private suspend fun persistPoint(
        current: RecordingState.Recording,
        fix: LocationFix,
        deltaDist: Double,
        eleGain: Double
    ) = withContext(Dispatchers.IO) {
        trackDao.insertTrackPoint(
            TrackPointEntity(
                trackId = current.trackId,
                latitude = fix.point.latitude,
                longitude = fix.point.longitude,
                altitudeMeters = fix.point.altitudeMeters,
                accuracyMeters = fix.accuracyMeters,
                speedMps = fix.speedMps,
                bearingDegrees = fix.bearingDegrees,
                timestampMs = fix.timestampMs
            )
        )
        val newDist = current.distanceMeters + deltaDist
        val newEle = current.elevationGainMeters + eleGain
        val newCount = current.pointCount + 1
        val elapsedSec = ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(0L)

        trackDao.getTrackById(current.trackId)?.let { entity ->
            trackDao.updateTrack(
                entity.copy(
                    distanceMeters = newDist,
                    elevationGainMeters = newEle,
                    pointCount = newCount
                )
            )
        }

        lastRecordedPoint = fix.point
        _recordingState.value = current.copy(
            distanceMeters = newDist,
            elevationGainMeters = newEle,
            elapsedSeconds = elapsedSec,
            pointCount = newCount
        )
    }

    override suspend fun addWaypoint(
        name: String,
        description: String?,
        point: GeoPoint,
        category: String
    ): Result<Waypoint> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            val trackId = activeTrackId.value
            val id = waypointDao.insertWaypoint(
                WaypointEntity(
                    name = name.ifBlank { "Waypoint" },
                    description = description,
                    category = category,
                    latitude = point.latitude,
                    longitude = point.longitude,
                    altitudeMeters = point.altitudeMeters,
                    trackId = trackId,
                    createdAtMs = now
                )
            )
            Waypoint(
                id = id,
                name = name.ifBlank { "Waypoint" },
                description = description,
                category = category,
                point = point,
                trackId = trackId,
                createdAtMs = now
            )
        }
    }

    override suspend fun deleteWaypoint(waypointId: Long) = withContext(Dispatchers.IO) {
        waypointDao.deleteWaypoint(waypointId)
    }

    override suspend fun renameWaypoint(waypointId: Long, newName: String) = withContext(Dispatchers.IO) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) waypointDao.renameWaypoint(waypointId, clean)
    }

    override suspend fun deleteTrack(trackId: Long) = withContext(Dispatchers.IO) {
        trackDao.deleteTrack(trackId)
    }

    override fun observeTracks(): Flow<List<Track>> =
        trackDao.observeTracks().map { list -> list.map { it.toDomain() } }

    override fun observeWaypoints(): Flow<List<Waypoint>> =
        waypointDao.observeWaypoints().map { list -> list.map { it.toDomain() } }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeActiveTrackPoints(): Flow<List<GeoPoint>> =
        activeTrackId.flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else trackDao.observePointsForTrack(id).map { list ->
                list.map { GeoPoint(it.latitude, it.longitude, it.altitudeMeters) }
            }
        }

    override suspend fun exportTrackToGpx(trackId: Long): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val entity = trackDao.getTrackById(trackId)
                ?: throw IllegalArgumentException("Track $trackId not found")
            val points = trackDao.getPointsForTrack(trackId).map { it.toDomain() }
            val waypoints = waypointDao.getWaypointsForTrack(trackId).map { it.toDomain() }
            GpxCodec.encode(entity.toDomain(points, waypoints))
        }
    }

    override suspend fun importTrackFromGpx(gpxXml: String): Result<Track> = withContext(Dispatchers.IO) {
        val parsed = GpxCodec.decode(gpxXml).getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val trackId = trackDao.insertTrack(
                TrackEntity(
                    name = parsed.name,
                    startedAtMs = parsed.startedAtMs,
                    endedAtMs = parsed.endedAtMs,
                    distanceMeters = parsed.distanceMeters,
                    elevationGainMeters = parsed.elevationGainMeters,
                    pointCount = parsed.points.size,
                    isActive = false
                )
            )
            trackDao.insertTrackPoints(
                parsed.points.map {
                    TrackPointEntity(
                        trackId = trackId,
                        latitude = it.point.latitude,
                        longitude = it.point.longitude,
                        altitudeMeters = it.point.altitudeMeters,
                        accuracyMeters = it.accuracyMeters,
                        speedMps = it.speedMps,
                        bearingDegrees = it.bearingDegrees,
                        timestampMs = it.timestampMs
                    )
                }
            )
            waypointDao.insertWaypoints(
                parsed.waypoints.map {
                    WaypointEntity(
                        name = it.name,
                        description = it.description,
                        category = it.category,
                        latitude = it.point.latitude,
                        longitude = it.point.longitude,
                        altitudeMeters = it.point.altitudeMeters,
                        trackId = trackId,
                        createdAtMs = it.createdAtMs
                    )
                }
            )
            parsed.copy(id = trackId)
        }
    }

    private fun TrackEntity.toDomain(
        points: List<TrackPoint> = emptyList(),
        waypoints: List<Waypoint> = emptyList()
    ) = Track(
        id = id,
        name = name,
        startedAtMs = startedAtMs,
        endedAtMs = endedAtMs,
        distanceMeters = distanceMeters,
        elevationGainMeters = elevationGainMeters,
        pointCount = pointCount,
        isActive = isActive,
        points = points,
        waypoints = waypoints
    )

    private fun TrackPointEntity.toDomain() = TrackPoint(
        id = id,
        trackId = trackId,
        point = GeoPoint(latitude, longitude, altitudeMeters),
        accuracyMeters = accuracyMeters,
        speedMps = speedMps,
        bearingDegrees = bearingDegrees,
        timestampMs = timestampMs
    )

    private fun WaypointEntity.toDomain() = Waypoint(
        id = id,
        name = name,
        description = description,
        category = category,
        point = GeoPoint(latitude, longitude, altitudeMeters),
        trackId = trackId,
        createdAtMs = createdAtMs
    )

    companion object {
        private const val MIN_STEP_METERS = 3.0
        private const val MIN_ELEVATION_DELTA_METERS = 2.0
    }
}
