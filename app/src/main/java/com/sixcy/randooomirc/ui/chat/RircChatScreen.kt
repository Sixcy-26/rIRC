package com.sixcy.randooomirc.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sixcy.randooomirc.R
import com.sixcy.randooomirc.ui.auth.RircBackupReminderBanner
import com.sixcy.randooomirc.ui.model.ChatTab
import com.sixcy.randooomirc.ui.model.ChatTabType
import com.sixcy.randooomirc.ui.model.ChatUser
import com.sixcy.randooomirc.ui.model.ConnectionState
import com.sixcy.randooomirc.ui.model.RircChatRow
import com.sixcy.randooomirc.ui.model.RircUiState
import com.sixcy.randooomirc.ui.model.UserRole
import coil.compose.AsyncImage
import com.sixcy.randooomirc.ui.theme.IrcMonospaceSmallStyle
import com.sixcy.randooomirc.ui.theme.IrcMonospaceTextStyle
import com.sixcy.randooomirc.ui.theme.RIRCTheme
import com.sixcy.randooomirc.ui.theme.RircBorder
import com.sixcy.randooomirc.ui.theme.RircMuted
import com.sixcy.randooomirc.ui.theme.RircNavy
import com.sixcy.randooomirc.ui.theme.RircNavyDark
import com.sixcy.randooomirc.ui.theme.RircOffWhite
import com.sixcy.randooomirc.ui.theme.RircRed
import com.sixcy.randooomirc.ui.theme.RircWhite

private val StatusConnectedColor = Color(0xFF22C55E)
private val StatusConnectingColor = Color(0xFFF59E0B)

