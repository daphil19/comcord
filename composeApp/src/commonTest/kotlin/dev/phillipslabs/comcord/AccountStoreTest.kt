package dev.phillipslabs.comcord

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AccountStoreTest {
    @Test
    fun joinableChannelsStayInTheirServerAndSelectionBecomesJoinedAfterSync() =
        runTest {
            val source = FakeMatrixSource("alice")
            val store = AccountStore(source, backgroundScope)
            val preview =
                RoomUi(
                    "preview",
                    "Preview",
                    unread = true,
                    mentionCount = 2,
                    preview = ChannelPreviewSummary(joinRule = "Public"),
                )
            val muted = RoomUi("muted", "Muted", muted = true)
            val server = SpaceSnapshot("server", "Server", listOf(SpaceChild("muted"), SpaceChild("category")))
            val category = SpaceSnapshot("category", "Category", listOf(SpaceChild("preview")))
            val snapshot =
                MatrixDirectory(
                    channels = listOf(muted),
                    spaces = listOf(server),
                    joinableChannels = listOf(preview),
                    discoverableSpaces = listOf(category),
                )
            source.emitSnapshot(snapshot)
            runCurrent()

            val allRooms = store.state.value
            assertEquals(listOf(RailDestinationUi("server", "Server")), allRooms.directory.servers)
            assertEquals(listOf(muted), allRooms.rooms)
            store.selectRoom(preview.id)
            assertNull(store.state.value.selectedRoom)

            store.selectServer(server.id)
            val serverState = store.state.value
            assertEquals(listOf(muted), serverState.uncategorizedChannels)
            assertEquals(listOf(CategoryUi(category.id, category.name, listOf(preview))), serverState.categories)
            store.selectRoom(preview.id)
            assertEquals(preview, store.state.value.selectedRoom)

            val joined = RoomUi("preview", "Joined")
            source.emitSnapshot(snapshot.copy(channels = listOf(muted, joined)))
            runCurrent()

            val joinedState = store.state.value
            assertEquals(joined, joinedState.selectedRoom)
            assertEquals(listOf(CategoryUi(category.id, category.name, listOf(joined))), joinedState.categories)
        }

    @Test
    fun sharedUnreadChannelUpdatesBothServersAndAllRooms() =
        runTest {
            val source = FakeMatrixSource("alice")
            val store = AccountStore(source, backgroundScope)
            val channel = RoomUi("shared", "Shared", unread = true, mentionCount = 2)
            val snapshot =
                MatrixDirectory(
                    channels = listOf(channel),
                    spaces =
                        listOf(
                            SpaceSnapshot("one", "One", listOf(SpaceChild("shared"), SpaceChild("category"))),
                            SpaceSnapshot("category", "Category", listOf(SpaceChild("shared"))),
                            SpaceSnapshot("two", "Two", listOf(SpaceChild("shared"))),
                        ),
                )
            source.emitSnapshot(snapshot)
            runCurrent()

            val destinations = setOf("one", "two", ALL_ROOMS_VIEW_ID)
            assertEquals(
                destinations.associateWith { UnreadIndicators(dot = true, mentions = 2) },
                store.state.value.destinations
                    .filter { it.id in destinations }
                    .associate { it.id to it.unreadIndicators },
            )
            store.selectServer("two")
            assertEquals(
                UnreadIndicators(dot = true, mentions = 2),
                store.state.value.rooms
                    .single()
                    .unreadIndicators,
            )

            source.emitSnapshot(snapshot.copy(channels = listOf(channel.copy(unread = false, mentionCount = 0))))
            runCurrent()
            assertTrue(
                store.state.value.destinations
                    .all { it.unreadIndicators == UnreadIndicators() },
            )
            assertEquals(
                UnreadIndicators(),
                store.state.value.rooms
                    .single()
                    .unreadIndicators,
            )
        }

    @Test
    fun mutedChannelContributesMentionsWithoutLightingItsServerOrOrphanView() =
        runTest {
            val source = FakeMatrixSource("alice")
            val store = AccountStore(source, backgroundScope)
            val muted = RoomUi("muted", "Muted", unread = true, mentionCount = 2, muted = true)
            val orphan = RoomUi("orphan", "Orphan", unread = true, mentionCount = 1, muted = true)
            source.emitSnapshot(
                MatrixDirectory(
                    channels = listOf(muted, orphan),
                    spaces =
                        listOf(
                            SpaceSnapshot("server", "Server", listOf(SpaceChild("muted"), SpaceChild("joinable"))),
                            SpaceSnapshot("joinable-only", "Joinable only", listOf(SpaceChild("joinable"))),
                        ),
                ),
            )
            runCurrent()

            assertEquals(
                mapOf(
                    DIRECT_MESSAGES_VIEW_ID to UnreadIndicators(),
                    ALL_ROOMS_VIEW_ID to UnreadIndicators(mentions = 3),
                    ORPHAN_ROOMS_VIEW_ID to UnreadIndicators(mentions = 1),
                    "server" to UnreadIndicators(mentions = 2),
                    "joinable-only" to UnreadIndicators(),
                ),
                store.state.value.destinations
                    .associate { it.id to it.unreadIndicators },
            )
            store.selectServer("server")
            assertEquals(
                UnreadIndicators(mentions = 2),
                store.state.value.rooms
                    .single()
                    .unreadIndicators,
            )
        }

    @Test
    fun roomListFollowsTheAccountSource() =
        runTest {
            val source = FakeMatrixSource("@alice:localhost")
            val store = AccountStore(source, backgroundScope)
            runCurrent()

            source.emitSnapshot(
                MatrixDirectory(
                    channels = listOf(RoomUi("!lobby:localhost", "Lobby")),
                    syncStateLabel = "Synced",
                ),
            )
            runCurrent()

            assertEquals("@alice:localhost", store.state.value.accountId)
            assertEquals(listOf(RoomUi("!lobby:localhost", "Lobby")), store.state.value.rooms)
            assertEquals("Synced", store.state.value.directory.syncStateLabel)
        }

    @Test
    fun selectionUsesRoomIdentityAndTracksRenames() =
        runTest {
            val source = FakeMatrixSource("@alice:localhost")
            val store = AccountStore(source, backgroundScope)
            source.emitSnapshot(directory(RoomUi("!one:localhost", "Lobby"), RoomUi("!two:localhost", "Lobby")))
            runCurrent()
            store.selectRoom("!two:localhost")
            assertEquals(
                "!two:localhost",
                store.state.value.selectedRoom
                    ?.id,
            )

            source.emitSnapshot(directory(RoomUi("!two:localhost", "Renamed")))
            runCurrent()
            assertEquals(
                "Renamed",
                store.state.value.selectedRoom
                    ?.name,
            )
            source.emitSnapshot(directory())
            runCurrent()
            assertNull(store.state.value.selectedRoomId)
        }

    @Test
    fun accountStoresKeepSelectionAndLogoutSeparate() =
        runTest {
            val alice = FakeMatrixSource("@alice:localhost")
            val bob = FakeMatrixSource("@bob:localhost")
            val aliceStore = AccountStore(alice, backgroundScope)
            val bobStore = AccountStore(bob, backgroundScope)
            alice.emitSnapshot(directory(RoomUi("!one:localhost", "Alice's room")))
            bob.emitSnapshot(directory(RoomUi("!two:localhost", "Bob's room")))
            runCurrent()
            aliceStore.selectRoom("!one:localhost")
            aliceStore.logout()
            runCurrent()
            assertTrue(alice.loggedOut)
            assertEquals(false, bob.loggedOut)
            assertNull(bobStore.state.value.selectedRoomId)
            assertEquals(
                listOf("Bob's room"),
                bobStore.state.value.rooms
                    .map { it.name },
            )
        }

    @Test
    fun removedServerFallsBackToAllRoomsAndUnknownSelectionsAreIgnored() =
        runTest {
            val source = FakeMatrixSource("@alice:localhost")
            val store = AccountStore(source, backgroundScope)
            source.emitSnapshot(
                directory().copy(
                    spaces = listOf(SpaceSnapshot("!space", "Space")),
                ),
            )
            runCurrent()
            store.selectServer("!space")
            assertEquals("!space", store.state.value.selectedServerId)
            source.emitSnapshot(directory())
            runCurrent()
            store.selectServer("unknown")
            store.selectRoom("unknown")
            assertEquals(ALL_ROOMS_VIEW_ID, store.state.value.selectedServerId)
            assertNull(store.state.value.selectedRoomId)
        }

    @Test
    fun leavingTheAccountStopsItsSourceCollection() =
        runTest {
            val source = FakeMatrixSource("@alice:localhost")
            val accountScope =
                CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext[Job]))
            val store = AccountStore(source, accountScope)
            runCurrent()
            accountScope.cancel()
            source.emitSnapshot(directory(RoomUi("!late:localhost", "Late update")))
            runCurrent()
            assertEquals(emptyList(), store.state.value.rooms)
        }

    @Test
    fun joinedSubspaceIsACategoryWithNestedChannels() =
        runTest {
            val source = FakeMatrixSource("@alice:localhost")
            val store = AccountStore(source, backgroundScope)
            source.emitSnapshot(
                MatrixDirectory(
                    channels = listOf(RoomUi("channel", "General")),
                    spaces =
                        listOf(
                            SpaceSnapshot("server", "Server", listOf(SpaceChild("category"))),
                            SpaceSnapshot("category", "Category", listOf(SpaceChild("deep"))),
                            SpaceSnapshot("deep", "Deep", listOf(SpaceChild("channel"))),
                        ),
                ),
            )
            runCurrent()
            assertEquals(
                listOf("server"),
                store.state.value.directory.servers
                    .map { it.id },
            )
            store.selectServer("server")
            assertEquals(
                listOf("channel"),
                store.state.value.categories
                    .single()
                    .channels
                    .map { it.id },
            )
        }

    @Test
    fun channelsFollowChildOrderThenNameAndAppearInEachServer() =
        runTest {
            val source = FakeMatrixSource("alice")
            val store = AccountStore(source, backgroundScope)
            source.emitSnapshot(
                MatrixDirectory(
                    channels =
                        listOf(
                            RoomUi("a", "Alpha"),
                            RoomUi("b", "Beta"),
                            RoomUi("c", "Charlie"),
                            RoomUi("d", "Delta"),
                        ),
                    spaces =
                        listOf(
                            SpaceSnapshot(
                                "one",
                                "One",
                                listOf(
                                    SpaceChild("a"),
                                    SpaceChild("c", "0"),
                                    SpaceChild("b", "0"),
                                    SpaceChild("d", "\n"),
                                ),
                            ),
                            SpaceSnapshot("two", "Two", listOf(SpaceChild("b"))),
                        ),
                ),
            )
            runCurrent()
            store.selectServer("one")
            assertEquals(
                listOf("b", "c", "a", "d"),
                store.state.value.rooms
                    .map { it.id },
            )
            store.selectServer("two")
            assertEquals(
                listOf("b"),
                store.state.value.rooms
                    .map { it.id },
            )
        }

    @Test
    fun cyclesAndRepeatedDescendantsTerminateWithoutDuplicatingChannels() =
        runTest {
            val source = FakeMatrixSource("alice")
            val store = AccountStore(source, backgroundScope)
            source.emitSnapshot(
                MatrixDirectory(
                    channels = listOf(RoomUi("direct", "Direct"), RoomUi("nested", "Nested")),
                    spaces =
                        listOf(
                            SpaceSnapshot("root", "Root", listOf(SpaceChild("direct"), SpaceChild("category"))),
                            SpaceSnapshot(
                                "category",
                                "Category",
                                listOf(SpaceChild("deep"), SpaceChild("nested"), SpaceChild("direct")),
                            ),
                            SpaceSnapshot("deep", "Deep", listOf(SpaceChild("category"), SpaceChild("nested"))),
                            SpaceSnapshot("isolated-loop", "Loop", listOf(SpaceChild("isolated-loop"))),
                        ),
                ),
            )
            runCurrent()
            store.selectServer("root")
            assertEquals(
                listOf("root"),
                store.state.value.directory.servers
                    .map { it.id },
            )
            assertEquals(
                listOf("direct", "nested"),
                store.state.value.rooms
                    .map { it.id },
            )
            assertEquals(
                listOf("nested"),
                store.state.value.categories
                    .single()
                    .channels
                    .map { it.id },
            )
        }

    @Test
    fun categoryCollapseSurvivesServerSwitchesAndSyncButStaysWithItsAccount() =
        runTest {
            val source = FakeMatrixSource("alice")
            val store = AccountStore(source, backgroundScope)
            val otherAccount = AccountStore(FakeMatrixSource("bob"), backgroundScope)
            val snapshot =
                MatrixDirectory(
                    spaces =
                        listOf(
                            SpaceSnapshot("one", "One", listOf(SpaceChild("category"))),
                            SpaceSnapshot("category", "Category"),
                            SpaceSnapshot("two", "Two"),
                        ),
                )
            source.emitSnapshot(snapshot)
            runCurrent()
            store.selectServer("one")
            store.toggleCategory("category")
            store.selectServer("two")
            store.selectServer("one")
            source.emitSnapshot(snapshot.copy(syncStateLabel = "Synced"))
            runCurrent()
            assertEquals("one", store.state.value.selectedServerId)
            assertEquals(setOf("category"), store.state.value.collapsedCategoryIds)
            assertEquals(emptySet(), otherAccount.state.value.collapsedCategoryIds)
            store.toggleCategory("unknown")
            store.toggleCategory("category")
            assertEquals(emptySet(), store.state.value.collapsedCategoryIds)
        }

    @Test
    fun viewsSeparateDirectMessagesFromChannelsAndFindNestedOrphans() =
        runTest {
            val source = FakeMatrixSource("alice")
            val store = AccountStore(source, backgroundScope)
            val dm = RoomUi("dm", "Bob", avatarUrl = "mxc://localhost/bob")
            source.emitSnapshot(
                MatrixDirectory(
                    channels =
                        listOf(
                            RoomUi("dm", "Room name"),
                            RoomUi("group", "Group chat"),
                            RoomUi("nested", "Nested"),
                        ),
                    directMessages = listOf(dm),
                    spaces =
                        listOf(
                            SpaceSnapshot("server", "Server", listOf(SpaceChild("dm"), SpaceChild("category"))),
                            SpaceSnapshot("category", "Category", listOf(SpaceChild("nested"))),
                        ),
                ),
            )
            runCurrent()
            assertEquals(
                listOf("group", "nested"),
                store.state.value.rooms
                    .map { it.id },
            )
            store.selectServer(DIRECT_MESSAGES_VIEW_ID)
            assertEquals(listOf(dm), store.state.value.rooms)
            store.selectRoom("dm")
            assertEquals(dm, store.state.value.selectedRoom)
            source.emitSnapshot(source.directory.value.copy(syncStateLabel = "Synced"))
            runCurrent()
            assertEquals(DIRECT_MESSAGES_VIEW_ID, store.state.value.selectedServerId)
            store.selectServer(ORPHAN_ROOMS_VIEW_ID)
            assertEquals(
                listOf("group"),
                store.state.value.rooms
                    .map { it.id },
            )
            store.selectServer("server")
            assertEquals(
                listOf("nested"),
                store.state.value.rooms
                    .map { it.id },
            )
        }

    @Test
    fun hiddenViewsSurviveStoreRecreationAndCanBeRestoredPerAccount() =
        runTest {
            val source = FakeMatrixSource("alice")
            val store = AccountStore(source, backgroundScope)
            runCurrent()
            assertEquals(BUILT_IN_VIEWS, store.state.value.visibleViews)
            store.selectServer(DIRECT_MESSAGES_VIEW_ID)
            store.setViewHidden(DIRECT_MESSAGES_VIEW_ID, true)
            runCurrent()
            val restarted = AccountStore(source, backgroundScope)
            val bob = AccountStore(FakeMatrixSource("bob"), backgroundScope)
            runCurrent()
            assertEquals(
                listOf(ALL_ROOMS_VIEW_ID, ORPHAN_ROOMS_VIEW_ID),
                restarted.state.value.visibleViews
                    .map { it.id },
            )
            assertEquals(ALL_ROOMS_VIEW_ID, store.state.value.selectedServerId)
            restarted.selectServer(DIRECT_MESSAGES_VIEW_ID)
            assertEquals(ALL_ROOMS_VIEW_ID, restarted.state.value.selectedServerId)
            assertEquals(BUILT_IN_VIEWS, bob.state.value.visibleViews)
            restarted.setViewHidden(DIRECT_MESSAGES_VIEW_ID, false)
            runCurrent()
            assertEquals(BUILT_IN_VIEWS, restarted.state.value.visibleViews)
            BUILT_IN_VIEWS.forEach { restarted.setViewHidden(it.id, true) }
            runCurrent()
            assertEquals(emptyList(), restarted.state.value.visibleViews)
            assertNull(restarted.state.value.selectedServerId)
            restarted.setViewHidden(ORPHAN_ROOMS_VIEW_ID, false)
            runCurrent()
            assertEquals(ORPHAN_ROOMS_VIEW_ID, restarted.state.value.selectedServerId)
        }

    private fun directory(vararg rooms: RoomUi) =
        MatrixDirectory(
            channels = rooms.toList(),
            syncStateLabel = "Synced",
        )
}
