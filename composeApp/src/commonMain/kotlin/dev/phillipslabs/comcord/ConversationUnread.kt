package dev.phillipslabs.comcord

import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.notification
import de.connect2x.trixnity.client.notification.Notification
import de.connect2x.trixnity.client.user
import de.connect2x.trixnity.client.user.getAccountData
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.m.PushRulesEventContent
import de.connect2x.trixnity.core.model.push.PushAction
import de.connect2x.trixnity.core.model.push.PushCondition
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private data class UnreadRoom(
    val unread: Boolean,
    val encrypted: Boolean,
)

internal data class ConversationUnread(
    val unread: Boolean,
    val muted: Boolean,
    val mentions: Int,
) {
    fun applyTo(room: RoomUi): RoomUi = room.copy(unread = unread, muted = muted, mentionCount = mentions)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun observeConversationUnread(
    client: MatrixClient,
    conversations: Flow<Map<RoomId, Boolean>>,
): Flow<Map<String, ConversationUnread>> {
    val unreadByRoom =
        conversations.flatMapLatest { rooms ->
            if (rooms.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(
                    rooms.map { (roomId, encrypted) ->
                        client.notification.isUnread(roomId).map { roomId to UnreadRoom(it, encrypted) }
                    },
                ) { it.toMap() }
            }
        }
    val highlightsByRoom =
        client.notification.getAll().flatMapLatest { notifications ->
            if (notifications.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(notifications) { current ->
                    current
                        .filterIsInstance<Notification.Message>()
                        .filter { notification -> notification.actions.any { it == PushAction.SetHighlightTweak() } }
                        .groupingBy { it.timelineEvent.event.roomId }
                        .eachCount()
                }
            }
        }
    return combine(
        unreadByRoom,
        observeMuteRules(client),
        highlightsByRoom,
        observeSyncedHighlights(client),
    ) { unread, muted, localHighlights, syncedHighlights ->
        unread.entries.associate { (roomId, room) ->
            val off = roomId.full in muted.off
            val local = localHighlights[roomId] ?: 0
            val synced = syncedHighlights[roomId]
            val mentions =
                when {
                    !room.unread || off -> 0
                    room.encrypted -> maxOf(synced ?: 0, local)
                    else -> synced ?: local
                }
            roomId.full to ConversationUnread(room.unread, off || roomId.full in muted.mentionsOnly, mentions)
        }
    }.distinctUntilChanged()
}

private fun observeMuteRules(client: MatrixClient): Flow<MuteRules> =
    client.user
        .getAccountData<PushRulesEventContent>()
        .map { rules ->
            val global = rules?.global
            // A room rule suppresses ordinary notifications and leaves higher-priority mentions intact.
            val mentionsOnly =
                global
                    ?.room
                    .orEmpty()
                    .filter { it.enabled && PushAction.Notify !in it.actions }
                    .map { it.roomId.full }
            val off =
                global
                    ?.override
                    .orEmpty()
                    .filter { it.enabled && PushAction.Notify !in it.actions }
                    .mapNotNull { rule ->
                        val match = rule.conditions?.singleOrNull() as? PushCondition.EventMatch
                        match?.pattern?.takeIf { match.key == "room_id" }
                    }
            MuteRules(mentionsOnly.toSet(), off.toSet())
        }.distinctUntilChanged()

private data class MuteRules(
    val mentionsOnly: Set<String>,
    val off: Set<String>,
)