@Composable
fun RircChatRoute(
    viewModel: RircViewModel,
    onPickAvatar: () -> Unit = {},
    onPickChatMedia: () -> Unit = {},
    onOpenMedia: (String) -> Unit = {},
    onCloseMediaViewer: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onClosePrivacy: () -> Unit = {},
    onLogoutSwitchAccount: () -> Unit = {},
    onClearLocalMediaCache: () -> Unit = {},
    onToggleNotifEnabled: () -> Unit = {},
    onToggleNotifSound: () -> Unit = {},
    onToggleNotifVibrate: () -> Unit = {},
    onToggleNotifCuyVibrate: () -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    onOpenUpdateRelease: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    onCopyUpdateSha: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    RircChatScreen(
        state = state,
        onTabSelected = viewModel::onTabSelected,
        onToggleUserPanel = viewModel::onToggleUserPanel,
        onUserPanelVisible = viewModel::onUserPanelVisible,
        onInputChanged = viewModel::onInputChanged,
        onSend = viewModel::onSendMessage,
        onQuickCommand = viewModel::onQuickCommand,
        onCuyPing = viewModel::onCuyPing,
        onRetry = viewModel::onRetry,
        onDismissError = viewModel::onDismissError,
        onToggleDiagnostics = viewModel::onToggleDiagnostics,
        onDiagnosticsVisible = viewModel::onDiagnosticsVisible,
        onRequestSignerPubKey = viewModel::onRequestSignerPubKey,
        onDismissStatus = viewModel::onDismissStatus,
        onOpenBackup = viewModel::onOpenBackupScreen,
        onDismissBackupReminder = viewModel::onDismissBackupReminder,
        onOpenSettings = viewModel::onOpenSettings,
        onCloseSettings = viewModel::onCloseSettings,
        onOpenProfile = viewModel::onOpenProfileEditor,
        onCloseProfile = viewModel::onCloseProfileEditor,
        onProfileNickChange = viewModel::onProfileNickChange,
        onProfileLocationChange = viewModel::onProfileLocationChange,
        onSaveProfile = viewModel::onSaveProfile,
        onSelectUser = viewModel::onSelectUser,
        onDismissProfilePopup = viewModel::onDismissProfilePopup,
        onHideSelectedUser = viewModel::onHideSelectedUser,
        onDmSelectedUser = viewModel::onDmSelectedUser,
        onPickAvatar = onPickAvatar,
        onPickChatMedia = onPickChatMedia,
        onOpenPrivacy = viewModel::onOpenPrivacy,
        onClosePrivacy = viewModel::onClosePrivacy,
        onLogoutSwitchAccount = viewModel::onLogoutSwitchAccount,
        onClearLocalMediaCache = viewModel::onClearLocalMediaCache,
        onToggleNotifEnabled = viewModel::onToggleNotifEnabled,
        onToggleNotifSound = viewModel::onToggleNotifSound,
        onToggleNotifVibrate = viewModel::onToggleNotifVibrate,
        onToggleNotifCuyVibrate = viewModel::onToggleNotifCuyVibrate,
        onClearSpamInActiveRoom = viewModel::onClearSpamInActiveRoom,
        onOpenMedia = viewModel::onOpenMediaViewer,
        onCloseMediaViewer = viewModel::onCloseMediaViewer,
        onCheckUpdate = onCheckUpdate,
        onOpenUpdateRelease = onOpenUpdateRelease,
        onDismissUpdate = onDismissUpdate,
        onCopyUpdateSha = onCopyUpdateSha,
        onSelectMessageForAction = viewModel::onSelectMessageForAction,
        onReplyToMessage = viewModel::onReplyToMessage,
        onCancelReply = viewModel::onCancelReply,
        onReactToMessage = viewModel::onReactToMessage,
        onHideMessageForMe = viewModel::onHideMessageForMe,
        onDeleteMyMessage = viewModel::onDeleteMyMessage,
        onRetryFailedMessage = viewModel::onRetryFailedMessage,
        onCloseTab = viewModel::onCloseTab,
        onJoinPopularRoom = viewModel::onJoinPopularRoom,
        onToggleEmoteAnimations = viewModel::onToggleEmoteAnimations,
        onSetChatFontScale = viewModel::onSetChatFontScale,
        onUnblockUser = viewModel::onUnblockUser,
        onRelayInputChange = viewModel::onRelayInputChange,
        onAddRelay = viewModel::onAddRelay,
        onRemoveRelay = viewModel::onRemoveRelay,
        onResetRelays = viewModel::onResetRelays,
        onTestRelays = viewModel::onTestRelays,
        onExportActiveRoom = viewModel::onExportActiveRoom,
        onClearActiveRoomHistory = viewModel::onClearActiveRoomHistory,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RircChatScreen(
    state: RircUiState,
    onTabSelected: (String) -> Unit,
    onToggleUserPanel: () -> Unit,
    onUserPanelVisible: (Boolean) -> Unit,
    onInputChanged: (String) -> Unit,
    onSend: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onCuyPing: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    onToggleDiagnostics: () -> Unit = {},
    onDiagnosticsVisible: (Boolean) -> Unit = {},
    onRequestSignerPubKey: () -> Unit = {},
    onDismissStatus: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onDismissBackupReminder: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onCloseSettings: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onCloseProfile: () -> Unit = {},
    onProfileNickChange: (String) -> Unit = {},
    onProfileLocationChange: (String) -> Unit = {},
    onSaveProfile: () -> Unit = {},
    onSelectUser: (ChatUser) -> Unit = {},
    onDismissProfilePopup: () -> Unit = {},
    onHideSelectedUser: () -> Unit = {},
    onDmSelectedUser: () -> Unit = {},
    onPickAvatar: () -> Unit = {},
    onPickChatMedia: () -> Unit = {},
    onOpenMedia: (String) -> Unit = {},
    onCloseMediaViewer: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onClosePrivacy: () -> Unit = {},
    onLogoutSwitchAccount: () -> Unit = {},
    onClearLocalMediaCache: () -> Unit = {},
    onToggleNotifEnabled: () -> Unit = {},
    onToggleNotifSound: () -> Unit = {},
    onToggleNotifVibrate: () -> Unit = {},
    onToggleNotifCuyVibrate: () -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    onOpenUpdateRelease: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    onCopyUpdateSha: () -> Unit = {},
    onClearSpamInActiveRoom: () -> Unit = {},
    onSelectMessageForAction: (RircChatRow.Message?) -> Unit = {},
    onReplyToMessage: (RircChatRow.Message) -> Unit = {},
    onCancelReply: () -> Unit = {},
    onReactToMessage: (RircChatRow.Message, String) -> Unit = { _, _ -> },
    onHideMessageForMe: (RircChatRow.Message) -> Unit = {},
    onDeleteMyMessage: (RircChatRow.Message) -> Unit = {},
    onRetryFailedMessage: (RircChatRow.Message) -> Unit = {},
    onCloseTab: (String) -> Unit = {},
    onJoinPopularRoom: (String) -> Unit = {},
    onToggleEmoteAnimations: () -> Unit = {},
    onSetChatFontScale: (Float) -> Unit = {},
    onUnblockUser: (String) -> Unit = {},
    onRelayInputChange: (String) -> Unit = {},
    onAddRelay: () -> Unit = {},
    onRemoveRelay: (String) -> Unit = {},
    onResetRelays: () -> Unit = {},
    onTestRelays: () -> Unit = {},
    onExportActiveRoom: () -> Unit = {},
    onClearActiveRoomHistory: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(state.activeTabId) {
        if (searchOpen) {
            searchQuery = ""
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = RircOffWhite,
        unfocusedTextColor = RircOffWhite,
        focusedBorderColor = RircRed,
        unfocusedBorderColor = RircBorder,
        focusedPlaceholderColor = RircMuted,
        unfocusedPlaceholderColor = RircMuted,
        focusedLabelColor = RircOffWhite,
        unfocusedLabelColor = RircMuted,
        cursorColor = RircRed,
        focusedContainerColor = RircNavy.copy(alpha = 0.45f),
        unfocusedContainerColor = RircNavy.copy(alpha = 0.30f),
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val showSidePanel = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = RircNavyDark,
            contentColor = RircOffWhite,
            topBar = {
                RircTopBar(
                    state = state,
                    onSync = onRetry,
                    onToggleSearch = {
                        searchOpen = !searchOpen
                        if (!searchOpen) searchQuery = ""
                    },
                    onToggleUserPanel = onToggleUserPanel,
                    onOpenSettings = onOpenSettings,
                )
            },
            bottomBar = {
                Column {
                    state.statusMessage?.let { msg ->
                        StatusBanner(message = msg, onDismiss = onDismissStatus)
                    }
                    RircBottomStack(
                        state = state,
                        onTabSelected = onTabSelected,
                        onInputChanged = onInputChanged,
                        onSend = onSend,
                        onQuickCommand = onQuickCommand,
                        onCuyPing = onCuyPing,
                        onPickChatMedia = onPickChatMedia,
                        onCancelReply = onCancelReply,
                        onCloseTab = onCloseTab,
                        onJoinPopularRoom = onJoinPopularRoom,
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(RircNavyDark),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(),
                ) {
                    if (state.needsBackupCheckpoint && !state.backupReminderDismissed) {
                        RircBackupReminderBanner(
                            onAmankan = onOpenBackup,
                            onDismiss = onDismissBackupReminder,
                        )
                    }
                    if (searchOpen) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(RircNavy)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                placeholder = { Text("Cari pesan di room ini...", style = IrcMonospaceSmallStyle) },
                                textStyle = IrcMonospaceSmallStyle,
                                colors = fieldColors,
                            )
                            IconButton(
                                onClick = {
                                    searchQuery = ""
                                    searchOpen = false
                                },
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Tutup cari", tint = RircOffWhite)
                            }
                        }
                    }
                    // Isolasi ketat: tiap room hanya merender rows miliknya sendiri (tanpa fallback lintas room).
                    val displayRows = state.activeRows
                    val filteredRows = remember(displayRows, searchQuery) {
                        val q = searchQuery.trim()
                        if (q.isEmpty()) {
                            displayRows
                        } else {
                            displayRows.filter { row ->
                                when (row) {
                                    is RircChatRow.System -> row.content.contains(q, ignoreCase = true)
                                    is RircChatRow.Message ->
                                        row.content.contains(q, ignoreCase = true) ||
                                            row.senderNick.contains(q, ignoreCase = true)
                                }
                            }
                        }
                    }
                    when {
                        state.isLoading -> LoadingState(modifier = Modifier.fillMaxSize())
                        state.errorMessage != null -> ErrorState(
                            message = state.errorMessage,
                            onRetry = onRetry,
                            onDismiss = onDismissError,
                            modifier = Modifier.fillMaxSize(),
                        )
                        filteredRows.isEmpty() -> {
                            if (searchQuery.isNotBlank()) {
                                EmptySearchState(query = searchQuery, modifier = Modifier.fillMaxSize())
                            } else {
                                EmptyChatState(modifier = Modifier.fillMaxSize())
                            }
                        }
                        else -> ChatLog(
                            rows = filteredRows,
                            onOpenMedia = onOpenMedia,
                            onLongPressMessage = { onSelectMessageForAction(it) },
                            onTapReaction = { msg, emoji -> onReactToMessage(msg, emoji) },
                            chatFontScale = state.chatFontScale,
                            emoteAnimationsEnabled = state.emoteAnimationsEnabled,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // Panel pengguna/room sebagai overlay/drawer terpisah agar kolom chat tetap lebar penuh.
                if (state.isUserPanelOpen) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.35f))
                            .clickable { onUserPanelVisible(false) },
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(if (showSidePanel) 300.dp else 280.dp),
                        color = RircNavy,
                        contentColor = RircOffWhite,
                        tonalElevation = 2.dp,
                    ) {
                        UserPanel(
                            users = state.visibleUsers,
                            onClose = { onUserPanelVisible(false) },
                            onSelectUser = { user ->
                                onUserPanelVisible(false)
                                onSelectUser(user)
                            },
                            onClearSpam = onClearSpamInActiveRoom,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        if (state.selectedProfileUser != null) {
            val user = state.selectedProfileUser
            SimpleInfoOverlay(title = "Profil", onClose = onDismissProfilePopup) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    UserAvatar(name = user.nick, avatarPath = user.avatarPath, size = 48.dp)
                    Column {
                        Text("Nama: ${user.nick}", style = IrcMonospaceSmallStyle, color = RircOffWhite)
                        Text("Lokasi: " + user.location.ifBlank { "-" }, style = IrcMonospaceSmallStyle, color = RircOffWhite)
                    }
                }
                if (user.verifiedLabel != null) {
                    Text(user.verifiedLabel, style = IrcMonospaceSmallStyle, color = RircMuted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onDmSelectedUser,
                        colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
                    ) { Text("DM") }
                    Button(
                        onClick = onHideSelectedUser,
                        colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite),
                    ) { Text("Sembunyikan untuk saya") }
                }
            }
        }
        val actionMsg = state.selectedMessageForAction
        if (actionMsg != null) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val quickReactions = listOf(
                "\uD83D\uDC4D",
                "\u2764\uFE0F",
                "\uD83D\uDE02",
                "\uD83D\uDD25",
                "\uD83D\uDC4F",
                "\uD83D\uDE2E",
            )
            SimpleInfoOverlay(title = "Aksi Pesan", onClose = { onSelectMessageForAction(null) }) {
                Text(
                    text = "<${actionMsg.senderNick}> ${actionMsg.content}",
                    style = IrcMonospaceSmallStyle,
                    color = RircOffWhite,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (actionMsg.eventId != null) {
                    Text("Reaksi cepat:", style = IrcMonospaceSmallStyle, color = RircMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        quickReactions.forEachIndexed { idx, emoji ->
                            val parsed = remember(emoji) {
                                RircEmoteParser.parse(emoji).filterIsInstance<MessageSegment.Emote>().firstOrNull()
                            }
                            Surface(
                                color = RircNavy,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, RircBorder),
                                modifier = Modifier
                                    .size(40.dp)
                                    .clickable { onReactToMessage(actionMsg, emoji) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (parsed != null) {
                                        AnimatedEmote(
                                            emote = parsed,
                                            fontSize = 20.sp,
                                            phaseOffset = (idx * 0.16f) % 1f,
                                        )
                                    } else {
                                        Text(emoji, style = IrcMonospaceTextStyle)
                                    }
                                }
                            }
                        }
                    }
                }
                Button(
                    onClick = { onReplyToMessage(actionMsg) },
                    colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Balas") }
                Button(
                    onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("pesan rirc", actionMsg.content))
                        Toast.makeText(ctx, "Pesan disalin", Toast.LENGTH_SHORT).show()
                        onSelectMessageForAction(null)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Salin Teks") }
                if (actionMsg.deliveryStatus == com.sixcy.randooomirc.ui.model.MessageDeliveryStatus.FAILED && actionMsg.isMine) {
                    Button(
                        onClick = { onRetryFailedMessage(actionMsg) },
                        colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Coba Kirim Lagi") }
                }
                Button(
                    onClick = { onHideMessageForMe(actionMsg) },
                    colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Sembunyikan untuk saya") }
                if (actionMsg.isMine) {
                    Button(
                        onClick = { onDeleteMyMessage(actionMsg) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7A1C1C), contentColor = RircWhite),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Hapus Pesan") }
                }
            }
        }

        if (state.isProfileEditorOpen) {
            SimpleInfoOverlay(title = "Profil Saya", onClose = onCloseProfile) {
                OutlinedTextField(
                    value = state.profileNickInput,
                    onValueChange = onProfileNickChange,
                    label = { Text("Nama") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.profileLocationInput,
                    onValueChange = onProfileLocationChange,
                    label = { Text("Lokasi") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Foto profil: " + (state.profileAvatarPath?.substringAfterLast('/')?.substringAfterLast('\\') ?: "belum dipilih"),
                    style = IrcMonospaceSmallStyle,
                    color = RircMuted,
                )
                Button(
                    onClick = onPickAvatar,
                    colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Pilih Foto") }
                Button(
                    onClick = onSaveProfile,
                    colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Simpan Profil") }
            }
        }

        if (state.isSettingsOpen) {
            SettingsOverlay(
                state = state,
                onClose = onCloseSettings,
                onOpenProfile = {
                    onOpenProfile()
                    onCloseSettings()
                },
                onOpenBackup = {
                    onOpenBackup()
                    onCloseSettings()
                },
                onOpenDiagnostics = {
                    onToggleDiagnostics()
                    onCloseSettings()
                },
                onOpenPrivacy = onOpenPrivacy,
                onClearLocalMediaCache = onClearLocalMediaCache,
                onLogoutSwitchAccount = onLogoutSwitchAccount,
                onToggleNotifEnabled = onToggleNotifEnabled,
                onToggleNotifSound = onToggleNotifSound,
                onToggleNotifVibrate = onToggleNotifVibrate,
                onToggleNotifCuyVibrate = onToggleNotifCuyVibrate,
                onToggleEmoteAnimations = onToggleEmoteAnimations,
                onSetChatFontScale = onSetChatFontScale,
                onUnblockUser = onUnblockUser,
                onRelayInputChange = onRelayInputChange,
                onAddRelay = onAddRelay,
                onRemoveRelay = onRemoveRelay,
                onResetRelays = onResetRelays,
                onTestRelays = onTestRelays,
                onExportActiveRoom = onExportActiveRoom,
                onClearActiveRoomHistory = onClearActiveRoomHistory,
                onCheckUpdate = onCheckUpdate,
                onOpenUpdateRelease = onOpenUpdateRelease,
                onDismissUpdate = onDismissUpdate,
                onCopyUpdateSha = onCopyUpdateSha,
            )
        }

        if (state.isPrivacyOpen) {
            SimpleInfoOverlay(title = "Kebijakan Privasi", onClose = onClosePrivacy) {
                Text("rIRC menyimpan data akun dan kunci di perangkat ini.", style = IrcMonospaceSmallStyle, color = RircOffWhite)
                Text("Pesan dan media diproses untuk fitur obrolan. Cadangan lokal memakai format RIRC_BK1.", style = IrcMonospaceSmallStyle, color = RircOffWhite)
                Text("Anda bisa menghapus cache media lokal per akun dari Pengaturan.", style = IrcMonospaceSmallStyle, color = RircOffWhite)
                Text("Detail teknis hanya tersedia di Diagnostik.", style = IrcMonospaceSmallStyle, color = RircMuted)
            }
        }
        if (state.viewerMediaUrl != null) {
            MediaViewerOverlay(
                mediaUrl = state.viewerMediaUrl,
                localPath = state.viewerMediaLocalPath,
                onClose = onCloseMediaViewer,
            )
        }

        if (state.isDiagnosticsOpen) {
            DiagnosticsOverlay(
                state = state,
                onClose = { onDiagnosticsVisible(false) },
                onRequestSignerPubKey = onRequestSignerPubKey,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RircTopBar(
    state: RircUiState,
    onSync: () -> Unit,
    onToggleSearch: () -> Unit,
    onToggleUserPanel: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val dotColor = when (state.connectionState) {
        ConnectionState.CONNECTED -> StatusConnectedColor
        ConnectionState.CONNECTING -> StatusConnectingColor
        ConnectionState.DISCONNECTED -> RircRed
    }
    val statusText = when (state.connectionState) {
        ConnectionState.CONNECTED -> "Terhubung"
        ConnectionState.CONNECTING -> "Menyambungkan..."
        ConnectionState.DISCONNECTED -> "Terputus"
    }
    TopAppBar(
        title = {
            Column {
                Text(
                    text = state.channelName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = RircWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = buildString {
                            append("${state.activeUserCount} online")
                            append(" | ")
                            append(if (state.isDemoMode) "Lokal" else statusText)
                        },
                        style = IrcMonospaceSmallStyle,
                        color = RircMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = onSync) {
                Icon(Icons.Default.Sync, contentDescription = stringResource(R.string.action_change_server))
            }
            IconButton(onClick = onToggleSearch) {
                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.action_search))
            }
            IconButton(onClick = onToggleUserPanel) {
                Icon(Icons.Default.Group, contentDescription = stringResource(R.string.action_toggle_users))
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Pengaturan")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = RircNavyDark,
            titleContentColor = RircOffWhite,
            actionIconContentColor = RircOffWhite,
        ),
    )
}

private val RircNickPalette = listOf(
    Color(0xFF7EE787),
    Color(0xFF79C0FF),
    Color(0xFFFFD166),
    Color(0xFFD2A8FF),
    Color(0xFFFFA657),
    Color(0xFF56D4DD),
    Color(0xFFFF9ECE),
    Color(0xFFB3F0A8),
    Color(0xFFFFC170),
    Color(0xFFA5D6FF),
)

private fun nickColorFor(nick: String, isMine: Boolean): Color {
    if (isMine) return RircRed
    val hash = nick.trim().lowercase().hashCode()
    val index = ((hash % RircNickPalette.size) + RircNickPalette.size) % RircNickPalette.size
    return RircNickPalette[index]
}

@Composable
private fun ChatLog(
    rows: List<RircChatRow>,
    onOpenMedia: (String) -> Unit = {},
    onLongPressMessage: (RircChatRow.Message) -> Unit = {},
    onTapReaction: (RircChatRow.Message, String) -> Unit = { _, _ -> },
    chatFontScale: Float = 1.0f,
    emoteAnimationsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(rows.size) {
        if (rows.isNotEmpty()) {
            listState.animateScrollToItem(rows.lastIndex)
        }
    }

    LazyColumn(
        modifier = modifier
            .background(RircNavyDark)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        items(items = rows, key = { it.canonicalKey }) { row ->
            ChatRowItem(
                row = row,
                onOpenMedia = onOpenMedia,
                onLongPressMessage = onLongPressMessage,
                onTapReaction = onTapReaction,
                chatFontScale = chatFontScale,
                emoteAnimationsEnabled = emoteAnimationsEnabled,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRowItem(
    row: RircChatRow,
    onOpenMedia: (String) -> Unit = {},
    onLongPressMessage: (RircChatRow.Message) -> Unit = {},
    onTapReaction: (RircChatRow.Message, String) -> Unit = { _, _ -> },
    chatFontScale: Float = 1.0f,
    emoteAnimationsEnabled: Boolean = true,
) {
    val baseColor = RircOffWhite
    val accent = RircRed
    val muted = RircMuted

    Column(modifier = Modifier.fillMaxWidth()) {
        when (row) {
            is RircChatRow.System -> {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = muted)) { append("[${row.timeLabel}] ") }
                        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append("* ") }
                        withStyle(SpanStyle(color = muted)) { append(row.content) }
                    },
                    style = IrcMonospaceTextStyle,
                )
            }
            is RircChatRow.Message -> {
                val nickColor = remember(row.senderNick, row.isMine) { nickColorFor(row.senderNick, row.isMine) }
                val statusLabel: Pair<String, Color>? = if (row.isMine) {
                    when (row.deliveryStatus) {
                        com.sixcy.randooomirc.ui.model.MessageDeliveryStatus.PENDING -> " ..." to muted
                        com.sixcy.randooomirc.ui.model.MessageDeliveryStatus.SENT -> " \u2713" to Color(0xFF7EE787)
                        com.sixcy.randooomirc.ui.model.MessageDeliveryStatus.FAILED -> " !" to RircRed
                        null -> null
                    }
                } else {
                    null
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {},
                            onLongClick = { onLongPressMessage(row) },
                        )
                        .padding(vertical = 1.dp),
                ) {
                    if (row.replyTo != null) {
                        Text(
                            text = "> ${row.replyTo.authorNick}: ${row.replyTo.message}",
                            style = IrcMonospaceSmallStyle,
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 54.dp, bottom = 2.dp),
                        )
                    }
                    val msgStyle = IrcMonospaceTextStyle.copy(fontSize = IrcMonospaceTextStyle.fontSize * chatFontScale, lineHeight = IrcMonospaceTextStyle.lineHeight * chatFontScale)
                    val parsedSegments = remember(row.content) { RircEmoteParser.parse(row.content) }
                    val emotesEnabled = emoteAnimationsEnabled
                    val hasEmotes = remember(parsedSegments, emotesEnabled) { emotesEnabled && RircEmoteParser.containsEmote(parsedSegments) }
                    val emoteOnly = remember(parsedSegments, emotesEnabled) { emotesEnabled && RircEmoteParser.isEmoteOnly(parsedSegments) }
                    val emotesList = remember(parsedSegments) { parsedSegments.filterIsInstance<MessageSegment.Emote>() }

                    if (emoteOnly && emotesList.size <= RircEmoteParser.MAX_JUMBO_EMOTES && !row.isAction) {
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(color = muted)) { append("[${row.timeLabel}] ") }
                                withStyle(SpanStyle(color = nickColor, fontWeight = FontWeight.SemiBold)) { append("<${row.senderNick}>") }
                                statusLabel?.let { (label, color) ->
                                    withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(label) }
                                }
                            },
                            style = msgStyle,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 54.dp, top = 4.dp, bottom = 2.dp),
                        ) {
                            emotesList.forEachIndexed { idx, emote ->
                                AnimatedEmote(
                                    emote = emote,
                                    fontSize = if (emote.isTextEmoticon) 22.sp else 30.sp,
                                    phaseOffset = (idx * 0.19f) % 1f,
                                    baseTextStyle = IrcMonospaceTextStyle,
                                )
                            }
                        }
                    } else if (hasEmotes) {
                        val inlineContent = rememberEmoteInlineContent(
                            segments = parsedSegments,
                            fontSize = IrcMonospaceTextStyle.fontSize,
                            baseTextStyle = IrcMonospaceTextStyle,
                        )
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(color = muted)) { append("[${row.timeLabel}] ") }
                                if (row.isAction) {
                                    withStyle(SpanStyle(color = nickColor, fontWeight = FontWeight.SemiBold)) { append("* ${row.senderNick} ") }
                                } else {
                                    withStyle(SpanStyle(color = nickColor, fontWeight = FontWeight.SemiBold)) { append("<${row.senderNick}> ") }
                                }
                                var emoteIdx = 0
                                parsedSegments.forEach { seg ->
                                    when (seg) {
                                        is MessageSegment.Text -> withStyle(SpanStyle(color = baseColor)) { append(seg.value) }
                                        is MessageSegment.Emote -> {
                                            appendInlineContent("emote_$emoteIdx", seg.raw)
                                            emoteIdx++
                                        }
                                    }
                                }
                                statusLabel?.let { (label, color) ->
                                    withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(label) }
                                }
                            },
                            inlineContent = inlineContent,
                            style = msgStyle,
                        )
                    } else {
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(color = muted)) { append("[${row.timeLabel}] ") }
                                if (row.isAction) {
                                    withStyle(SpanStyle(color = nickColor, fontWeight = FontWeight.SemiBold)) { append("* ${row.senderNick} ") }
                                    withStyle(SpanStyle(color = baseColor)) { append(row.content) }
                                } else {
                                    withStyle(SpanStyle(color = nickColor, fontWeight = FontWeight.SemiBold)) { append("<${row.senderNick}> ") }
                                    withStyle(SpanStyle(color = baseColor)) { append(row.content) }
                                }
                                statusLabel?.let { (label, color) ->
                                    withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(label) }
                                }
                            },
                            style = msgStyle,
                        )
                    }
                    if (row.reactions.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(start = 54.dp, top = 4.dp),
                        ) {
                            items(row.reactions.entries.toList(), key = { it.key }) { (emoji, count) ->
                                val emoteSeg = remember(emoji) {
                                    RircEmoteParser.parse(emoji).filterIsInstance<MessageSegment.Emote>().firstOrNull()
                                }
                                Surface(
                                    color = RircNavy,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, RircBorder),
                                    modifier = Modifier.clickable { onTapReaction(row, emoji) },
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        if (emoteSeg != null) {
                                            AnimatedEmote(
                                                emote = emoteSeg,
                                                fontSize = 13.sp,
                                                baseTextStyle = IrcMonospaceSmallStyle,
                                            )
                                        } else {
                                            Text(emoji, style = IrcMonospaceSmallStyle, color = RircOffWhite)
                                        }
                                        Text(count.toString(), style = IrcMonospaceSmallStyle, color = RircOffWhite)
                                    }
                                }
                            }
                        }
                    }
                }
                val mediaUrl = row.mediaUrl
                    ?: row.content.takeIf { it.startsWith("rirc://media/") }
                    ?: row.content.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }?.takeIf { u ->
                        u.matches(Regex(".*\\.(png|jpe?g|gif|webp)(\\?.*)?$", RegexOption.IGNORE_CASE)) || u.contains("/upload")
                    }
                if (mediaUrl != null) {
                    val thumbBitmap = remember(row.mediaLocalPath) {
                        row.mediaLocalPath?.let { path ->
                            runCatching {
                                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                BitmapFactory.decodeFile(path, opts)
                            }.getOrNull()
                        }
                    }
                    if (thumbBitmap != null) {
                        Image(
                            bitmap = thumbBitmap.asImageBitmap(),
                            contentDescription = "Lampiran media",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(start = 54.dp, top = 4.dp)
                                .size(width = 180.dp, height = 120.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onOpenMedia(mediaUrl) },
                        )
                    } else if (mediaUrl.startsWith("http://") || mediaUrl.startsWith("https://")) {
                        AsyncImage(
                            model = mediaUrl,
                            contentDescription = "Lampiran media",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(start = 54.dp, top = 4.dp)
                                .size(width = 180.dp, height = 120.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onOpenMedia(mediaUrl) },
                        )
                    } else {
                        Text(
                            text = "[Buka media] $mediaUrl",
                            style = IrcMonospaceSmallStyle,
                            color = RircRed,
                            modifier = Modifier
                                .padding(start = 54.dp, top = 2.dp)
                                .clickable { onOpenMedia(mediaUrl) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserPanel(
    users: List<ChatUser>,
    onClose: () -> Unit,
    onSelectUser: (ChatUser) -> Unit = {},
    onClearSpam: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = RircNavy,
        contentColor = RircOffWhite,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.users_title) + " (${users.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = RircWhite,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Tutup", tint = RircOffWhite)
                }
            }
            TextButton(onClick = onClearSpam, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text("Bersihkan spam room", color = RircOffWhite, style = IrcMonospaceSmallStyle)
            }
            HorizontalDivider(color = RircBorder)
            if (users.isEmpty()) {
                Text(
                    text = stringResource(R.string.users_empty),
                    style = IrcMonospaceSmallStyle,
                    color = RircMuted,
                    modifier = Modifier.padding(12.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(items = users, key = { it.pubKey }) { user ->
                        UserRow(user = user, onClick = { onSelectUser(user) })
                    }
                }
            }
        }
    }
}


