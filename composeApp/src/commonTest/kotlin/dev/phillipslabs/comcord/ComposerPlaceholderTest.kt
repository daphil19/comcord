package dev.phillipslabs.comcord

import kotlin.test.Test
import kotlin.test.assertEquals

class ComposerPlaceholderTest {
    @Test
    fun channelPlaceholderUsesComcordChannelVocabulary() {
        val state =
            AccountState(
                accountId = "@alice:localhost",
                directory =
                    RoomDirectoryState(
                        servers = emptyList(),
                        channelsByServer = mapOf(ALL_ROOMS_VIEW_ID to listOf(RoomUi("!general", "general"))),
                        syncStateLabel = "Synced",
                    ),
                selectedRoomId = "!general",
            )

        assertEquals("Message #general", composerPlaceholder(state))
    }

    @Test
    fun directMessagePlaceholderOmitsChannelMarker() {
        val state =
            AccountState(
                accountId = "@alice:localhost",
                directory =
                    RoomDirectoryState(
                        servers = emptyList(),
                        channelsByServer = mapOf(DIRECT_MESSAGES_VIEW_ID to listOf(RoomUi("!dm", "Bob"))),
                        syncStateLabel = "Synced",
                    ),
                selectedRoomId = "!dm",
            )

        assertEquals("Message Bob", composerPlaceholder(state))
    }

    @Test
    fun noSelectionAsksTheUserToSelectAChannelOrDm() {
        val state = AccountState(accountId = "@alice:localhost")

        assertEquals("Select a Channel or DM", composerPlaceholder(state))
    }
}
