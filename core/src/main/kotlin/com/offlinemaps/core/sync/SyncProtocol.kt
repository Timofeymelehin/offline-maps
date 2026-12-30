package com.offlinemaps.core.sync

import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Protocol constants for offline Bluetooth synchronization via Wearable Data Layer API.
 * No internet connection is required: MessageClient and DataClient operate directly over BT.
 */
object SyncPaths {
    const val PATH_LOCATION_DELTA = "/offlinemaps/v1/location_delta"
    const val PATH_TRACK_CHUNK = "/offlinemaps/v1/track_chunk"
    const val PATH_NEARBY_POIS = "/offlinemaps/v1/nearby_pois"
    const val PATH_MICRO_TILE = "/offlinemaps/v1/micro_tile"
    const val PATH_NAV_TURN = "/offlinemaps/v1/nav_turn"
    const val PATH_CONTROL = "/offlinemaps/v1/control"
    const val PATH_ACK = "/offlinemaps/v1/ack"
    const val CAPABILITY_PHONE = "offlinemaps_phone"
    const val CAPABILITY_WATCH = "offlinemaps_watch"

    /** Safe payload ceiling for Wearable MessageClient over Bluetooth (API hard limit ~100 KB). */
    const val MAX_MESSAGE_BYTES = 80 * 1024
}

enum class SyncConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED_BLUETOOTH
}

@Serializable
sealed interface SyncPacket {
    val sequenceId: Long
    val timestampMs: Long

    /**
     * Compact position update sent over MessageClient for real-time companion HUD on watch.
     * Coordinates are sent as deltas relative to the anchor when available.
     */
    @Serializable
    data class LocationDeltaPacket(
        override val sequenceId: Long,
        override val timestampMs: Long,
        val latitudeE6: Long,
        val longitudeE6: Long,
        val isDelta: Boolean,
        val altitudeMeters: Int? = null,
        val accuracyDecimeters: Int = 0,
        val speedCms: Int? = null,
        val bearingDegrees: Int? = null,
        val isRecording: Boolean = false,
        val totalDistanceMeters: Int = 0
    ) : SyncPacket

    /**
     * Simplified and delta-encoded track chunk for transferring recorded routes without internet.
     */
    @Serializable
    data class CompressedTrackChunkPacket(
        override val sequenceId: Long,
        override val timestampMs: Long,
        val trackId: Long,
        val trackName: String,
        val chunkIndex: Int,
        val totalChunks: Int,
        val baseLatE6: Long,
        val baseLonE6: Long,
        val baseTimestampSec: Long,
        val deltas: List<Long>
    ) : SyncPacket

    /**
     * Lightweight list of closest waypoints/POI sorted by distance from the watch.
     */
    @Serializable
    data class NearbyPoisPacket(
        override val sequenceId: Long,
        override val timestampMs: Long,
        val anchor: GeoPoint,
        val pois: List<Waypoint>
    ) : SyncPacket

    /**
     * Vector micro-tile payload (compressed PBF/MVT chunk) for tiny Wear OS map viewports.
     */
    @Serializable
    data class MicroTilePacket(
        override val sequenceId: Long,
        override val timestampMs: Long,
        val zoom: Int,
        val x: Int,
        val y: Int,
        val gzipBase64Payload: String
    ) : SyncPacket

    @Serializable
    data class ControlCommandPacket(
        override val sequenceId: Long,
        override val timestampMs: Long,
        val command: Command
    ) : SyncPacket {
        enum class Command {
            START_RECORDING,
            PAUSE_RECORDING,
            RESUME_RECORDING,
            STOP_RECORDING,
            ADD_WAYPOINT_HERE,
            REQUEST_SYNC_SNAPSHOT
        }
    }

    /**
     * Turn-by-turn navigation update sent from phone to Wear OS watch with optional haptic trigger.
     */
    @Serializable
    data class NavigationTurnPacket(
        override val sequenceId: Long,
        override val timestampMs: Long,
        val instruction: String,
        val distanceToTurnMeters: Int,
        val totalRemainingMeters: Int,
        val etaMinutes: Int,
        val maneuverDirection: String,
        val speedKmh: Int = 0,
        val shouldVibrate: Boolean = false
    ) : SyncPacket

    @Serializable
    data class AckPacket(
        override val sequenceId: Long,
        override val timestampMs: Long,
        val ackedSequenceId: Long,
        val success: Boolean,
        val reason: String? = null
    ) : SyncPacket
}

/**
 * Codec and chunker keeping every Wearable MessageClient payload under [SyncPaths.MAX_MESSAGE_BYTES].
 */
object SyncCodec {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        classDiscriminator = "t"
    }

    fun encode(packet: SyncPacket): ByteArray = json.encodeToString<SyncPacket>(packet).encodeToByteArray()

    fun decode(bytes: ByteArray): SyncPacket = json.decodeFromString<SyncPacket>(bytes.decodeToString())

    fun pathFor(packet: SyncPacket): String = when (packet) {
        is SyncPacket.LocationDeltaPacket -> SyncPaths.PATH_LOCATION_DELTA
        is SyncPacket.CompressedTrackChunkPacket -> SyncPaths.PATH_TRACK_CHUNK
        is SyncPacket.NearbyPoisPacket -> SyncPaths.PATH_NEARBY_POIS
        is SyncPacket.MicroTilePacket -> SyncPaths.PATH_MICRO_TILE
        is SyncPacket.NavigationTurnPacket -> SyncPaths.PATH_NAV_TURN
        is SyncPacket.ControlCommandPacket -> SyncPaths.PATH_CONTROL
        is SyncPacket.AckPacket -> SyncPaths.PATH_ACK
    }

    /**
     * Splits a large delta array into multiple [SyncPacket.CompressedTrackChunkPacket] frames.
     */
    fun chunkTrackDeltas(
        sequenceStart: Long,
        timestampMs: Long,
        trackId: Long,
        trackName: String,
        baseLatE6: Long,
        baseLonE6: Long,
        baseTimestampSec: Long,
        deltas: LongArray,
        maxTriplesPerChunk: Int = 600
    ): List<SyncPacket.CompressedTrackChunkPacket> {
        val valuesPerChunk = maxTriplesPerChunk * 3
        val totalChunks = ((deltas.size + valuesPerChunk - 1) / valuesPerChunk).coerceAtLeast(1)
        val packets = mutableListOf<SyncPacket.CompressedTrackChunkPacket>()

        var runningLat = baseLatE6
        var runningLon = baseLonE6
        var runningTime = baseTimestampSec

        for (chunkIdx in 0 until totalChunks) {
            val from = chunkIdx * valuesPerChunk
            val to = (from + valuesPerChunk).coerceAtMost(deltas.size)
            val slice = if (from < to) deltas.copyOfRange(from, to).toList() else emptyList()

            packets.add(
                SyncPacket.CompressedTrackChunkPacket(
                    sequenceId = sequenceStart + chunkIdx,
                    timestampMs = timestampMs,
                    trackId = trackId,
                    trackName = trackName,
                    chunkIndex = chunkIdx,
                    totalChunks = totalChunks,
                    baseLatE6 = runningLat,
                    baseLonE6 = runningLon,
                    baseTimestampSec = runningTime,
                    deltas = slice
                )
            )

            var i = from
            while (i + 2 < to) {
                runningLat += deltas[i]
                runningLon += deltas[i + 1]
                runningTime += deltas[i + 2]
                i += 3
            }
        }
        return packets
    }
}