@Composable
private fun UserAvatar(name: String, avatarPath: String?, size: androidx.compose.ui.unit.Dp = 28.dp) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val bg = nickColorFor(name, false)
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg.copy(alpha = 0.25f)),
        contentAlignment = Alignment.Center,
    ) {
        if (!avatarPath.isNullOrBlank()) {
            AsyncImage(
                model = avatarPath,
                contentDescription = name,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(initial, color = bg, style = IrcMonospaceSmallStyle, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun UserRow(user: ChatUser, onClick: () -> Unit) {
    val online = user.isOnline()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UserAvatar(name = user.nick, avatarPath = user.avatarPath, size = 30.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = buildAnnotatedString {
                    val prefix = user.rolePrefix
                    if (prefix.isNotEmpty()) {
                        withStyle(SpanStyle(color = RircRed, fontWeight = FontWeight.Bold)) { append(prefix) }
                    }
                    withStyle(SpanStyle(color = nickColorFor(user.nick, false), fontWeight = FontWeight.SemiBold)) { append(user.nick) }
                },
                style = IrcMonospaceTextStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val roleLabel = when {
                user.verifiedLabel != null -> user.verifiedLabel
                user.role == UserRole.OWNER -> "Pengelola channel"
                user.role == UserRole.MOD -> "Moderator"
                user.role == UserRole.TRUSTED -> "Dipercaya"
                else -> "Anggota"
            }
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = if (online) Color(0xFF7EE787) else RircMuted, fontWeight = FontWeight.SemiBold)) {
                        append(if (online) "\u25CF Online" else "\u25CF Offline")
                    }
                    withStyle(SpanStyle(color = RircMuted)) {
                        append(" \u2022 ")
                        append(roleLabel)
                    }
                },
                style = IrcMonospaceSmallStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RircBottomStack(
    state: RircUiState,
    onTabSelected: (String) -> Unit,
    onInputChanged: (String) -> Unit,
    onSend: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onCuyPing: () -> Unit,
    onPickChatMedia: () -> Unit,
    onCancelReply: () -> Unit = {},
    onCloseTab: (String) -> Unit = {},
    onJoinPopularRoom: (String) -> Unit = {},
) {
    Surface(
        color = RircNavyDark,
        contentColor = RircOffWhite,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            HorizontalDivider(color = RircBorder)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TabSwitcher(
                    tabs = state.tabs,
                    activeTabId = state.activeTabId,
                    onTabSelected = onTabSelected,
                    onCloseTab = onCloseTab,
                )
                CommandChipsRow(
                    nick = state.myNick,
                    onQuickCommand = onQuickCommand,
                    onJoinPopularRoom = onJoinPopularRoom,
                )
                val input = state.inputText
                val slashSuggestions = remember(input) {
                    val cmds = listOf("/help", "/me ", "/join ", "/msg ", "/whois ", "/createchannel ", "/profile", "/setting")
                    if (input.startsWith("/") && !input.contains(" ")) cmds.filter { it.startsWith(input, ignoreCase = true) } else emptyList()
                }
                val mentionQuery = remember(input) { input.substringAfterLast('@', missingDelimiterValue = "").takeIf { input.contains('@') && !input.substringAfterLast('@').contains(' ') } }
                val mentionSuggestions = remember(mentionQuery, state.users) {
                    val q = mentionQuery?.trim().orEmpty()
                    if (q.isEmpty() && !input.endsWith("@")) emptyList()
                    else state.users.map { it.nick }.distinct().filter { it.startsWith(q, ignoreCase = true) }.take(6)
                }
                if (slashSuggestions.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(slashSuggestions, key = { it }) { cmd ->
                            AssistChip(
                                onClick = { onInputChanged(cmd) },
                                label = { Text(cmd, style = IrcMonospaceSmallStyle, color = RircOffWhite) },
                                colors = AssistChipDefaults.assistChipColors(containerColor = RircNavy, labelColor = RircOffWhite),
                                border = BorderStroke(1.dp, RircBorder),
                            )
                        }
                    }
                }
                if (mentionSuggestions.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { Text("Mention:", style = IrcMonospaceSmallStyle, color = RircMuted) }
                        items(mentionSuggestions, key = { it }) { nickSuggestion ->
                            AssistChip(
                                onClick = {
                                    val prefix = input.substringBeforeLast('@')
                                    onInputChanged("$prefix@$nickSuggestion ")
                                },
                                label = { Text("@$nickSuggestion", style = IrcMonospaceSmallStyle, color = RircOffWhite) },
                                colors = AssistChipDefaults.assistChipColors(containerColor = RircNavy, labelColor = RircOffWhite),
                                border = BorderStroke(1.dp, RircBorder),
                            )
                        }
                    }
                }
                var showEmotePicker by remember { mutableStateOf(false) }
                if (showEmotePicker) {
                    val quickEmotes = listOf("😀", "😂", "😍", "😎", "🔥", "👍", "🎉", "❤️", "😭", "🤔", ":)", ":D", "<3", "o/", ";)", ":P", "T_T")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        items(quickEmotes, key = { "em-$it" }) { emote ->
                            AssistChip(
                                onClick = {
                                    val sep = if (input.isEmpty() || input.endsWith(" ")) "" else " "
                                    onInputChanged(input + sep + emote + " ")
                                    showEmotePicker = false
                                },
                                label = { Text(emote, style = IrcMonospaceSmallStyle, color = RircOffWhite) },
                                colors = AssistChipDefaults.assistChipColors(containerColor = RircNavy, labelColor = RircOffWhite),
                                border = BorderStroke(1.dp, RircBorder),
                            )
                        }
                    }
                }
                state.activeConversation.replyTo?.let { reply ->
                    Surface(
                        color = RircNavy,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, RircBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "Membalas ${reply.authorNick}: ${reply.message}",
                                style = IrcMonospaceSmallStyle,
                                color = RircOffWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = onCancelReply,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Batal balas", tint = RircMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                InputRow(
                    nick = state.myNick,
                    inputText = state.inputText,
                    onInputChanged = onInputChanged,
                    onSend = onSend,
                    onCuyPing = onCuyPing,
                    onPickChatMedia = onPickChatMedia,
                    onToggleEmotePicker = { showEmotePicker = !showEmotePicker },
                )
            }
        }
    }
}

