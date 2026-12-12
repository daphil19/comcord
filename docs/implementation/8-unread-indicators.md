# Unread Indicators and Mention Badges (#8)

Comcord derives the Rail and Channel List from one Account-scoped directory.
Each Server or View counts a conversation once, including Channels reachable
through multiple Categories. Shared Channels use the same synced state in every
Server. Joinable Channels are outside the joined snapshot. Mentions-only Matrix
room rules mute the dot and keep highlights. A room-scoped override that turns
notifications fully off suppresses both indicators.

## Messenger integration

The selected, foreground Channel opens at the latest messages after Messenger
restores its read anchor. In the manual viewport, Comcord calls Messenger
4.12.1's `markAsRead` when the newest synced message at the live edge is visible
in a focused window. The viewport can report a visible message while the SDK
still waits for a scroll acknowledgement. If Messenger already opened at the
live edge, Comcord skips a duplicate jump to the same event. Reading older
history keeps newer messages unread. Messenger owns writing and comparing read
markers. Compact navigation and
backgrounding still dispose the timeline when it is hidden.

Trixnity Client 5.12.2 does not calculate local highlights in a never-read
room. Comcord listens for the homeserver's highlight count on the existing
sync and takes one bounded, filtered snapshot to cover restored Accounts
resuming from a saved sync token. That request does not advance the token or
mark the Account online. Encrypted Channels can also contribute local
highlights from the SDK notification store.

## Verification

The common fake-source scenarios cover duplicate links, shared read state,
muted Channels, Joinable Channels, and rollups for Servers, All Rooms, and
Orphan Rooms. The isolated Synapse scenarios exercise production timeline read
wiring and check that a hidden or unrelated Channel stays unread. They also
verify that a Channel set to mentions-only displays and clears its badge.

A manual Wasm check with isolated Synapse restored the Account and displayed
a plain unread dot in one Channel and a dot with one mention in another.
Opening the mentioned Channel cleared its badge and the badges on the Server
and All Rooms, while the unrelated Channel and both rolled-up dots stayed
unread. Opening the remaining Channel cleared both dots. A later mention
recreated the badge while the other Channel remained selected.

```sh
./gradlew verifyJvmDev
./gradlew :composeApp:matrixSmokeTest -PmatrixWorkflowsOnly=true --tests '*ChannelUnreadSmokeTest'
```
