package dev.phillipslabs.comcord

/** Child links alone define membership. Each walk owns its visited set, so cycles terminate. */
internal fun MatrixDirectory.projectDirectory(): RoomDirectoryState {
    val spacesById = (discoverableSpaces + spaces).associateBy { it.id }
    val directIds = directMessages.mapTo(mutableSetOf()) { it.id }
    val joinedChannels = channels.filter { it.id !in directIds }
    val channelsById = (joinableChannels.filter { it.id !in directIds } + joinedChannels).associateBy { it.id }
    val nestedSpaceIds = spaces.flatMap { it.children }.map { it.id }.toSet()
    val servers = spaces.filter { it.id !in nestedSpaceIds }.sortedBy { it.name }
    val uncategorized =
        mutableMapOf(
            ALL_ROOMS_VIEW_ID to joinedChannels.sortedBy { it.name },
            DIRECT_MESSAGES_VIEW_ID to directMessages.sortedBy { it.name },
        )
    val categories = mutableMapOf<String, List<CategoryUi>>()
    for (server in servers) {
        val directChannels = server.children.orderedChannels(channelsById)
        uncategorized[server.id] = directChannels
        val included = directChannels.mapTo(mutableSetOf()) { it.id }
        categories[server.id] =
            server.children
                .sortedWith(childOrder { spacesById[it]?.name })
                .mapNotNull { link ->
                    val category = spacesById[link.id] ?: return@mapNotNull null
                    val descendants = mutableListOf<SpaceChild>()
                    val visited = mutableSetOf(server.id)
                    val pending = ArrayDeque<String>()
                    pending.add(category.id)
                    while (pending.isNotEmpty()) {
                        val id = pending.removeFirst()
                        if (visited.add(id)) {
                            val children = spacesById[id]?.children.orEmpty()
                            descendants.addAll(children.filter { it.id in channelsById })
                            pending.addAll(children.map { it.id }.filter { it in spacesById })
                        }
                    }
                    CategoryUi(
                        category.id,
                        category.name,
                        descendants.orderedChannels(channelsById).filter { included.add(it.id) },
                    )
                }
    }
    val containedIds =
        (servers.flatMap { uncategorized[it.id].orEmpty() } + categories.values.flatten().flatMap { it.channels })
            .mapTo(mutableSetOf()) { it.id }
    uncategorized[ORPHAN_ROOMS_VIEW_ID] = joinedChannels.filter { it.id !in containedIds }.sortedBy { it.name }
    return RoomDirectoryState(
        servers =
            servers.map { server ->
                val rooms = uncategorized[server.id].orEmpty() + categories[server.id].orEmpty().flatMap { it.channels }
                RailDestinationUi(server.id, server.name, rooms.aggregateUnreadIndicators())
            },
        channelsByServer = uncategorized,
        syncStateLabel = syncStateLabel,
        categoriesByServer = categories,
        viewIndicators =
            BUILT_IN_VIEWS.associate { view ->
                view.id to uncategorized[view.id].orEmpty().aggregateUnreadIndicators()
            },
    )
}

private fun List<RoomUi>.aggregateUnreadIndicators(): UnreadIndicators {
    val indicators = distinctBy { it.id }.map { it.unreadIndicators }
    return UnreadIndicators(dot = indicators.any { it.dot }, mentions = indicators.sumOf { it.mentions })
}

private const val MAX_CHILD_ORDER_LENGTH = 50

private fun SpaceChild.validOrder(): String? =
    order?.takeIf { value ->
        value.length <= MAX_CHILD_ORDER_LENGTH && value.all { it in ' '..'~' }
    }

private fun List<SpaceChild>.orderedChannels(channels: Map<String, RoomUi>): List<RoomUi> =
    sortedWith(childOrder { channels[it]?.name })
        .mapNotNull { channels[it.id] }
        .distinctBy { it.id }

private fun childOrder(name: (String) -> String?): Comparator<SpaceChild> =
    compareBy<SpaceChild> { it.validOrder() == null }
        .thenBy { it.validOrder() }
        .thenBy { name(it.id) }
        .thenBy { it.id }