@Composable
private fun TabSwitcher(
    tabs: List<ChatTab>,
    activeTabId: String,
    onTabSelected: (String) -> Unit,
    onCloseTab: (String) -> Unit = {},
) {
    val statusTabs = tabs.filter { it.type == ChatTabType.STATUS }
    val channelTabs = tabs.filter { it.type == ChatTabType.CHANNEL }
    val dmTabs = tabs.filter { it.type == ChatTabType.DIRECT_MESSAGE }

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(items = statusTabs, key = { it.id }) { tab ->
            TabChip(tab = tab, selected = tab.id == activeTabId, onTabSelected = onTabSelected, onCloseTab = onCloseTab)
        }
        if (channelTabs.isNotEmpty()) {
            item(key = "label-kanal") {
                Text("Kanal", style = IrcMonospaceSmallStyle, color = RircMuted, modifier = Modifier.padding(start = 2.dp))
            }
            items(items = channelTabs, key = { it.id }) { tab ->
                TabChip(tab = tab, selected = tab.id == activeTabId, onTabSelected = onTabSelected, onCloseTab = onCloseTab)
            }
        }
        if (dmTabs.isNotEmpty()) {
            item(key = "label-dm") {
                Text("DM", style = IrcMonospaceSmallStyle, color = RircMuted, modifier = Modifier.padding(start = 2.dp))
            }
            items(items = dmTabs, key = { it.id }) { tab ->
                TabChip(tab = tab, selected = tab.id == activeTabId, onTabSelected = onTabSelected, onCloseTab = onCloseTab)
            }
        }
    }
}

