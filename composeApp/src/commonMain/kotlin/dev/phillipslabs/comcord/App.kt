package dev.phillipslabs.comcord

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import de.connect2x.trixnity.messenger.MatrixMessenger
import de.connect2x.trixnity.messenger.viewmodel.RootRouter
import de.connect2x.trixnity.messenger.viewmodel.RootViewModel
import de.connect2x.trixnity.messenger.viewmodel.connecting.AddMatrixAccountMethod
import de.connect2x.trixnity.messenger.viewmodel.connecting.AddMatrixAccountState
import de.connect2x.trixnity.messenger.viewmodel.connecting.AddMatrixAccountViewModel
import de.connect2x.trixnity.messenger.viewmodel.connecting.PasswordLoginViewModel
import de.connect2x.trixnity.messenger.viewmodel.initialsync.InitialSyncRouter
import org.jetbrains.compose.resources.decodeToImageBitmap

private val AppBg = Color(0xFF1A1D24)
private val ServerRailBg = Color(0xFF12141A)
private val ChannelPanelBg = Color(0xFF21252E)
private val ChatPanelBg = Color(0xFF2A2E38)
private val Accent = Color(0xFF4E69FF)
private val TextStrong = Color(0xFFE6E8EE)
internal val TextMuted = Color(0xFFA7ACB7)

@Composable
fun App(
    rootViewModel: RootViewModel,
    matrixMessenger: MatrixMessenger,
    modifier: Modifier = Modifier,
    onRetryInitialization: () -> Unit = {},
    foreground: Boolean = true,
) {
    val uiaState = rootViewModel.uiaStack.subscribeAsState()
    val stackState = rootViewModel.stack.subscribeAsState()
    val route = stackState.value.active.instance

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = AppBg,
            contentColor = TextStrong,
        ) {
            val uia = uiaState.value.active.instance
            if (uia !is de.connect2x.trixnity.messenger.viewmodel.uia.UiaRouter.Wrapper.None) {
                AuthenticationChallenge(uia)
            } else {
                when (route) {
                    is RootRouter.Wrapper.AddMatrixAccount -> {
                        AddMatrixAccountScreen(route.viewModel)
                    }

                    is RootRouter.Wrapper.PasswordLogin -> {
                        PasswordLoginScreen(route.viewModel)
                    }

                    is RootRouter.Wrapper.Main -> {
                        val initialSync by route.viewModel.initialSyncStack.subscribeAsState()
                        if (initialSync.active.instance is InitialSyncRouter.Wrapper.Sync) {
                            Column(
                                Modifier.fillMaxSize().padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text("Syncing your Account…", color = TextStrong)
                                Text(
                                    "If this takes too long, check your connection and retry. " +
                                        "Your saved Account is kept.",
                                    color = TextMuted,
                                )
                                Button(onClick = onRetryInitialization) { Text("Retry connection") }
                            }
                        } else {
                            ActiveAccountScreen(matrixMessenger, foreground)
                        }
                    }

                    is RootRouter.Wrapper.MatrixClientInitializationFailure -> {
                        InitializationFailureScreen(route.viewModel, onRetryInitialization)
                    }

                    is RootRouter.Wrapper.MatrixClientInitialization -> {
                        val status by route.viewModel.currentState.collectAsState()
                        CenterStatus(status.ifBlank { "Restoring Account…" })
                    }

                    else -> {
                        CenterStatus(routeStatus(route))
                    }
                }
            }
        }
    }
}

@Composable
private fun CenterStatus(status: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = status, color = TextStrong, fontSize = 18.sp)
    }
}

