package dev.phillipslabs.comcord

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.messenger.viewmodel.room.timeline.elements.BaseTimelineElementHolderViewModel
import de.connect2x.trixnity.messenger.viewmodel.room.timeline.elements.TimelineElementHolderViewModel
import de.connect2x.trixnity.messenger.viewmodel.room.timeline.elements.message.RoomMessageTimelineElementViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class ChannelComposerSmokeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun productionComposerSendsAndReconcilesOneConfirmedMessage() =
        runBlocking {
            MessengerTimelineGate.start(gatedSends = true).use { fixture ->
                val probe = TimelineProbe(fixture.messenger)
                compose.setContent { fixture.ProductionContent() }
                awaitInitialTimeline(probe)
                compose.onNodeWithText("Message #Gate A").assertIsDisplayed()

                val sendGate = checkNotNull(fixture.sendGate)
                val body = "Production composer sending body"
                sendGate.holdNextSend()
                compose.onNodeWithTag("composer").performTextInput(body)
                compose.onNodeWithText("Send").performClick()
                compose.waitUntil(20_000) { sendGate.sendArrived && bodyCount(probe, body) == 1 }
                compose.onNodeWithText(body).assertIsDisplayed()
                compose.onNodeWithText("Sending").assertIsDisplayed()

                sendGate.releaseSend()
                compose.waitUntil(20_000) { confirmedBodyCount(probe, body) == 1 && bodyCount(probe, body) == 1 }
                compose.onNodeWithText(body).assertIsDisplayed()
                compose.onNodeWithText("Sending").assertDoesNotExist()
                compose.onNode(hasText("Sent") and hasAnyAncestor(hasAnyChild(hasText(body)))).assertIsDisplayed()
                assertTrue(currentElements(probe).none { it.sendError.value != null })
            }
        }

    @Test
    fun productionComposerShowsFailureAndRetriesWithoutDuplicates() =
        runBlocking {
            MessengerTimelineGate.start(gatedSends = true).use { fixture ->
                val probe = TimelineProbe(fixture.messenger)
                compose.setContent { fixture.ProductionContent() }
                awaitInitialTimeline(probe)

                val sendGate = checkNotNull(fixture.sendGate)
                val body = "Production composer retry body"
                sendGate.failSends(true)
                compose.onNodeWithTag("composer").performTextInput(body)
                compose.onNodeWithText("Send").performClick()
                compose.waitUntil(20_000) {
                    sendGate.sendArrived && bodyCount(probe, body) == 1
                }
                compose.onNodeWithTag("timeline").performScrollToNode(hasText(body))
                compose.onNodeWithText(body).assertIsDisplayed()
                compose.waitUntil(20_000) {
                    currentElements(probe).any { it.body() == body && it.sendError.value != null }
                }
                compose.onNodeWithTag("timeline").performScrollToNode(hasText("Failed to send", substring = true))
                compose.onNodeWithText("Failed to send", substring = true).assertIsDisplayed()
                compose.onNodeWithTag("timeline").performScrollToNode(hasText("Retry"))
                compose.onNodeWithText("Retry").assertIsDisplayed()

                sendGate.failSends(false)
                compose.onNodeWithText("Retry").performClick()
                compose.waitUntil(20_000) { confirmedBodyCount(probe, body) == 1 && bodyCount(probe, body) == 1 }
                compose.onNodeWithTag("timeline").performScrollToNode(hasText(body))
                compose.onNodeWithText(body).assertIsDisplayed()
                compose.onNodeWithText("Failed to send", substring = true).assertDoesNotExist()
                compose.onNode(hasText("Sent") and hasAnyAncestor(hasAnyChild(hasText(body)))).assertIsDisplayed()
                assertTrue(currentElements(probe).none { it.sendError.value != null })
            }
        }

    @Test
    fun roomSwitchesRestoreEachMessengerDraftIndependently() =
        runBlocking {
            MessengerTimelineGate.start().use { fixture ->
                val probe = TimelineProbe(fixture.messenger)
                compose.setContent { fixture.ProductionContent() }
                awaitInitialTimeline(probe)
                val draftA = "Draft for Channel A"
                val draftB = "Draft for Channel B"

                compose.onNodeWithTag("composer").performTextInput(draftA)
                compose.onNodeWithText("#Gate B").performClick()
                compose.waitUntil(30_000) { probe.sessions.size >= 2 && hasBody(probe, "Gate B message") }
                awaitDraft(fixture.client, fixture.roomA, draftA)

                compose.onNodeWithTag("composer").performTextInput(draftB)
                compose.onNodeWithText("#Gate A").performClick()
                compose.waitUntil(30_000) { probe.sessions.size >= 3 && hasBody(probe, "Gate A message 39") }
                awaitDraft(fixture.client, fixture.roomB, draftB)
                compose.onNodeWithTag("composer").assertTextEquals(draftA)

                compose.onNodeWithText("#Gate B").performClick()
                compose.waitUntil(30_000) { probe.sessions.size >= 4 && hasBody(probe, "Gate B message") }
                compose.onNodeWithTag("composer").assertTextEquals(draftB)
                Unit
            }
        }

    @Test
    fun composerMessageIsDeliveredToAnInvitedSecondUser() =
        runBlocking {
            MessengerTimelineGate.start().use { fixture ->
                val bob = fixture.inviteBobToRoom(fixture.roomA)
                assertNotSame(fixture.client, bob)
                val probe = TimelineProbe(fixture.messenger)
                compose.setContent { fixture.ProductionContent() }
                awaitInitialTimeline(probe)

                val body = "Production composer delivered to Bob"
                compose.onNodeWithTag("composer").performTextInput(body)
                compose.onNodeWithText("Send").performClick()
                compose.waitUntil(20_000) { confirmedBodyCount(probe, body) == 1 }
                fixture.awaitSyncedBody(bob, fixture.roomA, body)
                compose.onNodeWithTag("timeline").performScrollToNode(hasText(body))
                compose.onNodeWithText(body).assertIsDisplayed()
                Unit
            }
        }

    private fun awaitInitialTimeline(probe: TimelineProbe) {
        compose.waitUntil(30_000) {
            hasBody(probe, "Gate A message 39") &&
                probe.sessions
                    .lastOrNull()
                    ?.vm
                    ?.inputAreaViewModel
                    ?.isAllowedToSendMessages
                    ?.value == true
        }
    }

    private fun hasBody(
        probe: TimelineProbe,
        body: String,
    ) = bodyCount(probe, body) > 0

    private fun bodyCount(
        probe: TimelineProbe,
        body: String,
    ) = currentElements(probe).count { it.body() == body }

    private fun confirmedBodyCount(
        probe: TimelineProbe,
        body: String,
    ) = currentElements(probe).count {
        it is TimelineElementHolderViewModel && it.isByMe && it.isSent.value && it.body() == body
    }

    private fun currentElements(probe: TimelineProbe) =
        probe.sessions
            .lastOrNull()
            ?.vm
            ?.elements
            ?.value
            .orEmpty()

    private fun BaseTimelineElementHolderViewModel.body() =
        (element.value as? RoomMessageTimelineElementViewModel<*>)?.body

    private suspend fun awaitDraft(
        client: MatrixClient,
        roomId: RoomId,
        body: String,
    ) = withTimeout(20_000) {
        client.room.getDraftMessage(roomId).first {
            (it?.content as? RoomMessageEventContent.TextBased.Text)?.body == body
        }
    }
}