@Composable
private fun TabChip(
    tab: ChatTab,
    selected: Boolean,
    onTabSelected: (String) -> Unit,
    onCloseTab: (String) -> Unit = {},
) {
    val label = "[${tab.label}]"
    val closable = tab.type == ChatTabType.DIRECT_MESSAGE || (tab.type == ChatTabType.CHANNEL && !tab.label.equals("#indonesia", ignoreCase = true))
    var showClose by remember(tab.id) { mutableStateOf(false) }
    Surface(
        color = if (selected) RircRed else RircNavy,
        contentColor = RircWhite,
        shape = MaterialTheme.shapes.small,
        border = if (selected) null else BorderStroke(1.dp, RircBorder),
        modifier = Modifier.combinedClickable(
            onClick = { if (showClose) showClose = false else onTabSelected(tab.id) },
            onLongClick = { if (closable) showClose = !showClose },
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = IrcMonospaceSmallStyle,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (tab.unreadCount > 0 && !selected) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(color = RircRed, contentColor = RircWhite, shape = CircleShape) {
                    Text(
                        text = tab.unreadCount.coerceAtMost(99).toString(),
                        style = IrcMonospaceSmallStyle,
                        color = RircWhite,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            if (showClose && closable) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "x",
                    style = IrcMonospaceSmallStyle,
                    color = RircWhite,
                    modifier = Modifier.clickable { onCloseTab(tab.id); showClose = false },
                )
            }
        }
    }
}

