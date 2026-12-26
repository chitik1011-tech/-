package com.chitik.telegram

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chitik.telegram.nativebridge.NativeSessionViewModel
import com.chitik.telegram.nativebridge.ChatInviteLinkNativeEvent
import com.chitik.telegram.nativebridge.NativeUiState
import com.chitik.telegram.nativebridge.GlobalMessageSearchResultUi
import com.chitik.telegram.nativebridge.mediaSendForChat
import com.chitik.telegram.nativebridge.textSendStatusForChat
import com.chitik.telegram.notifications.NotificationPermissionRequester
import com.chitik.telegram.notifications.NotificationRouteResolution
import com.chitik.telegram.notifications.TelegramNotificationRoute
import com.chitik.telegram.notifications.PendingNotificationSessionDecision
import com.chitik.telegram.notifications.decidePendingNotificationSessionRestore
import com.chitik.telegram.notifications.restorePendingNotificationRoute
import com.chitik.telegram.notifications.shouldClearNotificationIntentAfterDismiss
import com.chitik.telegram.deeplink.TelegramDeepLinkRouter
import com.chitik.telegram.deeplink.pendingTelegramLinkAfterNewIntent
import com.chitik.telegram.deeplink.TelegramJoinInviteIntent
import com.chitik.telegram.deeplink.TelegramLinkAppRouter
import com.chitik.telegram.deeplink.TelegramLinkIntent
import com.chitik.telegram.deeplink.TelegramLinkTarget

class MainActivity : ComponentActivity() {
    private companion object {
        const val STATE_PENDING_NOTIFICATION_CHAT_ID = "pending_notification_chat_id"
        const val STATE_PENDING_NOTIFICATION_ACCOUNT_USER_ID = "pending_notification_account_user_id"
    }

