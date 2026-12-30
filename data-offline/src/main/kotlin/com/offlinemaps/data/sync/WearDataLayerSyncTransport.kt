package com.offlinemaps.data.sync

import android.content.Context
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.NodeClient
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.offlinemaps.core.contract.WearSyncTransport
import com.offlinemaps.core.geo.DouglasPeucker
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.geo.TrackDeltaEncoder
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Track
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncCodec
import com.offlinemaps.core.sync.SyncConnectionState
import com.offlinemaps.core.sync.SyncPacket
import com.offlinemaps.core.sync.SyncPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local Bluetooth transport using Wearable Data Layer API (MessageClient + DataClient).
 * Works strictly peer-to-peer over Bluetooth with zero internet requirement.
 */
@Singleton
class WearDataLayerSyncTransport @Inject constructor(
    @ApplicationContext context: Context
) : WearSyncTransport, MessageClient.OnMessageReceivedListener {

    private val messageClient: MessageClient = Wearable.getMessageClient(context)
    private val dataClient: DataClient = Wearable.getDataClient(context)
    private val nodeClient: NodeClient = Wearable.getNodeClient(context)

    private val seqGenerator = AtomicLong(System.currentTimeMillis())
    private val seenSequenceIds: MutableSet<Long> = Collections.synchronizedSet(linkedSetOf())
    private val pendingQueue = ArrayDeque<SyncPacket>(MAX_PENDING_QUEUE)

    private val _connectionState = MutableStateFlow(SyncConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<SyncConnectionState> = _connectionState.asStateFlow()

    private val _incomingPackets = MutableSharedFlow<SyncPacket>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val incomingPackets: Flow<SyncPacket> = _incomingPackets.asSharedFlow()

    init {
        messageClient.addListener(this)
    }

    override fun onMessageReceived(event: MessageEvent) {
        val packet = runCatching { SyncCodec.decode(event.data) }.getOrNull() ?: return
        // Deduplicate retransmissions.
        if (!seenSequenceIds.add(packet.sequenceId)) return
        if (seenSequenceIds.size > MAX_SEEN_IDS) {
            val iterator = seenSequenceIds.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        _connectionState.value = SyncConnectionState.CONNECTED_BLUETOOTH
        _incomingPackets.tryEmit(packet)
    }

    override suspend fun refreshConnectionState() {
        runCatching {
            val nodes = nodeClient.connectedNodes.await()
            val connected = nodes.isNotEmpty()
            _connectionState.value = if (connected) {
                SyncConnectionState.CONNECTED_BLUETOOTH
            } else {
                SyncConnectionState.DISCONNECTED
            }
            if (connected) flushPendingQueue()
        }.onFailure {
            _connectionState.value = SyncConnectionState.DISCONNECTED
        }
    }

    override suspend fun sendPacket(packet: SyncPacket): Result<Unit> = runCatching {
        val nodes = nodeClient.connectedNodes.await()
        if (nodes.isEmpty()) {
            _connectionState.value = SyncConnectionState.DISCONNECTED
            enqueuePending(packet)
            throw IllegalStateException("No Bluetooth Wearable node connected (packet queued)")
        }

        val payload = SyncCodec.encode(packet)
        val path = SyncCodec.pathFor(packet)

        if (payload.size <= SyncPaths.MAX_MESSAGE_BYTES) {
            for (node in nodes) {
                messageClient.sendMessage(node.id, path, payload).await()
            }
        } else {
            // Fall back to DataClient for payloads exceeding MessageClient Bluetooth limit.
            val req = PutDataRequest.create("$path/${packet.sequenceId}").apply {
                data = payload
                setUrgent()
            }
            dataClient.putDataItem(req).await()
        }
        _connectionState.value = SyncConnectionState.CONNECTED_BLUETOOTH
    }

    override suspend fun sendCompressedTrack(track: Track): Result<Unit> = runCatching {
        if (track.points.isEmpty()) return@runCatching
        val simplified = DouglasPeucker.simplify(track.points, toleranceMeters = 5.0)
        val encoded = TrackDeltaEncoder.encode(simplified)
        val chunks = SyncCodec.chunkTrackDeltas(
            sequenceStart = seqGenerator.getAndAdd(1000L),
            timestampMs = System.currentTimeMillis(),
            trackId = track.id,
            trackName = track.name,
            baseLatE6 = encoded.baseLatE6,
            baseLonE6 = encoded.baseLonE6,
            baseTimestampSec = encoded.baseTimestampSec,
            deltas = encoded.deltas
        )
        for (chunk in chunks) {
            sendPacket(chunk).getOrThrow()
        }
    }

    override suspend fun sendNearbyPois(
        waypoints: List<Waypoint>,
        center: GeoPoint,
        radiusMeters: Double
    ): Result<Unit> {
        val nearby = waypoints
            .map { it to GeoMath.distanceMeters(center, it.point) }
            .filter { (_, d) -> d <= radiusMeters }
            .sortedBy { (_, d) -> d }
            .take(MAX_NEARBY_POIS)
            .map { (wpt, _) -> wpt }

        val packet = SyncPacket.NearbyPoisPacket(
            sequenceId = seqGenerator.incrementAndGet(),
            timestampMs = System.currentTimeMillis(),
            anchor = center,
            pois = nearby
        )
        return sendPacket(packet)
    }

    private fun enqueuePending(packet: SyncPacket) {
        synchronized(pendingQueue) {
            if (pendingQueue.size >= MAX_PENDING_QUEUE) {
                pendingQueue.removeFirst()
            }
            pendingQueue.addLast(packet)
        }
    }

    private suspend fun flushPendingQueue() {
        val snapshot = synchronized(pendingQueue) {
            val copy = pendingQueue.toList()
            pendingQueue.clear()
            copy
        }
        for (packet in snapshot) {
            runCatching { sendPacket(packet) }
        }
    }

    companion object {
        private const val MAX_PENDING_QUEUE = 128
        private const val MAX_SEEN_IDS = 512
        private const val MAX_NEARBY_POIS = 20
    }
}
