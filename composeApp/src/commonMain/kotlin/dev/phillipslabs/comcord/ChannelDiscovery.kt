package dev.phillipslabs.comcord

import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.user
import de.connect2x.trixnity.client.user.getAccountData
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.clientserverapi.model.room.GetHierarchy.Response.SpaceHierarchyRoomsChunk
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.m.DirectEventContent
import de.connect2x.trixnity.core.model.events.m.room.CreateEventContent.RoomType
import de.connect2x.trixnity.core.model.events.m.room.JoinRulesEventContent.JoinRule
import de.connect2x.trixnity.core.model.events.m.space.ChildEventContent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn

/** Keep joined state available while the homeserver resolves the rest of the hierarchy. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<MatrixDirectory>.withChannelDiscovery(client: MatrixClient): Flow<MatrixDirectory> =
    channelFlow {
        val local = this@withChannelDiscovery.shareIn(this, SharingStarted.Eagerly, replay = 1)
        val hierarchy =
            combine(
                local
                    .map { directory ->
                        directory.spaces.associate { it.id to it.children.toSet() }
                    }.distinctUntilChanged(),
                client.syncState,
            ) { links, sync ->
                links.takeIf { sync == SyncState.RUNNING || sync == SyncState.TIMEOUT }
            }.distinctUntilChanged()
                .filterNotNull()
                .mapLatest { links ->
                    val childIds = links.values.flatten().mapTo(mutableSetOf()) { it.id }
                    val roots = links.filter { (id, children) -> id !in childIds && children.isNotEmpty() }
                    roots.keys.flatMap { client.loadHierarchy(RoomId(it)) }
                }.onStart { emit(emptyList()) }
        val directIds =
            client.user.getAccountData<DirectEventContent>().map { direct ->
                direct
                    ?.mappings
                    .orEmpty()
                    .values
                    .filterNotNull()
                    .flatten()
                    .mapTo(mutableSetOf()) { it.full }
            }
        combine(local, hierarchy, directIds) { directory, discovered, ignored ->
            directory.withDiscoveredChannels(discovered, ignored)
        }.collect { send(it) }
    }

private suspend fun MatrixClient.loadHierarchy(root: RoomId): List<SpaceHierarchyRoomsChunk> {
    val rooms = mutableListOf<SpaceHierarchyRoomsChunk>()
    val seenTokens = mutableSetOf<String>()
    var from: String? = null
    do {
        val page = api.room.getHierarchy(root, from = from).getOrNull() ?: break
        rooms += page.rooms
        from = page.nextBatch
    } while (from != null && seenTokens.add(from))
    return rooms
}

private fun MatrixDirectory.withDiscoveredChannels(
    hierarchy: List<SpaceHierarchyRoomsChunk>,
    directIds: Set<String>,
): MatrixDirectory {
    val joinedIds = (channels.map { it.id } + spaces.map { it.id }).toSet()
    val discovered = hierarchy.distinctBy { it.roomId }.filter { it.roomId.full !in joinedIds }
    val discoveredSpaces =
        discovered.filter { it.roomType == RoomType.Space }.map { space ->
            val links =
                space.childrenState.mapNotNull { event ->
                    val child = event.content as? ChildEventContent
                    child?.takeIf { it.via.isNotEmpty() }?.let { SpaceChild(event.stateKey, it.order, it.via) }
                }
            SpaceSnapshot(space.roomId.full, space.name ?: space.roomId.full, links)
        }
    val links = (spaces + discoveredSpaces).flatMap { it.children }.groupBy { it.id }
    val discoveredChannels =
        discovered
            .filter { it.roomType != RoomType.Space && it.roomId.full !in directIds && it.roomId.full in links }
            .map { room ->
                room.toJoinableChannel(
                    joinedIds,
                    links.getValue(room.roomId.full).flatMapTo(mutableSetOf()) { it.via },
                )
            }
    return copy(joinableChannels = discoveredChannels, discoverableSpaces = discoveredSpaces)
}

private fun SpaceHierarchyRoomsChunk.toJoinableChannel(
    joinedIds: Set<String>,
    via: Set<String>,
) = RoomUi(
    id = roomId.full,
    name = name?.takeIf { it.isNotBlank() } ?: roomId.full,
    avatarUrl = avatarUrl,
    preview =
        ChannelPreviewSummary(
            joinRule = joinRule.label,
            topic = topic?.takeIf { it.isNotBlank() },
            memberCount = joinedMembersCount,
            worldReadable = worldReadable,
            canJoin =
                joinRule == JoinRule.Public ||
                    (
                        joinRule in setOf(JoinRule.Restricted, JoinRule.KnockRestricted) &&
                            allowedRoomIds.orEmpty().any { it.full in joinedIds }
                    ),
            via = via,
        ),
)

private val JoinRule.label: String get() =
    when (this) {
        JoinRule.Public -> "Public"
        JoinRule.Invite, JoinRule.Private -> "Invite only"
        JoinRule.Knock -> "Approval required"
        JoinRule.Restricted -> "Membership required"
        JoinRule.KnockRestricted -> "Membership or approval required"
        is JoinRule.Unknown -> "Unknown"
    }