    private var pendingTelegramLink by mutableStateOf<TelegramLinkIntent?>(null)
    private var pendingNotificationRoute by mutableStateOf<TelegramNotificationRoute?>(null)
    private var notificationPermissionGranted by mutableStateOf(true)
    private lateinit var notificationPermissionRequester: NotificationPermissionRequester

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val activityStateRestored = savedInstanceState != null
        notificationPermissionRequester = NotificationPermissionRequester(this) { granted ->
            notificationPermissionGranted = granted
        }
        notificationPermissionGranted = notificationPermissionRequester.isGranted()
        enableEdgeToEdge()
        pendingTelegramLink = TelegramDeepLinkRouter.parseIntent(intent?.action, intent?.dataString)
        pendingNotificationRoute = restorePendingNotificationRoute(
            savedChatId = savedInstanceState
                ?.takeIf { it.containsKey(STATE_PENDING_NOTIFICATION_CHAT_ID) }
                ?.getLong(STATE_PENDING_NOTIFICATION_CHAT_ID),
            savedAccountUserId = savedInstanceState
                ?.takeIf { it.containsKey(STATE_PENDING_NOTIFICATION_ACCOUNT_USER_ID) }
                ?.getLong(STATE_PENDING_NOTIFICATION_ACCOUNT_USER_ID),
            freshIntentRoute = TelegramNotificationRoute.parse(intent),
        )
        setContent {
            TelegramAppTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    TelegramRustApp(
                        activityStateRestored = activityStateRestored,
                        incomingLink = pendingTelegramLink,
                        incomingNotificationRoute = pendingNotificationRoute,
                        onDismissNotification = { dismissPendingNotificationRoute() },
                        showEnableNotifications = !notificationPermissionGranted,
                        onEnableNotifications = { notificationPermissionRequester.request() },
        onDismissLink = { dismissPendingTelegramLink() },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        val incomingLink = TelegramDeepLinkRouter.parseIntent(intent.action, intent.dataString)
        val incomingNotificationRoute = TelegramNotificationRoute.parse(intent)
        // Launcher and unrelated intents can be delivered to this singleTop Activity while a
        // link review is open. Keep the original route as the Activity intent so recreation can
        // parse it again; replace the base intent only when a recognized route arrives.
        if (incomingLink != null || incomingNotificationRoute != null) setIntent(intent)
        pendingTelegramLink = pendingTelegramLinkAfterNewIntent(pendingTelegramLink, incomingLink)
        pendingNotificationRoute = restorePendingNotificationRoute(
            savedChatId = pendingNotificationRoute?.chatId,
            savedAccountUserId = pendingNotificationRoute?.accountUserId,
            freshIntentRoute = incomingNotificationRoute,
        )
    }

    private fun dismissPendingTelegramLink() {
        pendingTelegramLink = null
        if (TelegramDeepLinkRouter.parseIntent(intent?.action, intent?.dataString) != null) {
            setIntent(
                android.content.Intent(this, MainActivity::class.java)
                    .setAction(android.content.Intent.ACTION_MAIN),
            )
        }
    }

    private fun dismissPendingNotificationRoute() {
        val dismissedRoute = pendingNotificationRoute
        pendingNotificationRoute = null
        if (shouldClearNotificationIntentAfterDismiss(
                dismissedRoute = dismissedRoute,
                activityIntentRoute = TelegramNotificationRoute.parse(intent),
            )) {
            setIntent(android.content.Intent(intent).apply {
                action = android.content.Intent.ACTION_MAIN
                data = null
                removeExtra(TelegramNotificationRoute.EXTRA_CHAT_ID)
                removeExtra(TelegramNotificationRoute.EXTRA_ACCOUNT_USER_ID)
            })
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingNotificationRoute?.let { route ->
            outState.putLong(STATE_PENDING_NOTIFICATION_CHAT_ID, route.chatId)
            outState.putLong(STATE_PENDING_NOTIFICATION_ACCOUNT_USER_ID, route.accountUserId)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (::notificationPermissionRequester.isInitialized) {
            notificationPermissionGranted = notificationPermissionRequester.isGranted()
        }
    }
}

private val chatDraftsStateSaver = mapSaver(
    save = { drafts -> saveChatDrafts(drafts) },
    restore = { saved -> restoreChatDrafts(saved) },
)

@Composable
private fun TelegramRustApp(
    activityStateRestored: Boolean,
    incomingLink: TelegramLinkIntent?,
    onDismissLink: () -> Unit,
    incomingNotificationRoute: TelegramNotificationRoute?,
    onDismissNotification: () -> Unit,
    showEnableNotifications: Boolean,
    onEnableNotifications: () -> Unit,
    viewModel: NativeSessionViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    var selectedChatId by rememberSaveable { mutableLongStateOf(0L) }
    var selectedChatAccountUserId by rememberSaveable { mutableLongStateOf(0L) }
    var lastExplicitChatLoadId by remember(state.accountUserId) { mutableStateOf<Long?>(null) }
    var showContacts by rememberSaveable { mutableStateOf(false) }
    var showGlobalMessageSearch by rememberSaveable { mutableStateOf(false) }
    var draftsByChatId by rememberSaveable(stateSaver = chatDraftsStateSaver) {
        mutableStateOf(emptyMap<ChatDraftKey, String>())
    }
    val draftAccountUserId = state.accountUserId ?: 0L
    fun selectChat(chatId: Long, accountUserId: Long? = state.accountUserId) {
        selectedChatId = chatId
        selectedChatAccountUserId = if (chatId == 0L) 0L else accountUserId ?: 0L
    }
    LaunchedEffect(state.accountIdentityResolved, state.accountUserId) {
        if (state.accountIdentityResolved && state.accountUserId != null && state.accountUserId != 0L) {
            draftsByChatId = draftsForResolvedAccount(draftsByChatId, draftAccountUserId)
        }
    }
    val draft = draftForChat(draftsByChatId, draftAccountUserId, selectedChatId)
    fun setCurrentDraft(text: String) {
        draftsByChatId = updateDraftForChat(draftsByChatId, draftAccountUserId, selectedChatId, text)
    }
    fun markExplicitChatLoad(chatId: Long) {
        lastExplicitChatLoadId = chatId
    }
    fun loadChat(chatId: Long) {
        markExplicitChatLoad(chatId)
        viewModel.loadMessages(chatId)
        viewModel.loadPinnedMessages(chatId)
    }
    var lastRestoredFailureId by rememberSaveable { mutableLongStateOf(0L) }
    var replyToMessageId by rememberSaveable { mutableStateOf<Long?>(null) }
    var replyToPreview by rememberSaveable { mutableStateOf<String?>(null) }
    var jumpToMessageId by rememberSaveable { mutableStateOf<String?>(null) }
    var replySelectionGeneration by rememberSaveable { mutableLongStateOf(state.selectionGeneration) }
    var pendingLocationChatId by rememberSaveable { mutableLongStateOf(0L) }
    var pendingVoiceRecordingChatId by remember { mutableLongStateOf(0L) }
    var pendingVoiceRecordingSelectionGeneration by remember { mutableLongStateOf(-1L) }
    var activeLocationRequest by remember { mutableStateOf<LocationRequestHandle?>(null) }
    val currentSelectedChatId by rememberUpdatedState(selectedChatId)
    val currentSelectionGeneration by rememberUpdatedState(state.selectionGeneration)
    val activeVoiceRecordingChatId by rememberUpdatedState(state.voiceRecording.chatId)
    val voiceRecordingPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val chatId = pendingVoiceRecordingChatId
        val requestGeneration = pendingVoiceRecordingSelectionGeneration
        pendingVoiceRecordingChatId = 0L
        pendingVoiceRecordingSelectionGeneration = -1L
        voiceRecordingChatAfterPermission(
            granted, chatId, currentSelectedChatId, requestGeneration, currentSelectionGeneration,
        )?.let {
            viewModel.startVoiceRecording(it)
        }
        if (!granted && chatId != 0L && currentSelectedChatId == chatId) {
            Toast.makeText(context, "Разрешите доступ к микрофону для записи голосового сообщения", Toast.LENGTH_LONG).show()
        }
    }
    val requestVoiceRecording: (Long) -> Unit = { chatId ->
        if (chatId != 0L && selectedChatId == chatId) {
            val permissionGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (permissionGranted) {
                viewModel.startVoiceRecording(chatId)
            } else {
                pendingVoiceRecordingChatId = chatId
                pendingVoiceRecordingSelectionGeneration = state.selectionGeneration
                voiceRecordingPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
    LaunchedEffect(selectedChatId) {
        pendingVoiceRecordingChatId = pendingVoicePermissionChatAfterNavigation(
            pendingChatId = pendingVoiceRecordingChatId,
            selectedChatId = selectedChatId,
        )
        if (pendingVoiceRecordingChatId == 0L) pendingVoiceRecordingSelectionGeneration = -1L
    }
    LaunchedEffect(selectedChatId, state.voiceRecording.chatId) {
        val recordingChatId = state.voiceRecording.chatId
        if (shouldCancelVoiceRecordingForChatChange(recordingChatId, selectedChatId)) {
            viewModel.cancelVoiceRecording(recordingChatId)
        }
    }
    LaunchedEffect(incomingNotificationRoute, state.sessionRestoreComplete, state.authorization) {
        val sessionDecision = decidePendingNotificationSessionRestore(
            restoreComplete = state.sessionRestoreComplete,
            authorizationReady = state.authorization == AuthorizationUiStep.Ready,
        )
        if (incomingNotificationRoute != null &&
            sessionDecision == PendingNotificationSessionDecision.Discard
        ) {
            onDismissNotification()
        }
    }
    LaunchedEffect(
        incomingNotificationRoute,
        state.authorization,
        state.accountIdentityResolved,
        state.accountUserId,
        state.chatsLoaded,
        state.chats,
        state.chatPagination,
    ) {
        val resolution = com.chitik.telegram.notifications.resolveNotificationRoute(
            route = incomingNotificationRoute,
            authorized = state.authorization == AuthorizationUiStep.Ready,
            accountIdentityResolved = state.accountIdentityResolved,
            activeAccountUserId = state.accountUserId,
            chatsLoaded = state.chatsLoaded,
            availableChatIds = state.chats.map(ChatListEntry::id),
            chatListExhausted = state.chatPagination.exhausted && !state.chatPagination.loading,
        )
        when (resolution) {
            NotificationRouteResolution.Wait -> {
                if (state.authorization == AuthorizationUiStep.Ready && !state.chatPagination.loading) {
                    if (!state.chatPagination.loaded && state.chatPagination.error == null) {
                        viewModel.loadChats()
                    } else if (state.chatPagination.loaded && state.chatPagination.error == null) {
                        viewModel.loadNextChatsPage()
                    }
                }
            }
            is NotificationRouteResolution.OpenChat -> {
                selectChat(resolution.chatId)
                showContacts = false
                loadChat(resolution.chatId)
                onDismissNotification()
            }
            NotificationRouteResolution.Discard -> onDismissNotification()
        }
    }
    LaunchedEffect(
        activityStateRestored,
        state.sessionRestoreComplete,
        state.authorization,
        state.accountUserId,
        state.busy,
        state.loadingHistoryBefore,
        selectedChatId,
        selectedChatAccountUserId,
        state.accountIdentityResolved,
        state.messages,
        incomingLink,
        incomingNotificationRoute,
        showContacts,
        showGlobalMessageSearch,
    ) {
        val restoredChatId = selectedChatId
        if (chatSelectionBelongsToActiveAccount(
                selectedChatAccountUserId = selectedChatAccountUserId.takeIf { it > 0L },
                accountIdentityResolved = state.sessionRestoreComplete && state.accountIdentityResolved,
                activeAccountUserId = state.accountUserId,
            ) && shouldLoadRestoredSelectedChat(
                activityStateRestored = activityStateRestored,
                sessionRestoreComplete = state.sessionRestoreComplete,
                authorizationReady = state.authorization == AuthorizationUiStep.Ready,
                selectedChatId = restoredChatId,
                hasCachedMessages = state.messages.containsKey(restoredChatId),
                explicitlyLoadedForChat = lastExplicitChatLoadId == restoredChatId,
                hasPendingLink = incomingLink != null,
            ) && !state.busy &&
            !state.loadingHistoryBefore.containsKey(restoredChatId) &&
            incomingNotificationRoute == null && !showContacts && !showGlobalMessageSearch
        ) {
            loadChat(restoredChatId)
        }
    }
    val queuePickedMedia: (Uri?) -> Unit = { uri ->
        val chatId = selectedChatId
        val accountUserId = draftAccountUserId
        val caption = draft
        if (uri != null && chatId != 0L) {
            viewModel.sendMediaFromUri(chatId, uri, caption) { accepted ->
                if (accepted && draftForChat(draftsByChatId, accountUserId, chatId) == caption) {
                    draftsByChatId = updateDraftForChat(draftsByChatId, accountUserId, chatId, "")
                }
            }
        }
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
        queuePickedMedia,
    )
    val documentPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
        queuePickedMedia,
    )
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    activeLocationRequest?.cancel()
                    activeLocationRequest = null
                    pendingLocationChatId = 0L
                    activeVoiceRecordingChatId?.let { chatId -> viewModel.cancelVoiceRecording(chatId) }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }
    DisposableEffect(lifecycleOwner, selectedChatId, state.accountUserId, viewModel) {
        if (lifecycleOwner == null) {
            viewModel.setNotificationVisibility(false, null)
            onDispose { viewModel.setNotificationVisibility(false, null) }
        } else {
            fun updateVisibility(foreground: Boolean) {
                viewModel.setNotificationVisibility(
                    foreground = foreground,
                    chatId = selectedChatId.takeIf { it != 0L },
                )
            }
            updateVisibility(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        updateVisibility(true)
                        viewModel.recoverConnectionIfNeeded()
                    }
                    Lifecycle.Event.ON_STOP -> updateVisibility(false)
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                viewModel.setNotificationVisibility(false, null)
            }
        }
    }
    DisposableEffect(selectedChatId) {
        onDispose {
            activeLocationRequest?.cancel()
            activeLocationRequest = null
            pendingLocationChatId = 0L
        }
    }
    LaunchedEffect(state.failedTextSendId, state.failedTextSendText, selectedChatId) {
        val failedId = state.failedTextSendId
        if (failedId != null && failedId != lastRestoredFailureId &&
            selectedChatId == state.outbox[failedId]?.chatId) {
            if (draft.isBlank()) setCurrentDraft(state.failedTextSendText.orEmpty())
            lastRestoredFailureId = failedId
        }
    }
    val sendCurrentLocation: (Long) -> Unit = { chatId ->
        activeLocationRequest?.cancel()
        activeLocationRequest = requestCurrentLocation(context) { result ->
            if (selectedChatId == chatId) {
                result.onSuccess { point ->
                    viewModel.sendLocation(chatId, point.latitude, point.longitude, point.accuracyRadiusMeters)
                }.onFailure {
                    viewModel.reportLocationError("Unable to get current location")
                }
            }
        }
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val chatId = pendingLocationChatId
        pendingLocationChatId = 0L
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted && chatId != 0L && selectedChatId == chatId) sendCurrentLocation(chatId)
        else if (chatId != 0L && selectedChatId == chatId) viewModel.reportLocationError("Location permission is required to send your location")
    }
    var showForwardTargets by remember { mutableStateOf(false) }
    var forwardingSourceChatId by remember { mutableLongStateOf(0L) }
    var forwardingMessageIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var profilePeerId by rememberSaveable { mutableLongStateOf(0L) }
    // Invite URLs stay in ordinary in-memory Compose state and never enter saved instance state.
    var profileInviteLink by remember(state.accountUserId) { mutableStateOf<Pair<Long, String>?>(null) }
    var profileInviteLinkStatus by remember(state.accountUserId) { mutableStateOf<Pair<Long, String>?>(null) }
    val currentProfilePeerId by rememberUpdatedState(profilePeerId)
    LaunchedEffect(profilePeerId) {
        profileInviteLink = profileInviteLink?.takeIf { it.first == profilePeerId }
        profileInviteLinkStatus = profileInviteLinkStatus?.takeIf { it.first == profilePeerId }
    }
    LaunchedEffect(state.authorization) {
        if (state.authorization != AuthorizationUiStep.Ready) {
            profileInviteLink = null
            profileInviteLinkStatus = null
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.inviteLinkEvents.collect { event ->
            when (event) {
                is ChatInviteLinkNativeEvent.Exported -> {
                    if (currentProfilePeerId == event.chatId) {
                        profileInviteLink = event.chatId to event.link
                        profileInviteLinkStatus = null
                    }
                }
                is ChatInviteLinkNativeEvent.Revoked -> {
                    if (profileInviteLink?.first == event.chatId) profileInviteLink = null
                    if (currentProfilePeerId == event.chatId) {
                        profileInviteLinkStatus = event.chatId to "Invite link revoked"
                    }
                }
                is ChatInviteLinkNativeEvent.Failed -> Unit
            }
        }
    }
    var previousAuthorizationReady by remember { mutableStateOf(state.authorization == AuthorizationUiStep.Ready) }
    LaunchedEffect(state.selectionGeneration, state.authorization) {
        showForwardTargets = false
        forwardingMessageIds = emptyList()
        if (replySelectionGeneration != state.selectionGeneration || state.authorization != AuthorizationUiStep.Ready) {
            replyToMessageId = null
            replyToPreview = null
            jumpToMessageId = null
            replySelectionGeneration = state.selectionGeneration
        }
    }
    LaunchedEffect(state.authorization) {
        val authorizationReady = state.authorization == AuthorizationUiStep.Ready
        if (shouldResetNavigationAfterAuthorizationChange(
                wasAuthorizationReady = previousAuthorizationReady,
                isAuthorizationReady = authorizationReady,
            )) {
            selectChat(0L)
            showContacts = false
            showGlobalMessageSearch = false
            profilePeerId = 0L
            draftsByChatId = emptyMap()
            replyToMessageId = null
            replyToPreview = null
            jumpToMessageId = null
            pendingLocationChatId = 0L
        }
        previousAuthorizationReady = authorizationReady
    }
    LaunchedEffect(
        state.sessionRestoreComplete,
        state.accountIdentityResolved,
        state.accountUserId,
        selectedChatId,
        selectedChatAccountUserId,
    ) {
        if (shouldClearChatSelectionForAccountMismatch(
                selectedChatId = selectedChatId,
                selectedChatAccountUserId = selectedChatAccountUserId.takeIf { it > 0L },
                accountIdentityResolved = state.sessionRestoreComplete && state.accountIdentityResolved,
                activeAccountUserId = state.accountUserId,
            )
        ) {
            selectChat(0L)
            showContacts = false
            showGlobalMessageSearch = false
            profilePeerId = 0L
            replyToMessageId = null
            replyToPreview = null
            jumpToMessageId = null
            pendingLocationChatId = 0L
        }
    }
    LaunchedEffect(state.lastEventType, state.lastEventPayload) {
        if (state.lastEventType == "chat_left") {
            val chatId = runCatching {
                org.json.JSONObject(state.lastEventPayload)
                    .optJSONObject("payload")
                    ?.optLong("chat_id")
            }.getOrNull()
            if (chatId != null && chatId == selectedChatId) {
                setCurrentDraft("")
                selectChat(0L)
                profilePeerId = 0L
                replyToMessageId = null
                replyToPreview = null
                jumpToMessageId = null
            }
        }
    }
    var confirmedJoinIntent by remember(incomingLink) { mutableStateOf<TelegramJoinInviteIntent?>(null) }

    when {
        !authorizationUiCanOpen(state.libraryLoaded, state.sessionRestoreComplete) -> StartupScreen(state)

        state.authorization != AuthorizationUiStep.Ready -> AuthorizationScreen(
            state = AuthorizationUiState(
                authorization = state.authorization,
                loginCodeDeliveryMethod = state.loginCodeDeliveryMethod,
                retryRemainingSeconds = state.authorizationRetryRemainingSeconds,
                isTelegramConfigured = state.telegramConfigured,
                isLoading = state.busy,
                error = state.error,
            ),
            onStart = viewModel::sendStartCommand,
            onSubmitPhoneNumber = viewModel::submitPhoneNumber,
            onSubmitCode = viewModel::submitCode,
            onSubmitPassword = viewModel::submitPassword,
            onBack = {
                if (state.telegramConfigured) {
                    selectChat(0L)
                    viewModel.restartAuthorization()
                }
            },
        )

        showGlobalMessageSearch -> GlobalMessageSearchScreen(
            state = state.globalMessageSearch,
            chatTitle = { chatId ->
                state.chats.firstOrNull { it.id == chatId }?.title ?: "Chat $chatId"
            },
            onBack = {
                showGlobalMessageSearch = false
                viewModel.clearGlobalMessageSearch()
            },
            onSearch = viewModel::searchAllMessages,
            onOpenResult = { result: GlobalMessageSearchResultUi ->
                showGlobalMessageSearch = false
                selectChat(result.chatId)
                jumpToMessageId = result.messageId.toString()
                replyToMessageId = null
                replyToPreview = null
                markExplicitChatLoad(result.chatId)
                viewModel.loadMessagesBefore(result.chatId, result.messageId + 1L)
                viewModel.loadPinnedMessages(result.chatId)
            },
        )

        selectedChatId == 0L && showContacts -> ContactsScreen(
            contacts = state.contacts,
            total = state.contactTotal,
            isLoading = state.contactsLoading,
            error = state.error,
            onBack = { showContacts = false },
            onRefresh = { viewModel.loadContacts(offset = 0) },
            onLoadMore = { viewModel.loadContacts(offset = state.contacts.size) },
            onSearchTelegram = { query -> viewModel.loadContacts(offset = 0, query = query) },
            onClearTelegramSearch = { viewModel.loadContacts(offset = 0) },
            searchingQuery = state.contactsSearchQuery,
            onContactSelected = { contact ->
                selectChat(contact.userId)
                replyToMessageId = null
                replyToPreview = null
                jumpToMessageId = null
                loadChat(contact.userId)
            },
        )

        selectedChatId == 0L -> ChatListScreen(
            chats = state.chats.map { chat ->
                chat.copy(
                    activityStatus = com.chitik.telegram.nativebridge.chatActivityStatus(
                        state.chatActivities[chat.id].orEmpty(),
                    ),
                )
            },
            selectedChatId = null,
            isLoading = state.busy || state.chatPagination.loading,
            error = state.error ?: state.chatPagination.error.takeIf { state.chats.isEmpty() },
            onRefresh = {
                if (state.chatPagination.error != null) viewModel.retryChatsPage()
                else viewModel.loadChats()
            },
            hasMoreChats = state.chatPagination.nextCursor != null && !state.chatPagination.exhausted,
            isLoadingMoreChats = state.chatPagination.loading && state.chatsLoaded,
            chatPageError = state.chatPagination.error.takeIf { state.chats.isNotEmpty() },
            onLoadMoreChats = viewModel::loadNextChatsPage,
            onRetryChatPage = viewModel::retryChatsPage,
            showEnableNotifications = showEnableNotifications,
            onEnableNotifications = onEnableNotifications,
            onOpenContacts = {
                showContacts = true
                viewModel.loadContacts(offset = 0)
            },
            onOpenMessageSearch = {
                showGlobalMessageSearch = true
            },
            onLogout = {
                onDismissNotification()
                selectChat(0L)
                showContacts = false
                showGlobalMessageSearch = false
                draftsByChatId = emptyMap()
                replyToMessageId = null
                replyToPreview = null
                jumpToMessageId = null
                viewModel.logout()
            },
            onChatSelected = { chatId ->
                selectChat(chatId)
                replyToMessageId = null
                replyToPreview = null
                jumpToMessageId = null
                loadChat(chatId)
            },
        )

        else -> {
            val chat = state.chats.firstOrNull { it.id == selectedChatId }
            val contact = state.contacts.firstOrNull { it.userId == selectedChatId }
            val rawMessages = state.messages[selectedChatId].orEmpty()
            val messagesById = rawMessages.associateBy { it.id }
            val messages = rawMessages.map { message ->
                val pollId = message.poll?.id
                val replyId = message.replyToMessageId
                val original = replyId?.let(messagesById::get)
                val summary = replyId?.let {
                    if (original == null) "Сообщение $it недоступно"
                    else {
                        val sender = if (original.isOutgoing) "Вы"
                        else original.senderId.takeIf { id -> id != 0L }?.let { id -> "Пользователь $id" } ?: "Пользователь"
                        val body = original.text.takeIf(String::isNotBlank)
                            ?: original.attachments.firstOrNull()?.kind?.name?.lowercase()
                            ?: "Медиа"
                        "$sender: $body"
                    }
                }
                message.copy(
                    pollVoting = pollId != null && pollId in state.votingPollIds,
                    pollError = pollId?.let(state.pollVoteErrors::get),
                    replyToSummary = summary,
                )
            }

            ConversationScreen(
                state = ConversationScreenState(
                    chatId = selectedChatId.toString(),
                    chatTitle = chat?.title ?: contact?.displayName.orEmpty(),
                    messages = messages,
                    activityStatus = com.chitik.telegram.nativebridge.chatActivityStatus(
                        state.chatActivities[selectedChatId].orEmpty(),
                    ),
                    draft = draft,
                    loading = state.busy,
                    sending = state.mediaImportInProgress ||
                        (state.sendingText && state.activeTextSendChatId == selectedChatId),
                    sendStatus = if (state.mediaImportInProgress) "Подготовка файла…" else
                        state.textSendStatusForChat(selectedChatId),
                    outgoingMediaSend = state.mediaSendForChat(selectedChatId),
                    voiceRecordingChatId = state.voiceRecording.chatId,
                    voiceRecordingDurationMs = state.voiceRecording.durationMs,
                    voiceRecordingError = voiceErrorForSelectedChat(
                        state.voiceRecording.error,
                        state.voiceRecording.errorChatId,
                        selectedChatId,
                    ),
                    error = state.textSendError ?: state.error,
                    pendingReactionKeys = state.pendingReactionKeys,
                    reactionErrors = state.reactionErrors,
                    forwardingError = state.forwardError,
                    forwardSuccessCount = state.forwardSuccessCount,
                    selectionGeneration = state.selectionGeneration,
                    deletingMessages = state.deletingMessages,
                    deleteError = state.deleteError,
                    messageMutationPending = state.messageMutationPending,
                    messageMutationError = state.messageMutationError,
                    messageMutationChatId = state.messageMutationChatId,
                    messageMutationMessageId = state.messageMutationMessageId,
                    messageMutationSuccessCount = state.messageMutationSuccessCount,
                    messageMutationSuccessChatId = state.messageMutationSuccessChatId,
                    messageMutationSuccessMessageId = state.messageMutationSuccessMessageId,
                    capabilities = state.chatCapabilities[selectedChatId] ?: ChatCapabilitiesUi(),
                    pinnedMessageIds = state.pinnedMessages[selectedChatId].orEmpty().map(Long::toString),
                    pendingPinnedMessageIds = state.pendingPinnedMessageIds
                        .filter { it.startsWith("$selectedChatId:") }
                        .map { it.substringAfter(':') }
                        .toSet(),
                    pinnedError = state.pinnedFailureKey
                        ?.takeIf { it.startsWith("$selectedChatId:") }
                        ?.let { key -> "Сообщение #${key.substringAfter(':')}: ${state.pinnedError.orEmpty()}" },
                    historyPageLoadingBeforeMessageId = state.loadingHistoryBefore[selectedChatId],
                    historyPageCompletedBeforeMessageId = state.completedHistoryBefore[selectedChatId],
                    historyPageError = state.historyPageErrors[selectedChatId],
                    replyingToMessageId = replyToMessageId?.toString(),
                    replyingToPreview = replyToPreview,
                    jumpToMessageId = jumpToMessageId,
                ),
                onBack = {
                    selectChat(0L)
                    replyToMessageId = null
                    replyToPreview = null
                    jumpToMessageId = null
                },
                onDraftChange = ::setCurrentDraft,
                onReplyMessage = { message ->
                    replyToMessageId = message.id.toLongOrNull()
                    replyToPreview = message.text.takeIf(String::isNotBlank)
                        ?: message.attachments.firstOrNull()?.kind?.name?.lowercase()
                        ?: "Медиа"
                },
                onCancelReply = {
                    replyToMessageId = null
                    replyToPreview = null
                },
                onOpenReplyTarget = { targetId ->
                    jumpToMessageId = targetId
                    if (replyTargetIndex(messages, targetId) < 0) {
                        markExplicitChatLoad(selectedChatId)
                        targetId.toLongOrNull()?.takeIf { it in 1 until Long.MAX_VALUE }?.let {
                            viewModel.loadMessagesBefore(selectedChatId, it + 1L)
                        }
                        Toast.makeText(context, "Загружаю исходное сообщение", Toast.LENGTH_SHORT).show()
                    }
                },
                onJumpComplete = { jumpToMessageId = null },
                onPickPhotoOrVideo = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                    )
                },
                onPickDocument = { documentPickerLauncher.launch(arrayOf("*/*")) },
                onRetryMediaSend = viewModel::retryMediaSend,
                onCancelMediaSend = viewModel::cancelMediaSend,
                onStartVoiceRecording = requestVoiceRecording,
                onStopVoiceRecording = { chatId ->
                    if (selectedChatId == chatId && state.voiceRecording.chatId == chatId) {
                        viewModel.stopAndSendVoiceRecording(chatId)
                    }
                },
                onCancelVoiceRecording = { chatId ->
                    if (state.voiceRecording.chatId == chatId) viewModel.cancelVoiceRecording(chatId)
                },
                onSend = { chatId, text ->
                    chatId.toLongOrNull()?.let { numericChatId ->
                        val target = replyToMessageId
                        if (target != null) {
                            if (viewModel.replyMessage(numericChatId, target, text)) {
                                setCurrentDraft("")
                                replyToMessageId = null
                                replyToPreview = null
                            }
                        } else if (viewModel.sendText(numericChatId, text)) {
                            setCurrentDraft("")
                        }
                    }
                },
                onPollVote = viewModel::votePoll,
                onEditMessage = viewModel::editMessage,
                onDeleteMessageForEveryone = viewModel::deleteMessageForEveryone,
                onDeleteMessageForMe = viewModel::deleteMessageForMe,
                onReaction = viewModel::setMessageReaction,
                onSendLocation = { chatId ->
                    val numericChatId = chatId.toLongOrNull() ?: return@ConversationScreen
                    val granted =
                        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (granted) sendCurrentLocation(numericChatId) else {
                        pendingLocationChatId = numericChatId
                        locationPermissionLauncher.launch(arrayOf(
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.ACCESS_FINE_LOCATION,
                        ))
                    }
                },
                onOpenLocation = { location ->
                    val point = location.point ?: return@ConversationScreen
                    val label = when (location) {
                        is ConversationLocationUi.Point -> "Location"
                        is ConversationLocationUi.Venue -> location.title
                    }
                    if (!openLocationInMap(context, point.latitude, point.longitude, label)) {
                        viewModel.reportLocationError("No map application is available")
                    }
                },
                onForward = { sourceChatId, messageIds ->
                    forwardingSourceChatId = sourceChatId
                    forwardingMessageIds = messageIds
                    showForwardTargets = messageIds.isNotEmpty()
                },
                onDelete = viewModel::deleteMessages,
                onCopy = { text ->
                    if (text.isNotBlank()) {
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            ?.setPrimaryClip(android.content.ClipData.newPlainText("Telegram messages", text))
                        Toast.makeText(context, "Сообщения скопированы", Toast.LENGTH_SHORT).show()
                    }
                },
                onRetry = {
                    markExplicitChatLoad(selectedChatId)
                    viewModel.loadMessages(selectedChatId)
                },
                onTogglePin = { chatId, messageId, isPinned ->
                    val parsedChat = chatId.toLongOrNull()
                    val parsedMessage = messageId.toLongOrNull()
                    if (parsedChat != null && parsedMessage != null) {
                        viewModel.toggleMessagePin(parsedChat, parsedMessage, isPinned)
                    }
                },
                onJumpToPinned = { messageId ->
                    jumpToMessageId = messageId
                    if (messages.none { it.id == messageId }) {
                        markExplicitChatLoad(selectedChatId)
                        messageId.toLongOrNull()?.takeIf { it > 0 && it < Long.MAX_VALUE }?.let {
                            viewModel.loadMessagesBefore(selectedChatId, it + 1L)
                        }
                    }
                },
                onOpenProfile = {
                    profilePeerId = selectedChatId
                    viewModel.loadProfile(selectedChatId)
                },
                onDownloadMedia = { messageId, attachmentIndex, retry ->
                    viewModel.downloadMedia(
                        chatId = selectedChatId,
                        messageId = messageId,
                        attachmentIndex = attachmentIndex,
                        retry = retry,
                    )
                },
                onCancelMedia = { messageId, attachmentIndex ->
                    viewModel.cancelMediaDownload(
                        chatId = selectedChatId,
                        messageId = messageId,
                        attachmentIndex = attachmentIndex,
                    )
                },
                onOpenDocument = { attachment ->
                    when (MediaFileOpener.open(context, attachment)) {
                        OpenMediaResult.Opened -> Unit
                        OpenMediaResult.MissingFile -> Toast.makeText(
                            context,
                            "Файл больше не находится в кэше",
                            Toast.LENGTH_SHORT,
                        ).show()
                        OpenMediaResult.UnsafePath -> Toast.makeText(
                            context,
                            "Открытие файла заблокировано",
                            Toast.LENGTH_SHORT,
                        ).show()
                        OpenMediaResult.NoHandler -> Toast.makeText(
                            context,
                            "Нет приложения для этого типа файла",
                            Toast.LENGTH_SHORT,
                        ).show()
                        is OpenMediaResult.Failed -> Toast.makeText(
                            context,
                            "Не удалось открыть файл",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }
    }
    if (profilePeerId != 0L) {
        PeerProfileDialog(
            profile = state.profiles[profilePeerId],
            loading = state.profileLoadingPeerId == profilePeerId,
            error = state.profileError ?: state.error,
            onDismiss = { profilePeerId = 0L },
            onLeaveChat = viewModel::leaveChat,
            canBanUsers = state.chatCapabilities[profilePeerId]?.canBanUsers,
            canChangeInfo = state.chatCapabilities[profilePeerId]?.canChangeInfo,
            chatAboutBusy = state.chatAboutPendingChatId == profilePeerId,
            onEditChatAbout = viewModel::editChatAbout,
            accountUserId = state.accountUserId,
            onKickMember = viewModel::kickChatMember,
            inviteLink = profileInviteLink?.takeIf { it.first == profilePeerId }?.second,
            inviteLinkBusy = state.inviteLinkPendingChatId == profilePeerId,
            inviteLinkStatus = profileInviteLinkStatus?.takeIf { it.first == profilePeerId }?.second
                ?: state.inviteLinkError?.takeIf { state.inviteLinkErrorChatId == profilePeerId },
            onExportInviteLink = { chatId ->
                profileInviteLinkStatus = null
                viewModel.exportChatInviteLink(chatId, state.profiles[chatId]?.canInviteUsers)
            },
            onRevokeInviteLink = { chatId, link ->
                viewModel.revokeChatInviteLink(chatId, link, state.profiles[chatId]?.canInviteUsers)
            },
        )
    }
    if (showForwardTargets) {
        AlertDialog(
            onDismissRequest = { showForwardTargets = false },
            title = { Text("Куда переслать?") },
            text = {
                androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    val sourceMessages = state.messages[forwardingSourceChatId].orEmpty()
                        .associateBy { it.id.toLongOrNull() }
                    val requiresMedia = forwardingMessageIds.any { messageId ->
                        sourceMessages[messageId]?.attachments?.isNotEmpty() != false
                    }
                    items(
                        state.chats.filter { target ->
                            target.id != forwardingSourceChatId &&
                                target.capabilities.canSendNow == true &&
                                (!requiresMedia || target.capabilities.canSendMedia == true)
                        },
                        key = { it.id },
                    ) { target ->
                        TextButton(
                            onClick = {
                                viewModel.forwardMessages(forwardingSourceChatId, forwardingMessageIds, target.id)
                                showForwardTargets = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(target.title, maxLines = 1) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showForwardTargets = false }) { Text("Закрыть") } },
        )
    }
    incomingLink?.let { link ->
        val title = if (link.requiresConfirmation) "Review Telegram invite" else "Telegram link received"
        val description = when (val target = link.target) {
            is TelegramLinkTarget.Peer -> "Profile link for @${target.username}; peer resolution is required before opening it."
            is TelegramLinkTarget.Message -> "Message ${target.messageId} in @${target.username}."
            is TelegramLinkTarget.PrivateChannelMessage -> "Message ${target.messageId} in private channel ${target.channelId}."
            is TelegramLinkTarget.Invite -> "Invite recognized. Joining will not happen just by opening this link."
            is TelegramLinkTarget.ComposeMessage -> "Compose link received${target.recipient?.let { " for @$it" }.orEmpty()}. The text is not sent automatically."
        }
        AlertDialog(
            onDismissRequest = onDismissLink,
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(description)
                    (link.target as? TelegramLinkTarget.ComposeMessage)?.text?.let { Text(it) }
                    if (confirmedJoinIntent != null) {
                        Text("Confirmation recorded. No join request has been sent.")
                    }
                }
            },
            confirmButton = {
                val inviteRoute = remember(link) { TelegramLinkAppRouter.route(link) }
                if (link.requiresConfirmation && confirmedJoinIntent == null) {
                    TextButton(onClick = {
                        confirmedJoinIntent = TelegramLinkAppRouter.confirmInvite(inviteRoute)
                    }) { Text("Confirm invite") }
                } else {
                    TextButton(onClick = onDismissLink) { Text("Close") }
                }
            },
            dismissButton = if (link.requiresConfirmation && confirmedJoinIntent == null) {
                { TextButton(onClick = onDismissLink) { Text("Cancel") } }
            } else {
                null
            },
        )
    }
}

@Composable
private fun StartupScreen(state: NativeUiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Telegram Rust",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(12.dp))
        if (state.busy) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
        }
        Text(
            text = state.error ?: "Loading native Rust core…",
            color = if (state.error == null) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
        )
    }
}


private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> {
        val base = baseContext
        if (base === this) null else base.findLifecycleOwner()
    }
    else -> null
}
