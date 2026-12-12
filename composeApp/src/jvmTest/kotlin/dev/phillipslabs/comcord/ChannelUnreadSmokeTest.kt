package dev.phillipslabs.comcord

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.connect2x.trixnity.clientserverapi.model.push.SetPushRule
import de.connect2x.trixnity.core.model.events.m.Mentions
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.core.model.push.PushRuleKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class ChannelUnreadSmokeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun viewingTheSelectedChannelClearsItsUnreadStateOnly() =
        runBlocking {
            MessengerTimelineGate.start().use { fixture ->
                fixture.withSecondParticipant { sender ->
                    sender.room
                        .sendMessageEvent(fixture.roomA, RoomMessageEventContent.TextBased.Text("Background message"))
                        .getOrThrow()
                    sender.room
                        .sendMessageEvent(
                            fixture.roomB,
                            RoomMessageEventContent.TextBased.Text(
                                "Selected mention",
                                mentions = Mentions(users = setOf(fixture.client.userId)),
                            ),
                        ).getOrThrow()

                    fixture.store.awaitState { state ->
                        state.indicatorsFor(fixture.roomA.full) == UnreadIndicators(dot = true) &&
                            state.indicatorsFor(fixture.roomB.full) == UnreadIndicators(dot = true, mentions = 1)
                    }
                    fixture.store.selectRoom(fixture.roomB.full)
                    fixture.productionForeground = false
                    compose.setContent { fixture.ProductionContent() }

                    val unreadMention =
                        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Unread messages, 1 mention")
                    compose.onNode(hasText("#Gate B") and unreadMention).assertIsDisplayed()
                    compose.onNode(hasContentDescription("All Rooms") and unreadMention).assertIsDisplayed()

                    compose.runOnIdle { fixture.productionForeground = true }
                    compose.waitUntil(15_000) {
                        fixture.store.state.value
                            .indicatorsFor(fixture.roomB.full) == UnreadIndicators()
                    }

                    val unreadDot =
                        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Unread messages")
                    compose.onNode(hasContentDescription("All Rooms") and unreadDot).assertIsDisplayed()
                    assertEquals(
                        UnreadIndicators(dot = true),
                        fixture.store.state.value
                            .indicatorsFor(fixture.roomA.full),
                    )
                    compose.onNodeWithText("#Gate A").performClick()
                    compose.waitUntil(15_000) {
                        fixture.store.state.value
                            .indicatorsFor(fixture.roomA.full) == UnreadIndicators()
                    }
                }
            }
        }

    @Test
    fun mentionsOnlyChannelSuppressesTheDotAndClearsItsBadgeWhenViewed() =
        runBlocking {
            MessengerTimelineGate.start().use { fixture ->
                fixture.withSecondParticipant { sender ->
                    fixture.client.api.push
                        .setPushRule(
                            "global",
                            PushRuleKind.ROOM,
                            fixture.roomB.full,
                            SetPushRule.Request(actions = emptySet()),
                        ).getOrThrow()
                    fixture.store.awaitState { state -> state.rooms.any { it.id == fixture.roomB.full && it.muted } }
                    sender.room
                        .sendMessageEvent(
                            fixture.roomB,
                            RoomMessageEventContent.TextBased.Text(
                                "Muted mention",
                                mentions = Mentions(users = setOf(fixture.client.userId)),
                            ),
                        ).getOrThrow()

                    fixture.store.awaitState { state ->
                        state.indicatorsFor(fixture.roomB.full) == UnreadIndicators(mentions = 1)
                    }
                    // The other Channel remains selected while the mention badge is visible.
                    compose.setContent { fixture.ProductionContent() }
                    val mentionOnly = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 mention")
                    compose.onNode(hasText("#Gate B") and mentionOnly).assertIsDisplayed()

                    compose.onNodeWithText("#Gate B").performClick()
                    compose.waitUntil(15_000) {
                        fixture.store.state.value
                            .indicatorsFor(fixture.roomB.full) == UnreadIndicators()
                    }
                }
            }
        }

    private fun AccountState.indicatorsFor(id: String): UnreadIndicators? =
        rooms.firstOrNull { it.id == id }?.unreadIndicators

    private suspend fun AccountStore.awaitState(predicate: (AccountState) -> Boolean) {
        checkNotNull(withTimeoutOrNull(15_000) { state.first(predicate) }) { "Observed Channels: ${state.value.rooms}" }
    }
}