@Composable
private fun CommandChipsRow(
    nick: String,
    onQuickCommand: (String) -> Unit,
    onJoinPopularRoom: (String) -> Unit = {},
) {
    val commands = listOf("/me ", "/whois ", "/join ", "/msg ", "/help")
    val popularRooms = listOf("indonesia", "ngobrol", "teknologi", "game", "musik", "random")
    var showRooms by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "nick-badge") {
                Text(
                    text = "[$nick]",
                    style = IrcMonospaceSmallStyle,
                    color = RircMuted,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 2.dp),
                )
            }
            item(key = "rooms") {
                AssistChip(
                    onClick = { showRooms = !showRooms },
                    label = { Text("Room", style = IrcMonospaceSmallStyle, color = RircOffWhite) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = RircNavy.copy(alpha = 0.8f), labelColor = RircOffWhite),
                    border = BorderStroke(1.dp, RircBorder),
                )
            }
            items(commands) { cmd ->
                AssistChip(
                    onClick = { onQuickCommand(cmd) },
                    label = { Text(cmd.trim(), style = IrcMonospaceSmallStyle, color = RircOffWhite) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = RircNavy.copy(alpha = 0.8f),
                        labelColor = RircOffWhite,
                    ),
                    border = BorderStroke(1.dp, RircBorder),
                )
            }
        }
        if (showRooms) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item(key = "rooms-label") {
                    Text("Populer:", style = IrcMonospaceSmallStyle, color = RircMuted)
                }
                items(popularRooms, key = { it }) { room ->
                    AssistChip(
                        onClick = { onJoinPopularRoom(room); showRooms = false },
                        label = { Text("#$room", style = IrcMonospaceSmallStyle, color = RircOffWhite) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = RircNavy, labelColor = RircOffWhite),
                        border = BorderStroke(1.dp, RircBorder),
                    )
                }
            }
        }
    }
}

@Composable
private fun InputRow(
    nick: String,
    inputText: String,
    onInputChanged: (String) -> Unit,
    onSend: () -> Unit,
    onCuyPing: () -> Unit,
    onPickChatMedia: () -> Unit,
    onToggleEmotePicker: () -> Unit = {},
) {
    val canSend = inputText.isNotBlank()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onPickChatMedia, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Default.CameraAlt,
                contentDescription = stringResource(R.string.action_camera),
                tint = RircOffWhite,
            )
        }
        IconButton(onClick = onToggleEmotePicker, modifier = Modifier.size(36.dp)) {
            Text(":)", color = RircOffWhite, style = IrcMonospaceSmallStyle, fontWeight = FontWeight.Bold)
        }
        OutlinedTextField(
            value = inputText,
            onValueChange = onInputChanged,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
            placeholder = {
                Text(
                    stringResource(R.string.input_hint),
                    style = IrcMonospaceSmallStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            singleLine = true,
            textStyle = IrcMonospaceTextStyle,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = RircWhite,
                unfocusedTextColor = RircOffWhite,
                focusedBorderColor = RircRed,
                unfocusedBorderColor = RircBorder,
                focusedPlaceholderColor = RircMuted,
                unfocusedPlaceholderColor = RircMuted,
                cursorColor = RircRed,
                focusedContainerColor = RircNavy.copy(alpha = 0.6f),
                unfocusedContainerColor = RircNavy.copy(alpha = 0.35f),
            ),
        )
        Button(
            onClick = onCuyPing,
            colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier.height(40.dp),
        ) {
            Text(stringResource(R.string.action_cuy), style = IrcMonospaceSmallStyle, fontWeight = FontWeight.Bold)
        }
        IconButton(
            onClick = onSend,
            enabled = canSend,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.Send,
                contentDescription = stringResource(R.string.action_send),
                tint = if (canSend) RircRed else RircMuted,
            )
        }
    }
}

