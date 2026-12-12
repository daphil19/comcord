package dev.phillipslabs.comcord

import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.clientserverapi.model.sync.Sync
import de.connect2x.trixnity.clientserverapi.model.user.Filters
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.m.Presence
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Trixnity calculates highlights only after a room has a receipt. Read the homeserver's counts
 * from live sync, with a filtered snapshot for reopened Accounts that resume from a sync token.
 * The snapshot never enters the SDK timeline or advances the Account's token.
 */
internal fun observeSyncedHighlights(client: MatrixClient): Flow<Map<RoomId, Int?>> =
    flow {
        coroutineScope {
            val highlights = MutableStateFlow<Map<RoomId, Int?>>(emptyMap())
            val unsubscribe =
                client.api.sync.subscribe { events ->
                    val changes = events.syncResponse.highlightChanges()
                    highlights.update { it + changes }
                }
            launch {
                client.syncState.first { it == SyncState.RUNNING }
                val initial =
                    withTimeoutOrNull(HIGHLIGHT_SNAPSHOT_TIMEOUT_MILLIS) {
                        client.api.sync
                            .sync(
                                filter = client.api.json.encodeToString(highlightSnapshotFilter),
                                setPresence = Presence.OFFLINE,
                            ).getOrNull()
                    }?.highlightChanges().orEmpty()
                // Existing live counts and explicit leave entries win over the concurrent snapshot.
                highlights.update { initial + it }
            }
            try {
                emitAll(highlights)
            } finally {
                unsubscribe()
            }
        }
    }

private val highlightSnapshotFilter =
    Filters(
        accountData = Filters.EventFilter(types = emptySet()),
        presence = Filters.EventFilter(types = emptySet()),
        room =
            Filters.RoomFilter(
                accountData = Filters.RoomFilter.RoomEventFilter(types = emptySet()),
                ephemeral = Filters.RoomFilter.RoomEventFilter(types = emptySet()),
                state = Filters.RoomFilter.RoomEventFilter(types = emptySet()),
                timeline = Filters.RoomFilter.RoomEventFilter(limit = 1),
            ),
    )

private fun Sync.Response.highlightChanges(): Map<RoomId, Int?> =
    buildMap {
        room?.join.orEmpty().forEach { (id, joined) ->
            joined.unreadNotifications?.highlightCount?.let { count ->
                put(id, count.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
            }
        }
        room
            ?.leave
            .orEmpty()
            .keys
            .forEach { put(it, null) }
    }

private const val HIGHLIGHT_SNAPSHOT_TIMEOUT_MILLIS = 10_000L
