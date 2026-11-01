package com.bitchat.android.ui

import android.os.Build
// [Goose] Bridge file share events to ViewModel via dispatcher is installed in ChatScreen composition

// [Goose] Installing FileShareDispatcher handler in ChatScreen to forward file sends to ViewModel


import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import com.bitchat.android.R
import com.bitchat.android.geohash.ChannelID
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.ui.placefeed.PlaceFeedSheetPresenter
import com.bitchat.android.ui.media.FullScreenImageViewer
import com.bitchat.android.ui.theme.BitchatMotion
import com.bitchat.android.ui.reactions.ReactionPickerHost
import com.bitchat.android.ui.reactions.rememberReactionPickerState

import android.util.Log
import androidx.compose.material.icons.automirrored.filled.Send
import com.bitchat.android.monero.wallet.WalletSuite
import com.bitchat.android.monero.messaging.MoneroMessageHandler
import com.bitchat.android.monero.bluetooth.MoneroChatTransferManager
import com.bitchat.android.monero.utils.MoneroValidator
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val MoneroStatusBarHeight = 40.dp

private val moneroAmountInputPattern = Regex(
    """^(?:\d+(?:[.,]\d{1,12})?|[.,]\d{1,12})(?:\s*[xX][mM][rR])?$"""
)
private val moneroSuffixPattern = Regex("""\b[xX][mM][rR]\b""")

/**
 * Parses the amount typed in the chat box without accepting arbitrary text or
 * scientific notation. The XMR suffix is intentionally optional for the
 * manual Monero mode, but is what makes auto-detection explicit and safe.
 */
private fun parseMoneroAmountInput(input: String): String? {
    val trimmed = input.trim()
    if (!moneroAmountInputPattern.matches(trimmed)) return null

    val normalized = trimmed
        .replace(Regex("""\s*[xX][mM][rR]\s*$"""), "")
        .trim()
        .replace(',', '.')

    return runCatching {
        if (BigDecimal(normalized).signum() > 0) normalized else null
    }.getOrNull()
}

private fun containsMoneroSuffix(input: String): Boolean =
    moneroSuffixPattern.containsMatchIn(input)

private fun moneroAmountToAtomic(amount: String): Long? = runCatching {
    BigDecimal(amount).movePointRight(12).longValueExact()
}.getOrNull()

/**
 * Main ChatScreen - REFACTORED to use component-based architecture
 * This is now a coordinator that orchestrates the following UI components:
 * - ChatHeader: App bar, navigation, peer counter
 * - MessageComponents: Message display and formatting
 * - InputComponents: Message input and command suggestions
 * - SidebarComponents: Navigation drawer with channels and people
 * - AboutSheet: App info and password prompts
 * - ChatUIUtils: Utility functions for formatting and colors
 */
