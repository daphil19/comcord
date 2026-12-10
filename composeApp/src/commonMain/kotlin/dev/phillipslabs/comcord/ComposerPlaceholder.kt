package dev.phillipslabs.comcord

fun composerPlaceholder(state: AccountState): String {
    val selectedRoom = state.selectedRoom ?: return "Select a Channel or DM"
    val isDirectMessage =
        state.directory.channelsByServer[DIRECT_MESSAGES_VIEW_ID]
            .orEmpty()
            .any { it.id == selectedRoom.id }
    return if (isDirectMessage) "Message ${selectedRoom.name}" else "Message #${selectedRoom.name}"
}
