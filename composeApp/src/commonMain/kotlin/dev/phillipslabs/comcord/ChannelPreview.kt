package dev.phillipslabs.comcord

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.clientserverapi.model.room.GetEvents
import de.connect2x.trixnity.core.ErrorResponse
import de.connect2x.trixnity.core.MatrixServerException
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.m.room.Membership
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.messenger.MatrixClients
import de.connect2x.trixnity.messenger.MatrixMessenger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val PREVIEW_EVENT_LIMIT = 30L

/** A visitor does not create a Timeline VM, composer or read receipt. */
@Composable
internal fun ChannelPreview(
    channel: RoomUi,
    summary: ChannelPreviewSummary,
    store: AccountStore,
    messenger: MatrixMessenger,
    modifier: Modifier = Modifier,
) {
    val client = messenger.di.get<MatrixClients>().value[UserId(store.state.value.accountId)] ?: return
    val roomId = remember(channel.id) { RoomId(channel.id) }
    val history =
        if (summary.worldReadable) {
            val loaded by produceState<Result<List<PreviewMessage>>?>(null, client, roomId) {
                value = client.loadPreviewHistory(roomId)
            }
            loaded
        } else {
            null
        }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Channel Preview", color = TextMuted, style = MaterialTheme.typography.labelLarge)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RoomAvatar(channel, store)
                Text(channel.name, style = MaterialTheme.typography.titleLarge)
            }
        }
        summary.topic?.let { topic -> item { Text(topic) } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                summary.memberCount?.let { count ->
                    Text(if (count == 1L) "1 member" else "$count members", color = TextMuted)
                }
                Text(summary.joinRule, color = TextMuted)
            }
        }
        item { JoinChannel(client, roomId, summary) }
        if (summary.worldReadable) {
            previewHistoryItems(history)
        }
    }
}

private enum class PreviewJoinState { Ready, Joining, Failed, Denied }

@Composable
private fun JoinChannel(
    client: MatrixClient,
    roomId: RoomId,
    summary: ChannelPreviewSummary,
) {
    val scope = rememberCoroutineScope()
    val room by remember(client, roomId) { client.room.getById(roomId) }.collectAsState(null)
    var status by remember { mutableStateOf(PreviewJoinState.Ready) }
    val membership = room?.membership
    val unavailable =
        membership == Membership.BAN ||
            (membership != Membership.INVITE && (!summary.canJoin || status == PreviewJoinState.Denied))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            enabled = !unavailable && membership != Membership.JOIN && status != PreviewJoinState.Joining,
            onClick = {
                status = PreviewJoinState.Joining
                scope.launch {
                    // The directory will replace this preview when sync confirms the membership.
                    val result = client.api.room.joinRoom(roomId, summary.via.takeIf { it.isNotEmpty() })
                    val failure = result.exceptionOrNull()
                    if (failure is CancellationException) throw failure
                    if (failure != null) {
                        status =
                            if ((failure as? MatrixServerException)?.errorResponse is ErrorResponse.Forbidden) {
                                PreviewJoinState.Denied
                            } else {
                                PreviewJoinState.Failed
                            }
                    }
                }
            },
        ) {
            Text(if (status == PreviewJoinState.Joining) "Joining…" else "Join")
        }
        when {
            membership == Membership.BAN -> {
                Text("Ask an admin about access to this Channel.", color = TextMuted)
            }

            unavailable -> {
                Text("Ask an admin for an invite to join.", color = TextMuted)
            }

            status == PreviewJoinState.Failed -> {
                Text(
                    "Could not join. Check your connection and try again.",
                    color = TextMuted,
                )
            }
        }
    }
}

private fun LazyListScope.previewHistoryItems(history: Result<List<PreviewMessage>>?) {
    item { Text("Recent messages", style = MaterialTheme.typography.titleMedium) }
    val messages = history?.getOrNull().orEmpty()
    when {
        history == null -> {
            item { Text("Loading recent messages…", color = TextMuted) }
        }

        history.isFailure -> {
            item { Text("Recent messages are unavailable.", color = TextMuted) }
        }

        messages.isEmpty() -> {
            item { Text("No recent messages are available.", color = TextMuted) }
        }

        else -> {
            items(messages, key = { it.id }) { message ->
                Column {
                    Text(message.sender, color = TextMuted, style = MaterialTheme.typography.labelMedium)
                    Text(message.body)
                }
            }
        }
    }
}

private data class PreviewMessage(
    val id: String,
    val sender: String,
    val body: String,
)

private suspend fun MatrixClient.loadPreviewHistory(roomId: RoomId): Result<List<PreviewMessage>> =
    api.baseClient
        .request(GetEvents(roomId, dir = GetEvents.Direction.BACKWARDS, limit = PREVIEW_EVENT_LIMIT))
        .map { response ->
            response.chunk.orEmpty().asReversed().mapNotNull { event ->
                val message = event.content as? RoomMessageEventContent
                message?.let { PreviewMessage(event.id.full, event.sender.full, it.body) }
            }
        }
