# Joinable Channels and Channel Preview (#9)

Comcord adds Channels exposed by the Matrix hierarchy to the existing Server
and Category lists. Joined state from sync takes precedence over discovered
metadata. An unjoined Category can group Channels without becoming a Server on
the Rail. Joinable Channels stay outside the built-in Views and unread totals.

The preview shows the hierarchy summary and requests recent messages through
Trixnity only when the hierarchy reports world-readable history. The
homeserver still checks access to each message. Explicit Join uses the SDK
with the child link's routing hints. The selected Channel opens the existing
Messenger timeline when sync confirms membership. Opening a preview never
starts a composer or writes read receipts.

Messenger 4.12.1 has no read-only timeline preview. Its join confirmation VM
can depend on the room-summary endpoint, which returned `M_UNRECOGNIZED` on the
isolated Synapse 1.149.1 fixture. Synapse can also withhold private children
from the hierarchy even when their links are visible. Where the homeserver
withholds metadata, Comcord cannot reliably identify the child as a Channel
or a Category. When a restricted Channel is visible, the preview can show its
details and explain why Join is disabled.

The FakeMatrixSource test covers listing, unread exclusion, and selection.
The isolated Synapse Compose test covers a visible unjoined Category,
world-readable and members-only history, a disabled Join action, and the
transition to the production timeline after explicit Join.