@Composable
private fun AddMatrixAccountScreen(viewModel: AddMatrixAccountViewModel) {
    val serverField by viewModel.serverUrl.collectAsState()
    val discoveryState by viewModel.serverDiscoveryState.collectAsState()

    val passwordMethod =
        (discoveryState as? AddMatrixAccountViewModel.ServerDiscoveryState.Success)
            ?.addMatrixAccountMethods
            ?.filterIsInstance<AddMatrixAccountMethod.Password>()
            ?.firstOrNull()

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Connect Matrix Account", color = TextStrong, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Choose a homeserver and continue with username/password login.",
            color = TextMuted,
        )

        OutlinedTextField(
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
            modifier = Modifier.fillMaxWidth(),
            value = serverField.text,
            onValueChange = { viewModel.serverUrl.update(it) },
            label = { Text("Homeserver URL") },
            singleLine = true,
        )

        Text(
            text =
                when (discoveryState) {
                    AddMatrixAccountViewModel.ServerDiscoveryState.Loading -> {
                        "Checking homeserver..."
                    }

                    is AddMatrixAccountViewModel.ServerDiscoveryState.Failure -> {
                        "Could not reach this Homeserver."
                    }

                    is AddMatrixAccountViewModel.ServerDiscoveryState.Success -> {
                        if (passwordMethod !=
                            null
                        ) {
                            "Homeserver ready"
                        } else {
                            "This homeserver does not offer password sign-in. Choose another Homeserver URL."
                        }
                    }

                    AddMatrixAccountViewModel.ServerDiscoveryState.None -> {
                        "Enter a homeserver"
                    }
                },
            color = TextMuted,
        )

        if (discoveryState is AddMatrixAccountViewModel.ServerDiscoveryState.Failure) {
            Text("Check the Homeserver URL and your connection, then retry.", color = TextMuted)
            Button(onClick = { viewModel.serverUrl.update(serverField.text) }) { Text("Retry discovery") }
        }

        Button(
            enabled = passwordMethod != null,
            onClick = {
                val method = passwordMethod ?: return@Button
                viewModel.selectAddMatrixAccountMethod(method)
            },
        ) {
            Text("Continue with Password")
        }
    }
}

@Composable
private fun PasswordLoginScreen(viewModel: PasswordLoginViewModel) {
    val usernameField by viewModel.username.collectAsState()
    val passwordField by viewModel.password.collectAsState()
    val canLogin by viewModel.canLogin.collectAsState()
    val loginState by viewModel.addMatrixAccountState.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Password Login", color = TextStrong, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(viewModel.serverUrl, color = TextMuted)

        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
            value = usernameField.text,
            onValueChange = { viewModel.username.update(it) },
            label = { Text("Username") },
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                ),
            singleLine = true,
        )
        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
            value = passwordField.text,
            onValueChange = { viewModel.password.update(it) },
            label = { Text("Password") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                ),
            singleLine = true,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = viewModel::back) { Text("Back") }
            Button(
                enabled = canLogin && loginState != AddMatrixAccountState.Connecting,
                onClick = viewModel::tryLogin,
            ) {
                Text("Log In")
            }
        }

        if (loginState is AddMatrixAccountState.Failure) {
            Text(
                "Check your username and password, then Log In again. Use Back to change Homeserver.",
                color = TextMuted,
            )
        }
        Text(
            text =
                when (loginState) {
                    AddMatrixAccountState.None -> {
                        ""
                    }

                    AddMatrixAccountState.Connecting -> {
                        "Connecting..."
                    }

                    AddMatrixAccountState.Success -> {
                        "Connected"
                    }

                    is AddMatrixAccountState.Failure -> {
                        "Could not sign in. Check your username, password, Homeserver and connection."
                    }
                },
            color = TextMuted,
        )
    }
}

@Composable
private fun ActiveAccountScreen(
    matrixMessenger: MatrixMessenger,
    foreground: Boolean,
) {
    val sources = remember(matrixMessenger) { matrixMessenger.accountSources() }
    val source by sources.collectAsState(initial = null)
    val accountSource = source
    if (accountSource == null) {
        CenterStatus("No active account")
    } else {
        key(accountSource) {
            val scope = rememberCoroutineScope()
            val store = remember(accountSource) { AccountStore(accountSource, scope) }
            ComcordAccountShell(store, matrixMessenger, foreground = foreground)
        }
    }
}

