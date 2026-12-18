package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.db.MessageEntity
import com.example.push.ChatVisibilityTracker
import com.example.push.NotificationHelper
import com.example.ui.components.BrandSupportLogo
import com.example.ui.components.ChangePasswordDialog
import com.example.ui.components.ChatBubbleItem
import com.example.ui.components.DateSeparatorPill
import com.example.ui.components.FullScreenImageViewer
import com.example.ui.components.ImagePreviewDialog
import com.example.ui.theme.BrandViolet
import com.example.ui.theme.BrandVioletLight
import com.example.ui.theme.LocalChatPalette
import com.example.util.ImageUtils
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private sealed interface ChatListItem {
    val key: String

    data class MessageRow(
        val message: MessageEntity,
        val isFirstInGroup: Boolean,
        val isLastInGroup: Boolean
    ) : ChatListItem {
        override val key: String = "msg_${message.localKey}"
    }

    data class DateSeparator(
        val id: String,
        val label: String
    ) : ChatListItem {
        override val key: String = "date_$id"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onLoggedOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val palette = LocalChatPalette.current

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }

    var showMenu by remember { mutableStateOf(false) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    // Lifecycle tracking for polling and suppressing notifications while chat is open
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    ChatVisibilityTracker.isChatVisible = true
                    NotificationHelper.cancelNotifications(context)
                    viewModel.setForegroundActive(true)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    ChatVisibilityTracker.isChatVisible = false
                    viewModel.setForegroundActive(false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            ChatVisibilityTracker.isChatVisible = true
            NotificationHelper.cancelNotifications(context)
            viewModel.setForegroundActive(true)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ChatVisibilityTracker.isChatVisible = false
            viewModel.setForegroundActive(false)
        }
    }

    // Request POST_NOTIFICATIONS on Android 13+ at first Chat open
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted && viewModel.shouldPromptNotificationPermission()) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Photo Picker (zero storage permissions)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onImagePicked(uri)
        }
    }

    // Camera capture
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            viewModel.onImagePicked(uri)
        }
        pendingCameraUri = null
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = ImageUtils.createCameraImageUri(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Camera permission is needed to take a photo.")
            }
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    // Build flattened reversed-list items with date separators and grouping
    val chatItems = remember(uiState.messages) {
        buildChatListItems(uiState.messages)
    }

    val isScrolledUp by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 1 ||
                (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset > 60)
        }
    }

    LaunchedEffect(isScrolledUp) {
        viewModel.onScrolledStateChanged(isScrolledUp)
    }

    // Auto-scroll to bottom when user sends a new message (first item changes to mine)
    val newestKey = uiState.messages.firstOrNull()?.localKey
    LaunchedEffect(newestKey) {
        if (!isScrolledUp && chatItems.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    // Trigger older message pagination when scrolling near top of reversed list
    val shouldLoadOlder by remember(chatItems.size, uiState.hasMore, uiState.isLoadingOlder) {
        derivedStateOf {
            if (!uiState.hasMore || uiState.isLoadingOlder || chatItems.isEmpty()) {
                false
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= chatItems.lastIndex - 5
            }
        }
    }

    LaunchedEffect(shouldLoadOlder) {
        if (shouldLoadOlder) {
            viewModel.loadOlderMessages()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            ChatTopBar(
                isTyping = uiState.isAgentTyping,
                showMenu = showMenu,
                onMenuOpen = { showMenu = true },
                onMenuDismiss = { showMenu = false },
                onChangePassword = {
                    showMenu = false
                    viewModel.openChangePasswordDialog()
                },
                onLogout = {
                    showMenu = false
                    viewModel.logout(onLoggedOut)
                }
            )
        },
        bottomBar = {
            ChatComposerBar(
                text = composerText,
                onTextChange = viewModel::onComposerTextChanged,
                onAttachClick = { showAttachSheet = true },
                onSendClick = viewModel::sendTextMessage
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(palette.wallpaper)
        ) {
            AnimatedVisibility(
                visible = uiState.isConnecting,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    color = palette.connectingBannerBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("connecting_banner")
                ) {
                    Text(
                        text = stringResource(R.string.connecting_banner),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = uiState.convStatus == "closed",
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    color = palette.closedBannerBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_closed_banner")
                ) {
                    Text(
                        text = stringResource(R.string.chat_closed_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.closedBannerText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (chatItems.isEmpty() && !uiState.isLoadingOlder) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = palette.agentBubble.copy(alpha = 0.94f),
                            shape = RoundedCornerShape(18.dp),
                            tonalElevation = 2.dp,
                            shadowElevation = 2.dp
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)
                            ) {
                                BrandSupportLogo(size = 48.dp)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = stringResource(R.string.empty_chat_welcome),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = palette.agentBubbleText,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        contentPadding = PaddingValues(vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("chat_message_list")
                    ) {
                        itemsIndexed(
                            items = chatItems,
                            key = { _, item -> item.key },
                            contentType = { _, item ->
                                when (item) {
                                    is ChatListItem.MessageRow -> "message"
                                    is ChatListItem.DateSeparator -> "date"
                                }
                            }
                        ) { _, item ->
                            when (item) {
                                is ChatListItem.MessageRow -> {
                                    ChatBubbleItem(
                                        message = item.message,
                                        isFirstInGroup = item.isFirstInGroup,
                                        isLastInGroup = item.isLastInGroup,
                                        onImageClick = { viewModel.openImageViewer(it) },
                                        onRetryClick = { viewModel.retryMessage(it) }
                                    )
                                }
                                is ChatListItem.DateSeparator -> {
                                    DateSeparatorPill(label = item.label)
                                }
                            }
                        }

                        if (uiState.isLoadingOlder) {
                            item(key = "loading_older") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Scroll to bottom floating button with unread count
                androidx.compose.animation.AnimatedVisibility(
                    visible = isScrolledUp && chatItems.isNotEmpty(),
                    enter = scaleIn() + fadeIn(),
                    exit = scaleOut() + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 14.dp)
                ) {
                    BadgedBox(
                        badge = {
                            if (uiState.unreadScrolledCount > 0) {
                                Badge(
                                    containerColor = BrandViolet,
                                    contentColor = Color.White
                                ) {
                                    Text(uiState.unreadScrolledCount.toString())
                                }
                            }
                        }
                    ) {
                        SmallFloatingActionButton(
                            onClick = {
                                scope.launch {
                                    listState.animateScrollToItem(0)
                                }
                            },
                            shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("scroll_to_bottom_fab")
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.cd_scroll_to_bottom)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAttachSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Send photo",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 4.dp)
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showAttachSheet = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .testTag("attach_gallery_option")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = BrandViolet
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = "Choose from Gallery",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showAttachSheet = false
                            val hasCam = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCam) {
                                val uri = ImageUtils.createCameraImageUri(context)
                                pendingCameraUri = uri
                                cameraLauncher.launch(uri)
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                        .testTag("attach_camera_option")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = BrandViolet
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = "Take Photo with Camera",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    val pendingUri = uiState.pendingImageUri
    if (pendingUri != null) {
        ImagePreviewDialog(
            imageUri = pendingUri,
            initialCaption = composerText,
            onCancel = viewModel::dismissImagePreview,
            onSend = { caption ->
                viewModel.onComposerTextChanged("")
                viewModel.sendPendingImage(caption)
            }
        )
    }

    val viewingMsg = uiState.viewingImageMessage
    if (viewingMsg != null) {
        FullScreenImageViewer(
            message = viewingMsg,
            onDismiss = viewModel::closeImageViewer
        )
    }

    if (uiState.showChangePasswordDialog) {
        ChangePasswordDialog(
            isLoading = uiState.isChangingPassword,
            errorMessage = uiState.changePasswordError,
            onDismiss = viewModel::dismissChangePasswordDialog,
            onSubmit = viewModel::changePassword
        )
    }
}

@Composable
private fun ChatTopBar(
    isTyping: Boolean,
    showMenu: Boolean,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onChangePassword: () -> Unit,
    onLogout: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrandSupportLogo(
                size = 42.dp,
                contentDescription = stringResource(R.string.cd_support_avatar)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isTyping) {
                        stringResource(R.string.typing_subtitle)
                    } else {
                        stringResource(R.string.support_team_subtitle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isTyping) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box {
                IconButton(
                    onClick = onMenuOpen,
                    modifier = Modifier.testTag("chat_overflow_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.cd_more_options)
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = onMenuDismiss
                ) {
                    DropdownMenuItem(
                        text = { Text("Change password") },
                        onClick = onChangePassword,
                        modifier = Modifier.testTag("menu_change_password")
                    )
                    DropdownMenuItem(
                        text = { Text("Logout") },
                        onClick = onLogout,
                        modifier = Modifier.testTag("menu_logout")
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatComposerBar(
    text: String,
    onTextChange: (String) -> Unit,
    onAttachClick: () -> Unit,
    onSendClick: () -> Unit
) {
    val palette = LocalChatPalette.current
    val hasText = text.isNotBlank()

    Surface(
        color = palette.composerBarBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                shadowElevation = 1.dp,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                text = "Message",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = onTextChange,
                            maxLines = 5,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                textDirection = TextDirection.Content
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_message_input")
                        )
                    }

                    IconButton(
                        onClick = onAttachClick,
                        modifier = Modifier.testTag("attach_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AttachFile,
                            contentDescription = stringResource(R.string.cd_attach_file),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = hasText,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut()
            ) {
                Row {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                brush = Brush.linearGradient(
                                    colors = listOf(BrandViolet, BrandVioletLight)
                                )
                            )
                            .clickable(onClick = onSendClick)
                            .testTag("send_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.cd_send_message),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun buildChatListItems(messagesDesc: List<MessageEntity>): List<ChatListItem> {
    if (messagesDesc.isEmpty()) return emptyList()

    val result = ArrayList<ChatListItem>(messagesDesc.size + 8)
    val cal = Calendar.getInstance()
    val todayDayKey = dayKeyForMillis(System.currentTimeMillis(), cal)
    val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yesterdayKey = dayKeyForMillis(yesterdayCal.timeInMillis, cal)
    val dateFormatter = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

    val dayKeys = messagesDesc.map { dayKeyForMillis(it.timeSeconds * 1000L, cal) }

    for (i in messagesDesc.indices) {
        val current = messagesDesc[i]
        val currentDay = dayKeys[i]

        val prevNewer = if (i > 0) messagesDesc[i - 1] else null
        val prevNewerDay = if (i > 0) dayKeys[i - 1] else null
        val nextOlder = if (i < messagesDesc.lastIndex) messagesDesc[i + 1] else null
        val nextOlderDay = if (i < messagesDesc.lastIndex) dayKeys[i + 1] else null

        val isFirstInGroup = nextOlder == null ||
            nextOlder.fromRole != current.fromRole ||
            nextOlderDay != currentDay

        val isLastInGroup = prevNewer == null ||
            prevNewer.fromRole != current.fromRole ||
            prevNewerDay != currentDay

        result.add(
            ChatListItem.MessageRow(
                message = current,
                isFirstInGroup = isFirstInGroup,
                isLastInGroup = isLastInGroup
            )
        )

        // In reverseLayout = true, emitting the DateSeparator right after the oldest message
        // of that day places the pill visually ABOVE that day's first message.
        if (nextOlder == null || nextOlderDay != currentDay) {
            val label = when (currentDay) {
                todayDayKey -> "Today"
                yesterdayKey -> "Yesterday"
                else -> dateFormatter.format(Date(current.timeSeconds * 1000L))
            }
            result.add(ChatListItem.DateSeparator(id = currentDay, label = label))
        }
    }

    return result
}

private fun dayKeyForMillis(millis: Long, reusableCal: Calendar): String {
    reusableCal.timeInMillis = millis
    val year = reusableCal.get(Calendar.YEAR)
    val dayOfYear = reusableCal.get(Calendar.DAY_OF_YEAR)
    return "$year-$dayOfYear"
}