@Composable
private fun LoadingState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = RircRed)
        Spacer(modifier = Modifier.height(12.dp))
        Text(stringResource(R.string.loading_chat), style = IrcMonospaceTextStyle, color = RircMuted)
    }
}

@Composable
private fun EmptyChatState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.empty_chat_title), style = MaterialTheme.typography.titleMedium, color = RircWhite)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            stringResource(R.string.empty_chat_body),
            style = IrcMonospaceTextStyle,
            color = RircMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun EmptySearchState(query: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Tidak ada hasil", style = MaterialTheme.typography.titleMedium, color = RircWhite)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "Tidak ditemukan pesan untuk \"$query\".",
            style = IrcMonospaceSmallStyle,
            color = RircMuted,
        )
    }
}

@Composable
private fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.error_chat_title), style = MaterialTheme.typography.titleMedium, color = RircRed)
        Spacer(modifier = Modifier.height(8.dp))
        Text(message, style = IrcMonospaceTextStyle, color = RircMuted)
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismiss) { Text("Tutup", color = RircOffWhite) }
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
            ) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}

@Composable
private fun StatusBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Surface(color = RircNavy, contentColor = RircOffWhite) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = IrcMonospaceSmallStyle,
                color = RircOffWhite,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("Tutup", color = RircWhite) }
        }
    }
}

@Composable
private fun DiagnosticsOverlay(
    state: RircUiState,
    onClose: () -> Unit,
    onRequestSignerPubKey: () -> Unit,
) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onClose),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(16.dp)
                .fillMaxWidth(),
            color = RircNavyDark,
            contentColor = RircOffWhite,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, RircBorder),
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Diagnostik", style = MaterialTheme.typography.titleMedium, color = RircWhite, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Tutup", tint = RircOffWhite) }
                }
                Text("Mode: ${if (state.isDemoMode) "Lokal/Demo" else "Aktif"} | Signer: ${state.signerMode}", style = IrcMonospaceSmallStyle)
                Text("Server obrolan:", style = IrcMonospaceSmallStyle, color = RircMuted)
                state.relayStatuses.forEach { relay ->
                    val reason = relay.lastError.takeIf { it.isNotBlank() }?.let { " | $it" }.orEmpty()
                    Text("- ${relay.url} | ${relay.state}$reason", style = IrcMonospaceSmallStyle)
                }
                HorizontalDivider(color = RircBorder)
                Text("Statistik koneksi: Pesan=${state.relayStats.eventCount} Selesai=${state.relayStats.eoseCount} Terkirim=${state.relayStats.okCount} Ditutup=${state.relayStats.closedCount}", style = IrcMonospaceSmallStyle)
                Text("Ambil pesan sejak: ${state.sinceHours} jam terakhir | Batas: ${state.limitMax} pesan", style = IrcMonospaceSmallStyle)
                HorizontalDivider(color = RircBorder)
                Text("ID Akun (teknis):", style = IrcMonospaceSmallStyle, color = RircMuted)
                Text(
                    text = state.myPubKeyDisplay.ifBlank { "Belum dimuat. (Tekan 'Muat ID Lokal')" },
                    style = IrcMonospaceSmallStyle,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRequestSignerPubKey,
                        enabled = !state.signerBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
                    ) { Text(if (state.signerBusy) "Memuat..." else "Muat ID Lokal") }
                    Button(
                        onClick = {
                            val value = state.myPubKeyDisplay
                            if (value.isNotBlank()) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("id-akun", value))
                                Toast.makeText(context, "ID akun disalin", Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = state.myPubKeyDisplay.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Salin", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Salin ID")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsOverlay(
    state: RircUiState,
    onClose: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onClearLocalMediaCache: () -> Unit,
    onLogoutSwitchAccount: () -> Unit,
    onToggleNotifEnabled: () -> Unit = {},
    onToggleNotifSound: () -> Unit = {},
    onToggleNotifVibrate: () -> Unit = {},
    onToggleNotifCuyVibrate: () -> Unit = {},
    onToggleEmoteAnimations: () -> Unit = {},
    onSetChatFontScale: (Float) -> Unit = {},
    onUnblockUser: (String) -> Unit = {},
    onRelayInputChange: (String) -> Unit = {},
    onAddRelay: () -> Unit = {},
    onRemoveRelay: (String) -> Unit = {},
    onResetRelays: () -> Unit = {},
    onTestRelays: () -> Unit = {},
    onExportActiveRoom: () -> Unit = {},
    onClearActiveRoomHistory: () -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    onOpenUpdateRelease: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    onCopyUpdateSha: () -> Unit = {},
) {
    var confirmClear by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    SimpleInfoOverlay(title = "Pengaturan", onClose = onClose) {
        Text("Profil", style = IrcMonospaceSmallStyle, color = RircMuted)
        Button(onClick = onOpenProfile, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite), modifier = Modifier.fillMaxWidth()) { Text("Buka Profil") }

        Text("Notifikasi", style = IrcMonospaceSmallStyle, color = RircMuted)
        SettingToggleRow("Notifikasi Chat", state.notifEnabled, onToggleNotifEnabled)
        SettingToggleRow("Suara", state.notifSoundEnabled && state.notifEnabled, onToggleNotifSound, enabled = state.notifEnabled)
        SettingToggleRow("Getar", state.notifVibrateEnabled && state.notifEnabled, onToggleNotifVibrate, enabled = state.notifEnabled)
        SettingToggleRow("Getar Beritme CUY", state.notifCuyVibrateEnabled && state.notifEnabled, onToggleNotifCuyVibrate, enabled = state.notifEnabled)

        Text("Tampilan Chat", style = IrcMonospaceSmallStyle, color = RircMuted)
        SettingToggleRow("Animasi Emote", state.emoteAnimationsEnabled, onToggleEmoteAnimations)
        Text("Ukuran Font: ${String.format("%.2f", state.chatFontScale)}x", style = IrcMonospaceSmallStyle, color = RircOffWhite)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSetChatFontScale(state.chatFontScale - 0.05f) }, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("A-") }
            Button(onClick = { onSetChatFontScale(1.0f) }, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Normal") }
            Button(onClick = { onSetChatFontScale(state.chatFontScale + 0.05f) }, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("A+") }
        }

        Text("Daftar Diblokir", style = IrcMonospaceSmallStyle, color = RircMuted)
        if (state.blockedUsers.isEmpty()) {
            Text("Tidak ada pengguna diblokir.", style = IrcMonospaceSmallStyle, color = RircOffWhite)
        } else {
            state.blockedUsers.forEach { blocked ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(blocked.nick, style = IrcMonospaceSmallStyle, color = RircOffWhite, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { onUnblockUser(blocked.pubKey) }) { Text("Buka blokir", color = RircRed) }
                }
            }
        }

        Text("Riwayat Chat", style = IrcMonospaceSmallStyle, color = RircMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onExportActiveRoom, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Ekspor Room") }
            Button(onClick = onClearActiveRoomHistory, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Bersihkan Room") }
        }

        Text("Media & Penyimpanan Lokal", style = IrcMonospaceSmallStyle, color = RircMuted)
        if (confirmClear) {
            Text("Hapus cache media/avatar akun ini?", style = IrcMonospaceSmallStyle, color = RircOffWhite)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { confirmClear = false; onClearLocalMediaCache() }, colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite)) { Text("Ya, bersihkan") }
                Button(onClick = { confirmClear = false }, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Batal") }
            }
        } else {
            Button(onClick = { confirmClear = true }, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite), modifier = Modifier.fillMaxWidth()) { Text("Bersihkan Cache Media Lokal") }
        }

        Text("Cadangan Lokal", style = IrcMonospaceSmallStyle, color = RircMuted)
        Button(onClick = onOpenBackup, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite), modifier = Modifier.fillMaxWidth()) { Text("Cadangan Akun (RIRC_BK1)") }

        Text("Server Relay (Nostr)", style = IrcMonospaceSmallStyle, color = RircMuted)
        val relays = if (state.configuredRelays.isNotEmpty()) state.configuredRelays else state.relayStatuses.map { it.url }
        relays.forEach { relay ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(relay, style = IrcMonospaceSmallStyle, color = RircOffWhite, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { onRemoveRelay(relay) }) { Text("Hapus", color = RircRed) }
            }
        }
        OutlinedTextField(
            value = state.relayInputDraft,
            onValueChange = onRelayInputChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("wss://relay.example.com", style = IrcMonospaceSmallStyle) },
            singleLine = true,
            textStyle = IrcMonospaceSmallStyle,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAddRelay, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Tambah") }
            Button(onClick = onTestRelays, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Tes/Ulang") }
            Button(onClick = onResetRelays, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Reset") }
        }

        Text("Pembaruan Aplikasi", style = IrcMonospaceSmallStyle, color = RircMuted)
        if (state.isCheckingUpdate) {
            Text("Memeriksa pembaruan...", style = IrcMonospaceSmallStyle, color = RircOffWhite)
        } else if (state.updateAvailable && state.updateDismissedTag != state.updateLatestVersion) {
            Text("Versi baru tersedia: v${state.updateLatestVersion}", style = IrcMonospaceSmallStyle, color = RircWhite)
            if (state.updateSha256.isNotBlank()) {
                Text("SHA-256: ${state.updateSha256.take(16)}...", style = IrcMonospaceSmallStyle, color = RircMuted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenUpdateRelease, colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite)) { Text("Buka Rilis") }
                Button(onClick = onDismissUpdate, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Tutup") }
            }
        } else {
            Text("Aplikasi sudah versi terbaru atau belum ada info baru.", style = IrcMonospaceSmallStyle, color = RircOffWhite)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCheckUpdate, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Cek Pembaruan") }
            if (state.updateSha256.isNotBlank()) {
                Button(onClick = onCopyUpdateSha, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Salin SHA-256") }
            }
        }
        Text("Lainnya", style = IrcMonospaceSmallStyle, color = RircMuted)
        Button(onClick = onOpenPrivacy, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite), modifier = Modifier.fillMaxWidth()) { Text("Kebijakan Privasi") }
        Button(onClick = onOpenDiagnostics, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite), modifier = Modifier.fillMaxWidth()) { Text("Diagnostik") }

        Text("Akun", style = IrcMonospaceSmallStyle, color = RircMuted)
        if (confirmLogout) {
            Text("Keluar dari akun ini di perangkat?", style = IrcMonospaceSmallStyle, color = RircOffWhite)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { confirmLogout = false; onLogoutSwitchAccount() }, colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite)) { Text("Ya, keluar") }
                Button(onClick = { confirmLogout = false }, colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite)) { Text("Batal") }
            }
        } else {
            Button(onClick = { confirmLogout = true }, colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite), modifier = Modifier.fillMaxWidth()) { Text("Keluar / Ganti Akun") }
        }
    }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onToggle: () -> Unit, enabled: Boolean = true) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = IrcMonospaceSmallStyle,
            color = if (enabled) RircOffWhite else RircMuted,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = { onToggle() }, enabled = enabled)
    }
}

