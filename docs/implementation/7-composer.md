# Composer, drafts and send status (#7)

Implemented on main after `27e1aab`. Messenger 4.12.1 is unchanged.

## Ownership

Following [ADR 0005](../adr/0005-messenger-first-matrix-workflows.md), the
production `ChannelTimeline` and `ChannelComposer` bind Messenger's room-scoped
`TimelineViewModel.inputAreaViewModel` directly. No composer text, draft,
outbox or send state is added to `AccountStore` or `MatrixSource`.

- **Sending** uses `InputAreaViewModel.sendMessage`. With Messenger's default
  `enableMessageDrafts`, it saves the final text as the room draft and calls
  `room.sendDraftMessage`. The outbox element shows up immediately and is
  reconciled by the SDK when the homeserver confirms it.
- **Send permission** comes from the SDK's `isAllowedToSendMessages`. The text
  field and Send button are disabled when it is false; Send also requires
  `isSendEnabled`.
- **Status** comes from each holder's `isSent` and `sendError` flows. An SDK
  error is shown as `Failed to send: <SDK error>` (the SDK text is localized and
  shown unchanged), with Retry when `OutboxElementHolderViewModel.canRetrySend` is
  true. Only an unsent outbox element without an error shows `Sending`. Messages
  from the Active Account show `Sent` once Messenger confirms them; other
  senders do not get outgoing status labels.
- **Drafts** are Messenger's per-room drafts, stored in the Account's
  `MatrixClient` repository. The VM loads the draft when it is created, saves
  changes after a 2-second debounce, and saves again when its lifecycle is
  destroyed. Because the store belongs to the Account's client, #12 can keep
  drafts across Account switching without a Comcord draft store.

The composer accepts multiline text. Comcord's manual viewport records the latest
outgoing key when Send is clicked and reveals the new SDK-owned outgoing element
when it appears. This keeps sending, failure and confirmation visible without
requiring a manual scroll; it does not add a second outbox or message store.

The room lifecycle is unchanged from #6: selection and foreground composition
own one SDK context, and leaving the room destroys it, which triggers the draft
save. Replies, edits, attachments, mentions UI and the SDK's back, settings and
profile callbacks remain out of scope.

## Comcord policy

`composerPlaceholder(AccountState)` keeps Comcord's vocabulary: `Message #name`
for a Channel and `Message name` for a DM (a room in the Direct Messages View
projection). With nothing selected it returns `Select a Channel or DM`.
`ComposerPlaceholderTest` covers all three cases in common tests.

## Verification

- Red: `ComposerPlaceholderTest` failed to compile before
  `composerPlaceholder` existed; green afterwards.
- The new `Sent` assertion failed before confirmation rendering existed. Removing
  test-driven scrolling then failed to find the outgoing body; after binding the
  local-send viewport request, the same scenario passes without scrolling.
- `ChannelComposerSmokeTest` (4 passing cases) drives the production
  `ComcordAccountShell` against an isolated Synapse, using `TimelineProbe` and `SendFaultProxy` at the HTTP
  boundary:
  - a held send reveals the body with `Sending` without test-driven scrolling;
    after release there is exactly one confirmed `isByMe`/`isSent` element with
    visible `Sent` confirmation;
  - a controlled `M_FORBIDDEN` failure shows `Failed to send` and Retry; once
    the fault is removed, Retry confirms one element with visible `Sent`, no
    error or duplicate;
  - drafts typed in Channels A and B are restored independently after A→B→A→B
    switches, and each is read back from `client.room.getDraftMessage`
    (Account-scoped storage);
  - Bob is invited to Channel A and joins; a message sent from the composer is
    observed in Bob's own synced client.
- `ChannelTimelineSmokeTest` (6 cases) still passes. Because the composer takes
  space from the viewport, this deliberately changes #6's initial visibility
  assertion: the check now scrolls to the latest loaded message instead of
  expecting it to be visible without scrolling. Diagnostics
  showed Messenger had loaded messages 32–39 with no pending scroll target, so
  data and paging were unaffected.
- The Member List scenario also waits for loaded history and scrolls before its
  layout/lifetime assertions, because the composer reduces the initial viewport.
  The full-suite run exposed this assumption; its role, width and VM-identity
  checks remain unchanged.
- Inspected desktop Compose captures at 480 dp and wide layouts: composer, Send
  control and `Sent` labels render. These are fixture captures, not native host
  lifecycle observations. Interactive hot reload was disconnected.
- The final complete `:composeApp:matrixSmokeTest` passes: 18 passed, with only
  the opt-in `PlatformGateHostSmokeTest` skipped (19 total, zero failures/errors).
  All four `MessengerOutboxGateSmokeTest` cases pass; the older #6 encryption
  timeout did not reproduce in this checkout. The initial full run exposed the
  Member List viewport assumption above; after its setup correction, the full
  Matrix suite was rerun successfully.
- `./gradlew verifyJvmDev` passes (ktlint, Detekt, JVM/Android host tests).
- `./gradlew buildDev` passes, including JVM (17 tests), Android host, JS
  browser, Wasm browser and iOS simulator tests (15 each; no failures or skips).
  Its `assembleDev` tasks also pass: desktop JAR, Android debug APK, JS, the linked
  and validated Wasm application, and the iOS simulator debug framework.

Reproduce the workflow tests with:

```sh
./gradlew :composeApp:matrixSmokeTest --tests '*ChannelComposerSmokeTest' --tests '*ChannelTimelineSmokeTest'
```

## Not verified

Runtime behavior on Android, browser and iOS was not checked manually: those
targets compile and link, but sending, draft
restoration and lifecycle saves were observed only on desktop JVM.

Additional coverage gaps: client recreation and Account switching (#12),
composer draft retention across foreground/background room lifetime, network
errors and timeouts (the controlled
failure here is `M_FORBIDDEN`), the debounced draft save (the test observes save on
room destruction), and the disabled composer when sending is forbidden. These
are not established by the current smoke scenarios.

## Review

Independent standards and spec reviews used handoff base `27e1aab`. The standards
review's duplicate Bob-client setup was extracted into `createBobClient`; the spec
review's outgoing-viewport finding is covered by the red/green scenario above.
Re-review found no remaining documented standards violations, material smells or
source/spec defects. Runtime coverage limits above remain explicit.