@Composable
fun ChatScreen(viewModel: ChatViewModel) {
    val colorScheme = MaterialTheme.colorScheme
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val connectedPeers by viewModel.connectedPeers.collectAsStateWithLifecycle()
    val peerNicknames by viewModel.peerNicknames.collectAsStateWithLifecycle()
    val geohashPeople by viewModel.geohashPeople.collectAsStateWithLifecycle()
    val nickname by viewModel.nickname.collectAsStateWithLifecycle()
    val selectedPrivatePeer by viewModel.selectedPrivateChatPeer.collectAsStateWithLifecycle()
    val currentChannel by viewModel.currentChannel.collectAsStateWithLifecycle()
    val joinedChannels by viewModel.joinedChannels.collectAsStateWithLifecycle()
    val hasUnreadChannels by viewModel.unreadChannelMessages.collectAsStateWithLifecycle()
    val hasUnreadPrivateMessages by viewModel.unreadPrivateMessages.collectAsStateWithLifecycle()
    val privateChats by viewModel.privateChats.collectAsStateWithLifecycle()
    val channelMessages by viewModel.channelMessages.collectAsStateWithLifecycle()
    val showCommandSuggestions by viewModel.showCommandSuggestions.collectAsStateWithLifecycle()
    val commandSuggestions by viewModel.commandSuggestions.collectAsStateWithLifecycle()
    val showMentionSuggestions by viewModel.showMentionSuggestions.collectAsStateWithLifecycle()
    val mentionSuggestions by viewModel.mentionSuggestions.collectAsStateWithLifecycle()
    val showAppInfo by viewModel.showAppInfo.collectAsStateWithLifecycle()
    val showMeshPeerListSheet by viewModel.showMeshPeerList.collectAsStateWithLifecycle()
    val privateChatSheetPeer by viewModel.privateChatSheetPeer.collectAsStateWithLifecycle()
    val showVerificationSheet by viewModel.showVerificationSheet.collectAsStateWithLifecycle()
    val showSecurityVerificationSheet by viewModel.showSecurityVerificationSheet.collectAsStateWithLifecycle()
    val legacyPrivateMediaConsent by viewModel.legacyPrivateMediaConsent.collectAsStateWithLifecycle()

    var messageText by remember { mutableStateOf(TextFieldValue("")) }
    var showLocationChannelsSheet by remember { mutableStateOf(false) }

    // ── Monero state ──────────────────────────────────────────────────────
    val walletSuite = viewModel.walletSuite
    val moneroMessageHandler = viewModel.moneroMessageHandler
    val isMoneroModeActive = viewModel.isMoneroModeActive
    val walletStatusMessage = viewModel.walletStatusMessage
    val isWalletReady = viewModel.isWalletReady
    val peerMoneroAddresses by viewModel.peerMoneroAddresses.collectAsStateWithLifecycle()
    val moneroChatTransferManager = viewModel.moneroChatTransferManager
    val myWalletAddress by viewModel.myWalletAddress.collectAsStateWithLifecycle()
    val showDaemonConfigDialog = viewModel.showDaemonConfigDialog
    val daemonConfigLoading = viewModel.daemonConfigLoading
    val currentBalance = viewModel.currentBalance
    val isSyncing = viewModel.isSyncing
    val syncProgress = viewModel.syncProgress
    val transactionHistory by viewModel.transactionHistory.collectAsStateWithLifecycle()
    val isTransactionHistoryLoading by viewModel.isTransactionHistoryLoading.collectAsStateWithLifecycle()
    val transactionHistoryError by viewModel.transactionHistoryError.collectAsStateWithLifecycle()
    var showMoneroConfirmDialog by remember { mutableStateOf(false) }
    var pendingMoneroAmount by remember { mutableStateOf("") }
    var pendingMoneroFeeAtomic by remember { mutableStateOf<Long?>(null) }
    var pendingMoneropeer by remember { mutableStateOf("") }
    var pendingMoneroAddress by remember { mutableStateOf("") }
    var isPreparingMoneroTransaction by remember { mutableStateOf(false) }
    var isMoneroSendInProgress by remember { mutableStateOf(false) }
    var showTransactionHistorySheet by remember { mutableStateOf(false) }
    var showRestoreWalletDialog by remember { mutableStateOf(false) }
    // ── End Monero state ──────────────────────────────────────────────────
    var showPlaceFeedSheet by remember { mutableStateOf(false) }
    // Triple-tapping the logo asks first: the same logo opens App Info on a
    // single tap, so a fumbled tap must never be able to wipe the device.
    var showPanicConfirmation by remember { mutableStateOf(false) }
    var showUserSheet by remember { mutableStateOf(false) }
    var selectedUserForSheet by remember { mutableStateOf("") }
    var selectedMessageForSheet by remember { mutableStateOf<BitchatMessage?>(null) }
    var showFullScreenImageViewer by remember { mutableStateOf(false) }
    var viewerImagePaths by remember { mutableStateOf(emptyList<String>()) }
    var initialViewerIndex by remember { mutableStateOf(0) }
    var forceScrollToBottom by remember { mutableStateOf(false) }
    var isScrolledUp by remember { mutableStateOf(false) }
    val reactionPicker = rememberReactionPickerState()
    val replyTargets by viewModel.replyTargets.collectAsStateWithLifecycle()
    val replyLabels = com.bitchat.android.ui.replies.rememberReplyPreviewLabels()
    val bridgeUiState by viewModel.bridgeUiState.collectAsStateWithLifecycle()

    LaunchedEffect(selectedPrivatePeer) {
        messageText = TextFieldValue(
            selectedPrivatePeer
                ?.let(viewModel::conversationDraft)
                .orEmpty()
        )
    }

    val isConnected by viewModel.isConnected.collectAsStateWithLifecycle()

    // Get location channel info for timeline switching
    val selectedLocationChannel by viewModel.selectedLocationChannel.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val liveVoiceManager = remember(context) {
        com.bitchat.android.features.voice.LiveVoiceManager.getInstance(context)
    }
    val isMeshTimeline =
        currentChannel == null &&
            selectedLocationChannel is ChannelID.Mesh &&
            selectedPrivatePeer == null &&
            privateChatSheetPeer == null

    val processLifecycleOwner = remember { ProcessLifecycleOwner.get() }
    DisposableEffect(processLifecycleOwner) {
        val lifecycle = processLifecycleOwner.lifecycle
        val observer = object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                liveVoiceManager.setAppForeground(true)
            }

            override fun onStop(owner: LifecycleOwner) {
                liveVoiceManager.setAppForeground(false)
            }
        }

        lifecycle.addObserver(observer)

        onDispose {
            lifecycle.removeObserver(observer)
            liveVoiceManager.setAppForeground(false)
        }
    }

    LaunchedEffect(isMeshTimeline, privateChatSheetPeer, selectedPrivatePeer) {
        when {
            privateChatSheetPeer != null -> liveVoiceManager.showDirectMessage(privateChatSheetPeer!!)
            selectedPrivatePeer != null -> liveVoiceManager.showDirectMessage(selectedPrivatePeer!!)
            isMeshTimeline -> liveVoiceManager.showPublicMesh()
            else -> liveVoiceManager.clearVisibleConversation()
        }
    }

    // Determine what messages to show based on current context (unified timelines)
    // Legacy private chat timeline removed - private chats now exclusively use PrivateChatSheet
    val displayMessages = when {
        currentChannel != null -> channelMessages[currentChannel] ?: emptyList()
        else -> {
            val locationChannel = selectedLocationChannel
            if (locationChannel is com.bitchat.android.geohash.ChannelID.Location) {
                val geokey = "geo:${locationChannel.channel.geohash}"
                channelMessages[geokey] ?: emptyList()
            } else {
                messages // Mesh timeline
            }
        }
    }

    // Identity of the timeline on screen, derived exactly like displayMessages above. Drives the
    // per-conversation scroll position and animation state in MessagesList.
    val conversationKey = when {
        currentChannel != null -> "channel:$currentChannel"
        else -> {
            val locationChannel = selectedLocationChannel
            if (locationChannel is com.bitchat.android.geohash.ChannelID.Location) {
                "geo:${locationChannel.channel.geohash}"
            } else {
                "mesh"
            }
        }
    }

    val composerKey = com.bitchat.android.ui.replies.timelineComposerKey(conversationKey)
    val replyTarget = replyTargets[composerKey]
    val replyAccent = com.bitchat.android.ui.replies.quoteAccentColor(
        quotedSender = replyTarget?.sender.orEmpty(),
        quoted = replyTarget?.let { target -> displayMessages.lastOrNull { it.id == target.messageID } },
        isOwnName = replyTarget?.sender == nickname
    )

    val knownMentionPeers = remember(
        currentChannel,
        selectedLocationChannel,
        connectedPeers,
        peerNicknames,
        geohashPeople,
    ) {
        if (
            currentChannel == null && selectedLocationChannel is ChannelID.Location
        ) {
            val duplicateNames = duplicateGeohashBaseNames(geohashPeople)
            geohashPeople.mapNotNull { person ->
                if (isUnannouncedNickname(person.displayName)) return@mapNotNull null
                val displayName = disambiguatedGeohashDisplayName(person, duplicateNames)
                displayName to PeerIdentity.nostr(person.id)
            }
        } else {
            connectedPeers.mapNotNull { peerID ->
                peerNicknames[peerID]?.let { displayName ->
                    displayName to PeerIdentity.mesh(peerID)
                }
            }
        }
    }
    val mentionPeerIdentities = rememberMentionPeerIdentities(
        displayMessages, knownMentionPeers, conversationKey
    )

    // Determine whether to show media buttons (only hide in geohash location chats)
    val showMediaButtons = when {
        currentChannel != null -> true
        else -> selectedLocationChannel !is com.bitchat.android.geohash.ChannelID.Location
    }

    // Use WindowInsets to handle keyboard properly

    // ── Monero transaction sender ─────────────────────────────────────────
    fun sendMoneroTransaction(amount: String, peer: String, toAddress: String, cachedBalance: Long, cachedUnlocked: Long) {
        if (isMoneroSendInProgress) return
        isMoneroSendInProgress = true
        Log.d("ChatScreen", "=== MONERO SEND INITIATED ===")
        Log.d("ChatScreen", "Amount to send: $amount")
        viewModel.addSystemMessage("⏳ Preparing transaction of $amount XMR...")
        val activeWallet = walletSuite
        if (activeWallet == null) {
            isMoneroSendInProgress = false
            viewModel.addSystemMessage("❌ Wallet is not ready")
            return
        }
        activeWallet.sendTransaction(
            toAddress,
            amount,
            cachedBalance,
            cachedUnlocked,
            object : WalletSuite.TransactionCallback {
                override fun onSuccess(txId: String, sentAmount: Long) {
                    isMoneroSendInProgress = false
                    val sentAmountXmr = WalletSuite.convertAtomicToXmr(sentAmount)
                    Log.i("ChatScreen", "=== MONERO SEND SUCCESSFUL === Amount: $sentAmountXmr XMR")
                    viewModel.addSystemMessage("✅ Sent $sentAmountXmr XMR successfully")
                    val txMessage = moneroMessageHandler.createTransactionIdMessage(
                        txId = txId,
                        amount = sentAmountXmr,
                        toAddress = toAddress
                    )
                    viewModel.sendDirectMessage(peer, txMessage)
                }
                override fun onError(error: String) {
                    isMoneroSendInProgress = false
                    Log.e("ChatScreen", "=== MONERO SEND FAILED === $error")
                    viewModel.addSystemMessage("❌ Transaction failed: $error")
                }
            }
        )
    }
    // ── End Monero transaction sender ─────────────────────────────────────

    // ── Wallet initialization ─────────────────────────────────────────────
    LaunchedEffect(Unit) {
        viewModel.initializeWalletSuite(context, object : WalletSuite.WalletStatusListener {
            override fun onWalletInitialized(success: Boolean, message: String, address: String?) {
                viewModel.updateWalletReadyState(success)
                if (success) {
                    viewModel.updateWalletStatusMessage("Wallet ready")
                    if (!address.isNullOrEmpty()) {
                        viewModel.updateMyWalletAddress(address)
                    } else {
                        viewModel.walletSuite?.getAddress(object : WalletSuite.AddressCallback {
                            override fun onSuccess(addr: String) {
                                viewModel.updateMyWalletAddress(addr)
                            }
                            override fun onError(error: String) {
                                Log.e("ChatScreen", "Failed to get address: $error")
                            }
                        })
                    }
                } else {
                    viewModel.updateWalletStatusMessage("Init failed: $message")
                }
            }
            override fun onBalanceUpdated(balance: Long, unlockedBalance: Long) {
                viewModel.updateCachedBalance(balance)
                viewModel.updateCachedUnlockedBalance(unlockedBalance)
                viewModel.updateCurrentBalance(
                    WalletSuite.convertAtomicToXmr(unlockedBalance),
                    WalletSuite.convertAtomicToXmr(balance)
                )
            }
            override fun onSyncProgress(height: Long, startHeight: Long, targetHeight: Long, percentDone: Double) {
                val syncing = percentDone < 100.0 && (targetHeight <= 0 || (targetHeight - height) > 3)
                val displayTarget = if (targetHeight > 0) Math.max(height, targetHeight) else height
                viewModel.walletHeight = height
                viewModel.daemonHeight = displayTarget
                val progress = if (!syncing) 100 else percentDone.toInt().coerceIn(0, 99)
                viewModel.updateSyncState(syncing, progress)
                if (syncing) viewModel.updateWalletStatusMessage("Syncing: $progress% ($height/$displayTarget)")
                else viewModel.updateWalletStatusMessage("Synchronized")
            }
        })
    }

    // A payment mode belongs to one private conversation. Do not carry it to
    // another peer or to the public/channel composer by accident.
    LaunchedEffect(selectedPrivatePeer) {
        viewModel.isMoneroModeActive = false
    }
    // ── End Wallet initialization ─────────────────────────────────────────
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background) // Extend background to fill entire screen including status bar
    ) {
        val headerHeight = ChatHeaderHeight
        val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

        // Both bars are translucent and the conversation scrolls underneath them, so their
        // heights are reserved as list padding instead of as layout space. The composer's height
        // varies (suggestion rows, wrapped lines), so it is measured rather than assumed.
        var composerHeight by remember { mutableStateOf(0.dp) }
        val density = LocalDensity.current

        // Main content area that responds to keyboard/window insets
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        // Android 11+: Handle both IME and navigation bar insets in Compose
                        Modifier.windowInsetsPadding(
                            WindowInsets.ime.union(WindowInsets.navigationBars)
                        )
                    } else {

                        // Android 10 and below: Window is resized by the system (adjustResize),
                        // so only account for the navigation bar.
                        Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    }
                )
        ) {
          Box(modifier = Modifier.weight(1f)) {
            // Messages area - takes up available space, will compress when keyboard appears.
            // The conversation scrolls underneath the translucent bars, so their heights are
            // reserved as list padding.

            MessagesList(
                timeline = displayMessages,
                currentUserNickname = nickname,
                meshService = viewModel.meshServiceFacade,
                mentionPeerIdentities = mentionPeerIdentities,
                modifier = Modifier.fillMaxSize(),
                conversationKey = conversationKey,
                replyLabels = replyLabels,
                contentPadding = PaddingValues(
                    top = statusBarHeight + headerHeight + MoneroStatusBarHeight,
                    bottom = composerHeight
                ),
                forceScrollToBottom = forceScrollToBottom,
                onScrolledUpChanged = { isUp -> isScrolledUp = isUp },
                onNicknameClick = { fullSenderName ->
                    // Single click - mention user in text input
                    val currentText = messageText.text

                    // Extract base nickname and hash suffix from full sender name
                    val (baseName, hashSuffix) = splitSuffix(fullSenderName)

                    // Check if we're in a geohash channel to include hash suffix
                    val selectedLocationChannel = viewModel.selectedLocationChannel.value
                    val mentionText = if (
                        selectedLocationChannel is ChannelID.Location &&
                        hashSuffix.isNotEmpty()
                    ) {
                        // In geohash chat - include the hash suffix from the full display name
                        "@$baseName$hashSuffix"
                    } else {
                        // Regular chat - just the base nickname
                        "@$baseName"
                    }

                    val newText = when {
                        currentText.isEmpty() -> "$mentionText "
                        currentText.endsWith(" ") -> "$currentText$mentionText "
                        else -> "$currentText $mentionText "
                    }

                    messageText = TextFieldValue(
                        text = newText,
                        selection = TextRange(newText.length)
                    )
                },
                reactionPicker = reactionPicker,
                onToggleReaction = { message, emoji -> viewModel.toggleReaction(message, emoji) },
                onMessageLongPress = { message ->
                    // Only system lines get here; people's messages open the reaction picker.
                    // Extract base nickname from message sender (contains all necessary info)
                    val (baseName, _) = splitSuffix(message.sender)
                    selectedUserForSheet = baseName
                    selectedMessageForSheet = message
                    showUserSheet = true
                },
                onCancelTransfer = { msg ->
                    viewModel.cancelMediaSend(msg.id)
                },
                onImageClick = { currentPath, allImagePaths, initialIndex ->
                    viewerImagePaths = allImagePaths
                    initialViewerIndex = initialIndex
                    showFullScreenImageViewer = true
                }
            )

            // Input area - overlays the bottom of the conversation
        // Bridge file share from lower-level input to ViewModel
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.bitchat.android.ui.events.FileShareDispatcher.setHandler { peer, channel, path ->
            viewModel.sendFileNote(peer, channel, path)
        }
    }

        val canReceiveMonero = selectedPrivatePeer != null &&
            isWalletReady &&
            peerMoneroAddresses.containsKey(selectedPrivatePeer)

    ChatInputSection(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .onSizeChanged { size ->
                composerHeight = with(density) { size.height.toDp() }
            },
        messageText = messageText,
        onMessageTextChange = { newText: TextFieldValue ->
            messageText = newText
            viewModel.setConversationDraft(selectedPrivatePeer, newText.text)
            viewModel.updateCommandSuggestions(newText.text)
            viewModel.updateMentionSuggestions(newText.text)
            // An explicit XMR suffix opts into payment mode automatically once
            // this private chat has a wallet address for the recipient.
            if (canReceiveMonero && parseMoneroAmountInput(newText.text) != null && containsMoneroSuffix(newText.text)) {
                viewModel.isMoneroModeActive = true
            }
        },
        onSend = {
            val trimmedText = messageText.text.trim()
            if (trimmedText.isNotEmpty()) {
                val looksLikeMoneroPayment = containsMoneroSuffix(trimmedText)
                val shouldSendMonero = selectedPrivatePeer != null &&
                    (isMoneroModeActive || looksLikeMoneroPayment)

                if (shouldSendMonero) {
                    val receiverMoneroAddress = peerMoneroAddresses[selectedPrivatePeer]
                    val amountText = parseMoneroAmountInput(trimmedText)
                    if (!canReceiveMonero || receiverMoneroAddress == null) {
                        viewModel.addSystemMessage(
                            "❌ Monero can only be sent in a private chat after the recipient shares an address"
                        )
                    } else if (amountText == null) {
                        viewModel.addSystemMessage("❌ Invalid XMR amount")
                    } else if (!MoneroValidator.isValidAddress(receiverMoneroAddress)) {
                        viewModel.addSystemMessage("❌ Recipient address is invalid")
                    } else {
                        val validation = MoneroValidator.validateAmount(amountText)
                        val amountAtomic = moneroAmountToAtomic(amountText)
                        if (!validation.isValid()) {
                            viewModel.addSystemMessage("❌ ${validation.message}")
                        } else if (amountAtomic == null) {
                            viewModel.addSystemMessage("❌ Invalid XMR amount")
                        } else if (isPreparingMoneroTransaction || isMoneroSendInProgress) {
                            viewModel.addSystemMessage("⏳ A Monero transaction is already being prepared")
                        } else if (amountAtomic > viewModel.getCachedUnlockedBalance()) {
                            viewModel.addSystemMessage(
                                "❌ Insufficient unlocked balance. Available: " +
                                    "${WalletSuite.convertAtomicToXmr(viewModel.getCachedUnlockedBalance())} XMR"
                            )
                        } else {
                            pendingMoneroAmount = amountText
                            pendingMoneropeer = selectedPrivatePeer.orEmpty()
                            pendingMoneroAddress = receiverMoneroAddress
                            pendingMoneroFeeAtomic = null
                            isPreparingMoneroTransaction = true
                            viewModel.addSystemMessage("⏳ Estimating Monero network fee...")

                            val activeWallet = walletSuite
                            if (activeWallet == null) {
                                isPreparingMoneroTransaction = false
                                viewModel.addSystemMessage("❌ Wallet is not ready")
                            } else {
                                activeWallet.estimateTransactionFee(
                                    receiverMoneroAddress,
                                    amountText,
                                    object : WalletSuite.FeeEstimateCallback {
                                        override fun onSuccess(feeAtomic: Long) {
                                            isPreparingMoneroTransaction = false
                                            val unlockedBalance = viewModel.getCachedUnlockedBalance()
                                            val totalAtomic = if (Long.MAX_VALUE - amountAtomic < feeAtomic) {
                                                Long.MAX_VALUE
                                            } else {
                                                amountAtomic + feeAtomic
                                            }
                                            if (totalAtomic > unlockedBalance) {
                                                viewModel.addSystemMessage(
                                                    "❌ Insufficient unlocked balance including fee. " +
                                                        "Required: ${WalletSuite.convertAtomicToXmr(totalAtomic)} XMR, " +
                                                        "available: ${WalletSuite.convertAtomicToXmr(unlockedBalance)} XMR"
                                                )
                                            } else {
                                                pendingMoneroFeeAtomic = feeAtomic
                                                showMoneroConfirmDialog = true
                                            }
                                        }

                                        override fun onError(error: String) {
                                            isPreparingMoneroTransaction = false
                                            viewModel.addSystemMessage("❌ Could not estimate network fee: $error")
                                        }
                                    }
                                )
                            }
                        }
                    }
                } else {
                    viewModel.sendComposerMessage(composerKey, trimmedText) { accepted ->
                        if (accepted) {
                            messageText = TextFieldValue("")
                            viewModel.setConversationDraft(selectedPrivatePeer, "")
                            // Clearing the field in code does not run onMessageTextChange,
                            // so the popups have to be dismissed here.
                            viewModel.clearSuggestions()
                            forceScrollToBottom = !forceScrollToBottom
                        }
                    }
                }
            }
        },
        onSendVoiceNote = { peer, onionOrChannel, path ->
            viewModel.sendVoiceNote(peer, onionOrChannel, path)
        },
        onSendImageNote = { peer, onionOrChannel, path ->
            viewModel.sendImageNote(peer, onionOrChannel, path)
        },
        onSendFileNote = { peer, onionOrChannel, path ->
            viewModel.sendFileNote(peer, onionOrChannel, path)
        },
        recorderFactory = viewModel::createVoiceRecorder,
        
        showCommandSuggestions = showCommandSuggestions,
        commandSuggestions = commandSuggestions,
        showMentionSuggestions = showMentionSuggestions,
        mentionSuggestions = mentionSuggestions,
        mentionPeerIdentities = mentionPeerIdentities,
        onCommandSuggestionClick = { suggestion: CommandSuggestion ->
                    val commandText = viewModel.selectCommandSuggestion(suggestion)
                    messageText = TextFieldValue(
                        text = commandText,
                        selection = TextRange(commandText.length)
                    )
                },
                onMentionSuggestionClick = { mention: String ->
                    // A retained callback may run before visibility has recomposed.
                    if (viewModel.showMentionSuggestions.value &&
                        mention in viewModel.mentionSuggestions.value) {
                        val mentionText = viewModel.selectMentionSuggestion(mention, messageText.text)
                        messageText = TextFieldValue(
                            text = mentionText,
                            selection = TextRange(mentionText.length)
                        )
                    }
                },
                selectedPrivatePeer = selectedPrivatePeer,
                currentChannel = currentChannel,
                nickname = nickname,
                colorScheme = colorScheme,
                showBridgeScopeToggle = bridgeUiState.enabled &&
                    currentChannel == null &&
                    selectedLocationChannel !is com.bitchat.android.geohash.ChannelID.Location,
                bridgeNearbyOnly = bridgeUiState.nearbyOnly,
                onToggleBridgeNearbyOnly = {
                    viewModel.setBridgeNearbyOnly(!bridgeUiState.nearbyOnly)
                },
                replyTarget = replyTarget,
                replyAccent = replyAccent,
                onCancelReply = { viewModel.cancelReply(composerKey) },
                showMediaButtons = showMediaButtons,
                isMoneroModeActive = isMoneroModeActive,
                onMoneroAddressShare = {
                    val peer = selectedPrivatePeer
                    val address = myWalletAddress
                    if (peer != null && address != null && isWalletReady) {
                        viewModel.shareMoneroAddressWithPeer(peer, address)
                    } else {
                        viewModel.addSystemMessage("❌ Wallet address is not ready")
                    }
                },
                onMoneroModeToggle = {
                    if (selectedPrivatePeer != null && isWalletReady) {
                        viewModel.isMoneroModeActive = !isMoneroModeActive
                    }
                },
                isWalletReady = isWalletReady
            )
          }
        }

        // Floating header - positioned absolutely at top, ignores keyboard
        ChatFloatingHeader(
            selectedPrivatePeer = null,
            currentChannel = currentChannel,
            nickname = nickname,
            viewModel = viewModel,
            colorScheme = colorScheme,
            onSidebarToggle = { viewModel.showMeshPeerList() },
            onShowAppInfo = { viewModel.showAppInfo() },
            onPanicClear = { showPanicConfirmation = true },
            onLocationChannelsClick = { showLocationChannelsSheet = true },
            onPlaceFeedClick = { showPlaceFeedSheet = true },
            isWalletReady = isWalletReady,
            currentBalance = currentBalance,
            walletStatusMessage = walletStatusMessage,
            isSyncing = isSyncing,
            syncProgress = syncProgress,
        )

        // Scroll-to-bottom floating button
        AnimatedVisibility(
            visible = isScrolledUp,
            // Short and eased: the button appears mid-scroll, so a slow entrance draws the eye
            // away from the messages the user is actually reading.
            enter = slideInVertically(
                animationSpec = tween(BitchatMotion.STANDARD_MS, easing = FastOutSlowInEasing),
                initialOffsetY = { it / 2 }
            ) + fadeIn(tween(BitchatMotion.STANDARD_MS)),
            exit = slideOutVertically(
                animationSpec = tween(BitchatMotion.QUICK_MS, easing = FastOutSlowInEasing),
                targetOffsetY = { it / 2 }
            ) + fadeOut(tween(BitchatMotion.QUICK_MS)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = composerHeight + 8.dp)
                .zIndex(1.5f)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .windowInsetsPadding(WindowInsets.ime)
        ) {
            Surface(
                shape = CircleShape,
                color = colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, colorScheme.primary)
            ) {
                IconButton(onClick = { forceScrollToBottom = !forceScrollToBottom }) {
                    Icon(
                        imageVector = Icons.Filled.ArrowDownward,
                        contentDescription = stringResource(com.bitchat.android.R.string.cd_scroll_to_bottom),
                        modifier = Modifier.size(22.dp),
                        tint = colorScheme.primary
                    )
                }
            }
        }

        ReactionPickerHost(
            state = reactionPicker,
            menuActions = { message ->
                messageMenuActions(
                    message,
                    viewModel,
                    aboutAuthor = true,
                    onReply = { replied ->
                        com.bitchat.android.ui.replies.QuotedReplies.target(replied, replyLabels)
                            ?.let { viewModel.startReply(composerKey, it) }
                    }
                )
            },
            onReact = { message, emoji -> viewModel.toggleReaction(message, emoji) }
        )
    }

    // Full-screen image viewer - separate from other sheets to allow image browsing without navigation
    if (showFullScreenImageViewer) {
        FullScreenImageViewer(
            imagePaths = viewerImagePaths,
            initialIndex = initialViewerIndex,
            onClose = { showFullScreenImageViewer = false }
        )
    }

    // Dialogs and Sheets

    // ── Monero dialogs ────────────────────────────────────────────────────
    RestoreWalletDialog(
        isVisible = showRestoreWalletDialog,
        // The active wallet's birthday belongs to the wallet being replaced and
        // may be newer than the first transaction in the seed being restored.
        // Default to a full scan unless the user explicitly supplies a height.
        defaultBirthdayHeight = 0L,
        onDismiss = { showRestoreWalletDialog = false },
        onRestore = { seed, birthdayBlock ->
            viewModel.changeWalletFromSeed(seed, birthdayBlock)
            showRestoreWalletDialog = false
        }
    )

    if (showMoneroConfirmDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isMoneroSendInProgress) {
                    showMoneroConfirmDialog = false
                    pendingMoneroFeeAtomic = null
                }
            },
            title = { Text("Confirm Monero Transaction") },
            text = {
                Column {
                    Text("Amount: $pendingMoneroAmount XMR")
                    pendingMoneroFeeAtomic?.let { feeAtomic ->
                        Text("Estimated network fee: ${WalletSuite.convertAtomicToXmr(feeAtomic)} XMR")
                        val amountAtomic = moneroAmountToAtomic(pendingMoneroAmount)
                        if (amountAtomic != null && Long.MAX_VALUE - amountAtomic >= feeAtomic) {
                            Text(
                                "Estimated total: ${WalletSuite.convertAtomicToXmr(amountAtomic + feeAtomic)} XMR",
                                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    Text("Send to:")
                    Text(
                        text = if (pendingMoneroAddress.length > 20)
                            "${pendingMoneroAddress.take(10)}...${pendingMoneroAddress.takeLast(10)}"
                        else pendingMoneroAddress,
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isMoneroSendInProgress,
                    onClick = {
                        val amountAtomic = moneroAmountToAtomic(pendingMoneroAmount)
                        val feeAtomic = pendingMoneroFeeAtomic
                        val unlockedBalance = viewModel.getCachedUnlockedBalance()
                        val totalAtomic = if (amountAtomic != null && feeAtomic != null && Long.MAX_VALUE - amountAtomic >= feeAtomic) {
                            amountAtomic + feeAtomic
                        } else {
                            Long.MAX_VALUE
                        }

                        if (amountAtomic == null || feeAtomic == null) {
                            showMoneroConfirmDialog = false
                            pendingMoneroFeeAtomic = null
                            viewModel.addSystemMessage("❌ Transaction details are no longer valid")
                        } else if (totalAtomic > unlockedBalance) {
                            showMoneroConfirmDialog = false
                            pendingMoneroFeeAtomic = null
                            viewModel.addSystemMessage(
                                "❌ Balance changed. Required: ${WalletSuite.convertAtomicToXmr(totalAtomic)} XMR, " +
                                    "available: ${WalletSuite.convertAtomicToXmr(unlockedBalance)} XMR"
                            )
                        } else {
                            showMoneroConfirmDialog = false
                            pendingMoneroFeeAtomic = null
                            messageText = TextFieldValue("")
                            sendMoneroTransaction(
                                pendingMoneroAmount,
                                pendingMoneropeer,
                                pendingMoneroAddress,
                                viewModel.getCachedBalance(),
                                unlockedBalance
                            )
                        }
                    }
                ) { Text("Send") }
            },
            dismissButton = {
                TextButton(
                    enabled = !isMoneroSendInProgress,
                    onClick = {
                        showMoneroConfirmDialog = false
                        pendingMoneroFeeAtomic = null
                    }
                ) { Text("Cancel") }
            }
        )
    }

    DaemonConfigDialog(
        isVisible = showDaemonConfigDialog,
        isLoading = daemonConfigLoading,
        onDismiss = { viewModel.hideDaemonConfigDialog() },
        onSave = { config -> viewModel.saveDaemonConfigAndReconnect(config) }
    )
    // ── End Monero dialogs ────────────────────────────────────────────────

    ChatDialogs(
        showAppInfo = showAppInfo,
        onAppInfoDismiss = { viewModel.hideAppInfo() },
        showLocationChannelsSheet = showLocationChannelsSheet,
        onLocationChannelsSheetDismiss = { showLocationChannelsSheet = false },
        showPlaceFeedSheet = showPlaceFeedSheet,
        onPlaceFeedSheetDismiss = { showPlaceFeedSheet = false },
        showUserSheet = showUserSheet,
        onUserSheetDismiss = { 
            showUserSheet = false
            selectedMessageForSheet = null // Reset message when dismissing
        },
        selectedUserForSheet = selectedUserForSheet,
        selectedMessageForSheet = selectedMessageForSheet,
        viewModel = viewModel,
        showVerificationSheet = showVerificationSheet,
        onVerificationSheetDismiss = viewModel::hideVerificationSheet,
        showSecurityVerificationSheet = showSecurityVerificationSheet,
        onSecurityVerificationSheetDismiss = viewModel::hideSecurityVerificationSheet,
        showMeshPeerListSheet = showMeshPeerListSheet,
        onMeshPeerListDismiss = viewModel::hideMeshPeerList,
        onShowRestoreWalletDialog = { showRestoreWalletDialog = true },
        onShowTransactionHistory = {
            showTransactionHistorySheet = true
            viewModel.loadTransactionHistory()
        },
    )

    MoneroTransactionHistorySheet(
        isPresented = showTransactionHistorySheet,
        transactions = transactionHistory,
        isLoading = isTransactionHistoryLoading,
        error = transactionHistoryError,
        onRefresh = viewModel::loadTransactionHistory,
        onDismiss = { showTransactionHistorySheet = false }
    )

    if (showPanicConfirmation) {
        AlertDialog(
            onDismissRequest = { showPanicConfirmation = false },
            title = { Text(stringResource(com.bitchat.android.R.string.panic_confirm_title)) },
            text = { Text(stringResource(com.bitchat.android.R.string.panic_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPanicConfirmation = false
                        messageText = TextFieldValue("")
                        viewModel.clearSuggestions()
                        viewModel.panicClearAllData()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(com.bitchat.android.R.string.panic_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPanicConfirmation = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    legacyPrivateMediaConsent?.let { request ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelLegacyPrivateMedia(request.requestId) },
            title = { Text(stringResource(com.bitchat.android.R.string.private_media_legacy_title)) },
            text = {
                Text(
                    stringResource(
                        com.bitchat.android.R.string.private_media_legacy_body,
                        request.fileName,
                        request.recipientNickname,
                        request.warning
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.approveLegacyPrivateMedia(request.requestId) }) {
                    Text(stringResource(com.bitchat.android.R.string.private_media_legacy_send_once))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelLegacyPrivateMedia(request.requestId) }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}

@Composable
fun ChatInputSection(
    messageText: TextFieldValue,
    onMessageTextChange: (TextFieldValue) -> Unit,
    onSend: () -> Unit,
    onSendVoiceNote: (String?, String?, String) -> Unit,
    onSendImageNote: (String?, String?, String) -> Unit,
    onSendFileNote: (String?, String?, String) -> Unit,
    showCommandSuggestions: Boolean,
    commandSuggestions: List<CommandSuggestion>,
    showMentionSuggestions: Boolean,
    mentionSuggestions: List<String>,
    mentionPeerIdentities: Map<String, PeerIdentity> = emptyMap(),
    onCommandSuggestionClick: (CommandSuggestion) -> Unit,
    onMentionSuggestionClick: (String) -> Unit,
    selectedPrivatePeer: String?,
    currentChannel: String?,
    nickname: String,
    colorScheme: ColorScheme,
    showMediaButtons: Boolean,
    showMoneroControls: Boolean = selectedPrivatePeer != null,
    isMoneroModeActive: Boolean = false,
    onMoneroModeToggle: () -> Unit = {},
    onMoneroAddressShare: () -> Unit = {},
    isWalletReady: Boolean = false,
    recorderFactory: ((String?, String?) -> com.bitchat.android.features.voice.VoiceRecorder)? = null,
    showBridgeScopeToggle: Boolean = false,
    bridgeNearbyOnly: Boolean = false,
    onToggleBridgeNearbyOnly: () -> Unit = {},
    /** The message being replied to, shown above the field until it is sent or cancelled. */
    replyTarget: com.bitchat.android.model.ReplyTarget? = null,
    replyAccent: androidx.compose.ui.graphics.Color = colorScheme.primary,
    onCancelReply: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activePublicTalker by remember(context) {
        com.bitchat.android.features.voice.LiveVoiceManager.getInstance(context).activePublicTalker
    }.collectAsState()
    Column(
        // Flat, slightly translucent screen background — the same treatment as the top bar, so the
        // two bars are visibly the same kind of surface. No gradient: a soft ramp here just looked
        // like a smudge above a crisp hairline. The rule is inside the background so the whole bar
        // is one surface with a top border, rather than a line floating over the conversation.
        modifier = modifier
            .fillMaxWidth()
            .background(colorScheme.background.copy(alpha = BarBackgroundAlpha))
    ) {
        // Hairline marking where chrome begins. Faint on purpose — it is a hint, not a border.
        HorizontalDivider(thickness = 1.dp, color = colorScheme.outlineVariant)

        // Command suggestions box
        if (showCommandSuggestions && commandSuggestions.isNotEmpty()) {
            CommandSuggestionsBox(
                suggestions = commandSuggestions,
                onSuggestionClick = onCommandSuggestionClick,
                modifier = Modifier.fillMaxWidth()
            )
            HorizontalDivider(thickness = 1.dp, color = colorScheme.outlineVariant)
        }
        // Retain the final populated list while the picker exits. The state layer clears
        // suggestions together with visibility; without this snapshot the panel would empty and
        // snap shut before its shrink/fade animation had a frame to run.
        var retainedMentionSuggestions by remember { mutableStateOf(emptyList<String>()) }
        LaunchedEffect(mentionSuggestions) {
            if (mentionSuggestions.isNotEmpty()) {
                retainedMentionSuggestions = mentionSuggestions
            }
        }
        val mentionPickerVisible = showMentionSuggestions && mentionSuggestions.isNotEmpty()
        val displayedMentionSuggestions = mentionSuggestions.ifEmpty {
            retainedMentionSuggestions
        }

        AnimatedVisibility(
            visible = mentionPickerVisible,
            enter = fadeIn(tween(BitchatMotion.STANDARD_MS)) +
                expandVertically(
                    animationSpec = tween(
                        BitchatMotion.STANDARD_MS,
                        easing = FastOutSlowInEasing
                    ),
                    expandFrom = Alignment.Bottom
                ),
            exit = fadeOut(tween(BitchatMotion.QUICK_MS)) +
                shrinkVertically(
                    animationSpec = tween(
                        BitchatMotion.QUICK_MS,
                        easing = FastOutSlowInEasing
                    ),
                    shrinkTowards = Alignment.Bottom
                )
        ) {
            Column {
                MentionSuggestionsBox(
                    suggestions = displayedMentionSuggestions,
                    mentionPeerIdentities = mentionPeerIdentities,
                    onSuggestionClick = { nickname ->
                        if (mentionPickerVisible) onMentionSuggestionClick(nickname)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(thickness = 1.dp, color = colorScheme.outlineVariant)
            }
        }
        // Kept through the exit animation, which would otherwise have nothing left to show.
        var shownReply by remember { mutableStateOf(replyTarget) }
        if (replyTarget != null && replyTarget != shownReply) shownReply = replyTarget
        AnimatedVisibility(
            visible = replyTarget != null,
            enter = fadeIn(tween(BitchatMotion.STANDARD_MS)) +
                expandVertically(
                    animationSpec = tween(BitchatMotion.STANDARD_MS, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Bottom
                ),
            exit = fadeOut(tween(BitchatMotion.QUICK_MS)) +
                shrinkVertically(
                    animationSpec = tween(BitchatMotion.QUICK_MS, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Bottom
                )
        ) {
            shownReply?.let { target ->
                com.bitchat.android.ui.replies.ReplyComposerBanner(
                    sender = target.sender,
                    snippet = target.snippet,
                    accent = replyAccent,
                    onCancel = onCancelReply,
                )
            }
        }
        MessageInput(
            value = messageText,
            onValueChange = onMessageTextChange,
            focusRequestKey = replyTarget?.messageID,
            onSend = onSend,
            onSendVoiceNote = onSendVoiceNote,
            onSendImageNote = onSendImageNote,
            onSendFileNote = onSendFileNote,
            selectedPrivatePeer = selectedPrivatePeer,
            currentChannel = currentChannel,
            nickname = nickname,
            showMediaButtons = showMediaButtons,
            showMoneroControls = showMoneroControls,
            isMoneroModeActive = isMoneroModeActive,
            onMoneroModeToggle = onMoneroModeToggle,
            onMoneroAddressShare = onMoneroAddressShare,
            isWalletReady = isWalletReady,
            mentionPeerIdentities = mentionPeerIdentities,
            recorderFactory = recorderFactory,
            activePublicTalker = activePublicTalker,
            showBridgeScopeToggle = showBridgeScopeToggle,
            bridgeNearbyOnly = bridgeNearbyOnly,
            onToggleBridgeNearbyOnly = onToggleBridgeNearbyOnly,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Opacity shared by both bars.
 *
 * Slight, so the conversation scrolling underneath stays faintly perceptible and the chrome reads
 * as sitting over the content rather than boxing it in — without ever costing legibility.
 */
private const val BarBackgroundAlpha = 0.88f

/**
 * Fraction of the header that stays fully opaque, measured from the top.
 *
 * The header is the one place a gradient earns its keep: the status bar is transparent, so the
 * header has to be the true background colour where the two meet or the system bar stops looking
 * like part of the app. Everything below that stop matches the composer's flat translucency.
 */
private const val HeaderOpaqueStop = 0.72f
@Composable
private fun ChatFloatingHeader(
    selectedPrivatePeer: String?,
    currentChannel: String?,
    nickname: String,
    viewModel: ChatViewModel,
    colorScheme: ColorScheme,
    onSidebarToggle: () -> Unit,
    onShowAppInfo: () -> Unit,
    onPanicClear: () -> Unit,
    onLocationChannelsClick: () -> Unit,
    onPlaceFeedClick: () -> Unit,
    isWalletReady: Boolean = false,
    currentBalance: String = "0.000000",
    walletStatusMessage: String = "",
    isSyncing: Boolean = false,
    syncProgress: Int = 0
) {

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(1f)
            // Fully opaque where it meets the system status bar, fading to translucent at its
            // lower edge. The status bar itself is transparent, so anything less than opaque at
            // the top would let the wallpaper or a light system-bar scrim bleed through and the
            // header would stop reading as part of the app.
            .background(
                Brush.verticalGradient(
                    0f to colorScheme.background,
                    HeaderOpaqueStop to colorScheme.background,
                    1f to colorScheme.background.copy(alpha = BarBackgroundAlpha)
                )
            )
            .windowInsetsPadding(WindowInsets.statusBars) // Extend into status bar area
    ) {
        // No TopAppBar: it silently injects a 4.dp horizontal pad plus a 12.dp title inset and
        // applies its own minimum heights, which made the header's spacing impossible to specify
        // exactly. Height and edge insets belong to each header variant, so that a conversation
        // header rendered here and one rendered in a sheet are laid out identically.
        Column {
            ChatHeaderContent(
                selectedPrivatePeer = selectedPrivatePeer,
                currentChannel = currentChannel,
                nickname = nickname,
                viewModel = viewModel,
                onBackClick = {
                    when {
                        selectedPrivatePeer != null -> viewModel.endPrivateChat()
                        currentChannel != null -> viewModel.switchToChannel(null)
                    }
                },
                onSidebarClick = onSidebarToggle,
                onTripleClick = onPanicClear,
                onShowAppInfo = onShowAppInfo,
                onLocationChannelsClick = onLocationChannelsClick,
                onPlaceFeedClick = onPlaceFeedClick
            )
            MoneroWalletStatusBar(
                isWalletReady = isWalletReady,
                currentBalance = if (currentBalance != "0.000000" && currentBalance != "0.0" && currentBalance != "0") currentBalance else viewModel.totalBalance,
                walletStatusMessage = walletStatusMessage,
                isSyncing = isSyncing,
                syncProgress = syncProgress,
                onStartSync = { viewModel.startManualSync() },
                onStopSync = { viewModel.stopSync() }
            )
        }
    }
}

/**
 * Shows the channel password dialog for as long as the prompt state asks for it. The typed
 * password lives only while the prompt is open.
 */
@Composable
internal fun ChannelPasswordPrompt(
    showPrompt: StateFlow<Boolean>,
    promptChannel: StateFlow<String?>,
    onSubmit: (channel: String, password: String) -> Boolean,
    onDismiss: () -> Unit,
    dialog: @Composable (
        show: Boolean,
        channelName: String?,
        passwordInput: String,
        onPasswordChange: (String) -> Unit,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit
    ) -> Unit = { show, channelName, passwordInput, onPasswordChange, onConfirm, dismiss ->
        PasswordPromptDialog(show, channelName, passwordInput, onPasswordChange, onConfirm, dismiss)
    }
) {
    val show by showPrompt.collectAsStateWithLifecycle()
    val channel by promptChannel.collectAsStateWithLifecycle()
    var passwordInput by remember(show, channel) { mutableStateOf("") }

    dialog(
        show,
        channel,
        passwordInput,
        { passwordInput = it },
        {
            val target = channel
            if (target != null && passwordInput.isNotEmpty() && onSubmit(target, passwordInput)) {
                onDismiss()
            }
        },
        onDismiss
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatDialogs(
    showAppInfo: Boolean,
    onAppInfoDismiss: () -> Unit,
    showLocationChannelsSheet: Boolean,
    onLocationChannelsSheetDismiss: () -> Unit,
    showPlaceFeedSheet: Boolean,
    onPlaceFeedSheetDismiss: () -> Unit,
    showUserSheet: Boolean,
    onUserSheetDismiss: () -> Unit,
    selectedUserForSheet: String,
    selectedMessageForSheet: BitchatMessage?,
    viewModel: ChatViewModel,
    showVerificationSheet: Boolean,
    onVerificationSheetDismiss: () -> Unit,
    showSecurityVerificationSheet: Boolean,
    onSecurityVerificationSheetDismiss: () -> Unit,
    showMeshPeerListSheet: Boolean,
    onMeshPeerListDismiss: () -> Unit,
    onShowRestoreWalletDialog: () -> Unit = {},
    onShowTransactionHistory: () -> Unit = {},
) {
    val privateChatSheetPeer by viewModel.privateChatSheetPeer.collectAsStateWithLifecycle()

    // Password dialog
    ChannelPasswordPrompt(
        showPrompt = viewModel.showPasswordPrompt,
        promptChannel = viewModel.passwordPromptChannel,
        onSubmit = { channel, password -> viewModel.joinChannel(channel, password) },
        onDismiss = viewModel::hidePasswordPrompt
    )

    // About sheet
    var showDebugSheet by remember { mutableStateOf(false) }
    AboutSheet(
        isPresented = showAppInfo,
        onDismiss = onAppInfoDismiss,
        onShowDebug = { showDebugSheet = true }
    )
    if (showDebugSheet) {
        com.bitchat.android.ui.debug.DebugSettingsSheet(
            isPresented = showDebugSheet,
            onDismiss = { showDebugSheet = false },
            meshService = viewModel.meshService
        )
    }
    
    // Location channels sheet
    if (showLocationChannelsSheet) {
        LocationChannelsSheet(
            isPresented = showLocationChannelsSheet,
            onDismiss = onLocationChannelsSheetDismiss,
            viewModel = viewModel
        )
    }
    
    // Place Feed sheet: the only surface for the Place Feed, opened from the top-bar button.
    if (showPlaceFeedSheet) {
        PlaceFeedSheetPresenter(
            viewModel = viewModel,
            onDismiss = onPlaceFeedSheetDismiss
        )
    }
    
    // User action sheet
    if (showUserSheet) {
        ChatUserSheet(
            isPresented = showUserSheet,
            onDismiss = onUserSheetDismiss,
            targetNickname = selectedUserForSheet,
            selectedMessage = selectedMessageForSheet,
            viewModel = viewModel
        )
    }
    // MeshPeerList sheet (network view)
    if (showMeshPeerListSheet){
        MeshPeerListSheet(
            isPresented = showMeshPeerListSheet,
            viewModel = viewModel,
            onDismiss = onMeshPeerListDismiss,
            // Stacks on top of the network sheet, so dismissing it lands back here.
            onShowVerification = viewModel::showVerificationSheet,
            onShowRestoreWalletDialog = {
                onMeshPeerListDismiss()
                onShowRestoreWalletDialog()
            },
            onShowTransactionHistory = {
                onMeshPeerListDismiss()
                onShowTransactionHistory()
            }
        )
    }

    if (showVerificationSheet) {
        VerificationSheet(
            isPresented = showVerificationSheet,
            onDismiss = onVerificationSheetDismiss,
            viewModel = viewModel
        )
    }

    if (showSecurityVerificationSheet) {
        SecurityVerificationSheet(
            isPresented = showSecurityVerificationSheet,
            onDismiss = onSecurityVerificationSheetDismiss,
            viewModel = viewModel
        )
    }

    if (privateChatSheetPeer != null) {
        PrivateChatSheet(
            isPresented = true,
            peerID = privateChatSheetPeer!!,
            viewModel = viewModel,
            onDismiss = {
                viewModel.hidePrivateChatSheet()
                viewModel.endPrivateChat()
            }
        )
    }
}

@Composable
private fun MoneroWalletStatusBar(
    isWalletReady: Boolean,
    currentBalance: String,
    walletStatusMessage: String,
    isSyncing: Boolean,
    syncProgress: Int,
    onStartSync: () -> Unit,
    onStopSync: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = androidx.compose.material3.MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (isSyncing) "Syncing: $syncProgress%" else if (isWalletReady) "XMR: $currentBalance" else walletStatusMessage,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = if (isSyncing) Color(0xFFFF9500) else if (isWalletReady) Color(0xFF4CAF50) else Color.Gray
                )
            }
            Row {
                IconButton(onClick = if (isSyncing) onStopSync else onStartSync, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = if (isSyncing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = if (isSyncing) "Stop sync" else "Start sync",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