@Composable
private fun SimpleInfoOverlay(
    title: String,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(onClick = onClose))
        Surface(
            modifier = Modifier.align(Alignment.Center).padding(16.dp).fillMaxWidth(),
            color = RircNavyDark,
            contentColor = RircOffWhite,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, RircBorder),
        ) {
            Column(modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = RircWhite, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Tutup", tint = RircOffWhite) }
                }
                content()
            }
        }
    }
}

@Composable
private fun MediaViewerOverlay(
    mediaUrl: String,
    localPath: String?,
    onClose: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val bitmap = remember(localPath) {
        localPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f))) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 4f)
                        if (scale > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { scale = 1f; offsetX = 0f; offsetY = 0f })
                },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Media",
                    modifier = Modifier.fillMaxSize().graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY,
                    ),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Text("Media tidak tersedia di perangkat ini.", color = RircOffWhite, style = IrcMonospaceSmallStyle)
            }
        }
        Column(modifier = Modifier.align(Alignment.TopStart).padding(12.dp)) {
            Text(mediaUrl, color = RircOffWhite, style = IrcMonospaceSmallStyle)
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Tutup", tint = RircWhite)
        }
    }
}

// --- PREVIEWS (Bahasa Indonesia) ---

@Preview(showBackground = true, name = "Obrolan - Normal")
@Composable
private fun PreviewRircChatNormal() {
    RIRCTheme {
        RircChatScreen(
            state = RircViewModel.createInitialState(),
            onTabSelected = {},
            onToggleUserPanel = {},
            onUserPanelVisible = {},
            onInputChanged = {},
            onSend = {},
            onQuickCommand = {},
            onCuyPing = {},
            onRetry = {},
            onDismissError = {},
        )
    }
}

@Preview(showBackground = true, name = "Obrolan - Kosong")
@Composable
private fun PreviewRircChatKosong() {
    RIRCTheme {
        RircChatScreen(
            state = RircViewModel.createInitialState().copy(
                messages = emptyList(),
                conversations = emptyMap(),
                isLoading = false,
                errorMessage = null,
            ),
            onTabSelected = {},
            onToggleUserPanel = {},
            onUserPanelVisible = {},
            onInputChanged = {},
            onSend = {},
            onQuickCommand = {},
            onCuyPing = {},
            onRetry = {},
            onDismissError = {},
        )
    }
}

@Preview(showBackground = true, name = "Obrolan - Memuat")
@Composable
private fun PreviewRircChatMemuat() {
    RIRCTheme {
        RircChatScreen(
            state = RircViewModel.createInitialState().copy(
                isLoading = true,
                messages = emptyList(),
                conversations = emptyMap(),
            ),
            onTabSelected = {},
            onToggleUserPanel = {},
            onUserPanelVisible = {},
            onInputChanged = {},
            onSend = {},
            onQuickCommand = {},
            onCuyPing = {},
            onRetry = {},
            onDismissError = {},
        )
    }
}

@Preview(showBackground = true, name = "Obrolan - Error")
@Composable
private fun PreviewRircChatError() {
    RIRCTheme {
        RircChatScreen(
            state = RircViewModel.createInitialState().copy(
                isLoading = false,
                messages = emptyList(),
                conversations = emptyMap(),
                errorMessage = "Server obrolan tidak merespons. Coba lagi beberapa saat lagi.",
            ),
            onTabSelected = {},
            onToggleUserPanel = {},
            onUserPanelVisible = {},
            onInputChanged = {},
            onSend = {},
            onQuickCommand = {},
            onCuyPing = {},
            onRetry = {},
            onDismissError = {},
        )
    }
}