@Composable
internal fun ComcordAccountShell(
    store: AccountStore,
    messenger: MatrixMessenger,
    modifier: Modifier = Modifier,
    foreground: Boolean = true,
) {
    val state by store.state.collectAsState()
    var showChannels by remember { mutableStateOf(false) }
    var showMemberList by remember { mutableStateOf(false) }
    val joinedRoomId = state.selectedRoom?.takeIf { it.preview == null }?.id
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compact = maxWidth < 900.dp
        Row(modifier = Modifier.fillMaxSize()) {
            ServerRail(compact = compact, state = state, store = store)
            if (!compact) ChannelPanel(state, store)
            Column(Modifier.weight(1f)) {
                if (compact || state.selectedRoomId != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (compact) {
                            Button(onClick = { showChannels = !showChannels }) { Text("Channels and DMs") }
                        }
                        Spacer(Modifier.weight(1f))
                        if (joinedRoomId != null) {
                            Button(onClick = { showMemberList = !showMemberList }) {
                                Text(if (showMemberList) "Hide Member List" else "Show Member List")
                            }
                        }
                    }
                }
                if (compact && showChannels) {
                    ChannelPanel(state, store, onSelect = { showChannels = false })
                } else {
                    ChatPanel(
                        account = state,
                        store = store,
                        messenger = messenger,
                        foreground = foreground,
                    )
                }
            }
            if (showMemberList && joinedRoomId != null && foreground) {
                MemberList(messenger, state.accountId, joinedRoomId)
            }
        }
    }
}

@Composable
private fun ServerRail(
    compact: Boolean,
    state: AccountState,
    store: AccountStore,
) {
    Column(
        modifier =
            Modifier
                .fillMaxHeight()
                .width(if (compact) 56.dp else 72.dp)
                .background(ServerRailBg)
                .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        state.destinations.forEach { server ->
            val label =
                server.name
                    .split(' ')
                    .filter { it.isNotBlank() }
                    .take(2)
                    .joinToString("") { it.take(1) }
                    .uppercase()
            ServerDot(
                label = label,
                active = server.id == state.selectedServerId,
                description = server.name,
                unreadIndicators = server.unreadIndicators,
                onClick = { store.selectServer(server.id) },
            )
        }
        Spacer(Modifier.weight(1f))
        ViewVisibilityMenu(state, store)
        ServerDot(
            label = "LO",
            description = "Log out",
            active = false,
            onClick = store::logout,
        )
    }
}

@Composable
private fun ViewVisibilityMenu(
    state: AccountState,
    store: AccountStore,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ServerDot("V", false, "Show or hide Views") { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            BUILT_IN_VIEWS.forEach { view ->
                val visible = view.id !in state.hiddenViewIds
                DropdownMenuItem(
                    text = { Text(view.name) },
                    leadingIcon = { Checkbox(checked = visible, onCheckedChange = null) },
                    onClick = { store.setViewHidden(view.id, visible) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerDot(
    label: String,
    active: Boolean,
    description: String,
    unreadIndicators: UnreadIndicators = UnreadIndicators(),
    onClick: () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.End),
        tooltip = { PlainTooltip { Text(description) } },
        state = rememberTooltipState(),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .semantics { contentDescription = description }
                .unreadSemantics(unreadIndicators)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(if (active) 16.dp else 24.dp))
                    .background(if (active) Accent else Color(0xFF2A2D36)),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = label, color = TextStrong, fontWeight = FontWeight.Bold)
            }
            if (unreadIndicators.dot) {
                UnreadDot(Modifier.align(Alignment.CenterStart).offset(x = (-4).dp))
            }
            if (unreadIndicators.mentions > 0) {
                MentionBadge(unreadIndicators.mentions, Modifier.align(Alignment.BottomEnd).offset(x = 3.dp))
            }
        }
    }
}

