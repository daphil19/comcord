package dev.phillipslabs.comcord

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.clientserverapi.client.RoomApiClient
import de.connect2x.trixnity.clientserverapi.model.room.CreateRoom
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.InitialStateEvent
import de.connect2x.trixnity.core.model.events.m.room.CreateEventContent
import de.connect2x.trixnity.core.model.events.m.room.HistoryVisibilityEventContent
import de.connect2x.trixnity.core.model.events.m.room.Membership
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.core.model.events.m.space.ChildEventContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertNotEquals

class ChannelPreviewSmokeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun previewShowsOnlyVisibleHistoryAndJoinOpensTheProductionTimeline() =
        runBlocking {
            MessengerTimelineGate.start().use { fixture ->
                fixture.withSecondParticipant { bob ->
                    val preview = seedPreviewServer(fixture.client.api.room, bob.room)

                    compose.setContent { fixture.ProductionContent() }
                    compose.waitUntil(15_000) {
                        fixture.store.state.value.destinations.any {
                            it.id ==
                                preview.server.full
                        }
                    }
                    compose.onNodeWithContentDescription("Preview Server").performClick()
                    val joinableRow = hasText("#Open history") and hasText("Joinable")
                    compose.waitUntilExactlyOneExists(joinableRow, 15_000)
                    compose.onNodeWithText("#Discoverable Category").assertDoesNotExist()
                    assertMembersHistorySummary()
                    assertNotEquals(
                        Membership.JOIN,
                        fixture.client.room
                            .getById(preview.membersHistory)
                            .first()
                            ?.membership,
                    )

                    compose.onNodeWithText("#By invitation").performClick()
                    compose.onNodeWithText("Join").assertIsNotEnabled()
                    compose.onNodeWithText("Ask an admin for an invite to join.").assertIsDisplayed()

                    compose.onNodeWithText("#Open history").performClick()
                    compose.waitUntilExactlyOneExists(hasText("Public message"), 15_000)
                    compose.onNodeWithText("Join").assertIsEnabled()
                    assertNotEquals(
                        Membership.JOIN,
                        fixture.client.room
                            .getById(preview.openHistory)
                            .first()
                            ?.membership,
                    )

                    compose.onNodeWithText("Join").performClick()
                    compose.waitUntilExactlyOneExists(hasText("Message #Open history"), 15_000)
                    compose.onNodeWithText("Public message").assertIsDisplayed()
                    compose.onNodeWithText("Channel Preview").assertDoesNotExist()
                    compose.onNode(joinableRow).assertDoesNotExist()
                }
            }
        }

    private fun assertMembersHistorySummary() {
        compose.onNodeWithText("#Members history").performClick()
        compose.onNodeWithText("Channel Preview").assertIsDisplayed()
        compose.onNodeWithText("Topic for Members history").assertIsDisplayed()
        compose.onNodeWithText("1 member").assertIsDisplayed()
        compose.onNodeWithText("Public").assertIsDisplayed()
        compose.onNodeWithText("Members message").assertDoesNotExist()
    }

    private data class PreviewServer(
        val server: RoomId,
        val openHistory: RoomId,
        val membersHistory: RoomId,
    )

    private suspend fun seedPreviewServer(
        alice: RoomApiClient,
        bob: RoomApiClient,
    ): PreviewServer {
        val server =
            alice
                .createRoom(
                    name = "Preview Server",
                    creationContent = CreateEventContent(type = CreateEventContent.RoomType.Space),
                ).getOrThrow()
        val worldReadable = bob.seedPreviewChannel("Open history", "Public message", worldReadable = true)
        val joinedHistory = bob.seedPreviewChannel("Members history", "Members message")
        val privateChannel =
            bob.seedPreviewChannel(
                "By invitation",
                "Another public message",
                worldReadable = true,
                public = false,
            )
        val category =
            bob
                .createRoom(
                    name = "Discoverable Category",
                    preset = CreateRoom.Request.Preset.PUBLIC,
                    creationContent = CreateEventContent(type = CreateEventContent.RoomType.Space),
                ).getOrThrow()
        alice.linkChild(server, worldReadable)
        alice.linkChild(server, privateChannel)
        alice.linkChild(server, category)
        bob.linkChild(category, joinedHistory)
        return PreviewServer(server, worldReadable, joinedHistory)
    }

    private suspend fun RoomApiClient.seedPreviewChannel(
        name: String,
        message: String,
        worldReadable: Boolean = false,
        public: Boolean = true,
    ): RoomId {
        val room =
            createRoom(
                name = name,
                topic = "Topic for $name",
                preset = if (public) CreateRoom.Request.Preset.PUBLIC else CreateRoom.Request.Preset.PRIVATE,
                initialState =
                    if (worldReadable) {
                        listOf(
                            InitialStateEvent(
                                HistoryVisibilityEventContent(
                                    HistoryVisibilityEventContent.HistoryVisibility.WORLD_READABLE,
                                ),
                                "",
                            ),
                        )
                    } else {
                        null
                    },
            ).getOrThrow()
        val sent = sendMessageEvent(room, RoomMessageEventContent.TextBased.Text(message))
        check(sent.isSuccess) { "Could not seed message: ${sent.exceptionOrNull()}" }
        return room
    }

    private suspend fun RoomApiClient.linkChild(
        space: RoomId,
        child: RoomId,
    ) {
        val linked = sendStateEvent(space, ChildEventContent(via = setOf("localhost")), child.full)
        check(linked.isSuccess) { "Could not link Channel: ${linked.exceptionOrNull()}" }
    }
}