@Composable
private fun ChannelPanel(
    state: AccountState,
    store: AccountStore,
    onSelect: () -> Unit = {},
) {
    val name = state.destinations.firstOrNull { it.id == state.selectedServerId }?.name ?: "Select a View or Server"
    val directMessages = state.selectedServerId == DIRECT_MESSAGES_VIEW_ID
    Column(
        modifier =
            Modifier
                .fillMaxHeight()
                .width(280.dp)
                .background(ChannelPanelBg)
                .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(name, color = TextStrong, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(8.dp))
        StatusBadge(state.directory.syncStateLabel)
        Spacer(modifier = Modifier.height(16.dp))
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            items(state.uncategorizedChannels.size) { index ->
                val channel = state.uncategorizedChannels[index]
                ChannelRow(
                    channel = channel,
                    selected = state.selectedRoomId == channel.id,
                    directMessage = directMessages,
                    store = store,
                    onSelect = onSelect,
                )
            }
            state.categories.forEach { category ->
                item(key = "category:${category.id}") {
                    val collapsed = category.id in state.collapsedCategoryIds
                    Text(
                        text = "${if (collapsed) "▸" else "▾"} ${category.name}",
                        color = TextMuted,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    store.toggleCategory(
                                        category.id,
                                    )
                                }.padding(vertical = 8.dp),
                    )
                }
                if (category.id !in state.collapsedCategoryIds) {
                    items(category.channels.size) { index ->
                        val channel = category.channels[index]
                        ChannelRow(channel, state.selectedRoomId == channel.id, false, store, onSelect)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(status: String) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF2D3340))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Accent),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = status, color = TextStrong, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ChannelRow(
    channel: RoomUi,
    selected: Boolean,
    directMessage: Boolean,
    store: AccountStore,
    onSelect: () -> Unit = {},
) {
    val unreadIndicators = channel.unreadIndicators
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .unreadSemantics(unreadIndicators)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) Color(0xFF343A47) else Color(0xFF2A2E37))
                .clickable {
                    store.selectRoom(channel.id)
                    onSelect()
                }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (directMessage) {
            RoomAvatar(channel, store)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = if (directMessage) channel.name else "#${channel.name}",
            color = if (channel.muted) TextMuted else TextStrong,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (channel.preview != null) {
            Spacer(Modifier.width(8.dp))
            Text("Joinable", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
        }
        if (unreadIndicators.dot) {
            Spacer(Modifier.width(8.dp))
            UnreadDot()
        }
        if (unreadIndicators.mentions > 0) {
            Spacer(Modifier.width(8.dp))
            MentionBadge(unreadIndicators.mentions)
        }
    }
}

@Composable
internal fun RoomAvatar(
    channel: RoomUi,
    store: AccountStore,
) {
    val bitmap by produceState<ImageBitmap?>(null, channel.avatarUrl, store) {
        value = null
        val url = channel.avatarUrl
        if (url != null) {
            val bytes = store.loadAvatar(url)
            value = bytes?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }
        }
    }
    Box(
        modifier = Modifier.size(28.dp).clip(CircleShape).background(Accent),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image == null) {
            Text(channel.name.take(1).uppercase(), color = TextStrong)
        } else {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun ChatPanel(
    account: AccountState,
    store: AccountStore,
    messenger: MatrixMessenger,
    foreground: Boolean,
) {
    val selected = account.selectedRoom
    val preview = selected?.preview
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(ChatPanelBg)
                .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        if (selected != null && preview != null) {
            if (foreground) {
                key(account.accountId, selected.id) {
                    ChannelPreview(selected, preview, store, messenger)
                }
            }
            return@Column
        }
        Text(
            text = selected?.name ?: "Select a Channel",
            color = TextStrong,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text("Synced rooms in view: ${account.rooms.size}", color = TextMuted)
        Spacer(modifier = Modifier.height(8.dp))
        Text("State: ${account.directory.syncStateLabel}", color = TextMuted)
        if (selected == null) {
            Text("Select a Channel or DM to read messages", color = TextMuted)
        } else if (foreground) {
            key(account.accountId, selected.id) {
                ChannelTimeline(
                    messenger,
                    account.accountId,
                    selected.id,
                    composerPlaceholder(account),
                    Modifier.weight(1f),
                )
            }
        }
    }
}

private fun routeStatus(route: RootRouter.Wrapper): String =
    when (route) {
        is RootRouter.Wrapper.AddMatrixAccount -> "Waiting for account setup"
        is RootRouter.Wrapper.Main -> "Connected"
        is RootRouter.Wrapper.MatrixClientInitialization -> "Initializing Matrix client"
        is RootRouter.Wrapper.MatrixClientInitializationFailure -> "Client initialization failed"
        RootRouter.Wrapper.None -> "Ready"
        is RootRouter.Wrapper.OAuth2AuthorizationCodeLogin -> "OAuth2 login available"
        is RootRouter.Wrapper.OAuth2DeviceAuthorizationLogin -> "OAuth2 device login available"
        is RootRouter.Wrapper.PasswordLogin -> "Password login required"
        is RootRouter.Wrapper.RegisterMatrixAccount -> "Registration available"
        is RootRouter.Wrapper.RemoveMatrixAccount -> "Removing account"
        is RootRouter.Wrapper.SSOLogin -> "SSO login available"
    }
