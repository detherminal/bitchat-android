package com.bitchat.android.ui

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bitchat.android.R
import com.bitchat.android.bridge.BridgeRuntime
import com.bitchat.android.bridge.BridgeUiState
import com.bitchat.android.diagnostics.DebugSettingsManager
import com.bitchat.android.favorites.FavoritesPersistenceService
import com.bitchat.android.features.file.FileUtils
import com.bitchat.android.features.media.remote.RemoteMediaService
import com.bitchat.android.features.voice.LiveVoicePreferences
import com.bitchat.android.features.voice.LiveVoiceTarget
import com.bitchat.android.features.voice.VoiceRecorder
import com.bitchat.android.geohash.ChannelID
import com.bitchat.android.geohash.GeohashBookmarksStore
import com.bitchat.android.geohash.LocationChannelManager
import com.bitchat.android.groups.BitchatGroup
import com.bitchat.android.groups.GroupCommandResult
import com.bitchat.android.groups.GroupRuntime
import com.bitchat.android.identity.SecureIdentityStateManager
import com.bitchat.android.mesh.BluetoothMeshService
import com.bitchat.android.mesh.MeshService
import com.bitchat.android.mesh.PeerInfo
import com.bitchat.android.mesh.PowerManager
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.ReplyTarget
import com.bitchat.android.monero.bluetooth.MoneroChatTransferManager
import com.bitchat.android.monero.messaging.MoneroMessageHandler
import com.bitchat.android.monero.wallet.WalletSuite
import com.bitchat.android.nostr.NostrIdentityBridge
import com.bitchat.android.nostr.NostrRelayManager
import com.bitchat.android.nostr.placefeed.PlaceFeedManager
import com.bitchat.android.panic.PanicClear
import com.bitchat.android.panic.ProcessRestarter
import com.bitchat.android.service.notifications.NotificationManager
import com.bitchat.android.services.AppStateStore
import com.bitchat.android.services.ConversationListPreferences
import com.bitchat.android.services.ContactDirectory
import com.bitchat.android.services.DataManager
import com.bitchat.android.services.DeletedPrivateConversation
import com.bitchat.android.services.MessageRouter
import com.bitchat.android.services.SeenMessageStore
import com.bitchat.android.services.VerificationService
import com.bitchat.android.spam.SpamFilter
import com.bitchat.android.ui.reactions.emoji.clearEmojiPickerHistory
import com.bitchat.android.ui.session.ChatMeshDelegate
import com.bitchat.android.ui.session.ChatSessionScope
import com.bitchat.android.ui.session.ChatSessionStartup
import com.bitchat.android.ui.session.ContactFavorites
import com.bitchat.android.ui.session.ConversationDirectory
import com.bitchat.android.ui.session.GeohashSession
import com.bitchat.android.ui.session.GroupChatSession
import com.bitchat.android.ui.session.MeshAccess
import com.bitchat.android.ui.session.MessageSender
import com.bitchat.android.ui.session.PrivateChatSession
import com.m2049r.xmrwallet.model.TransactionInfo
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.io.FileOutputStream
import java.util.Date
import java.util.Properties
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Slim Hilt-injected ViewModel facade for the main chat UI.
 * All session logic is decomposed into `@ActivityRetainedScoped` collaborators so every
 * destination can inject only what it needs without prop-drilling a monolith.
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    application: Application,
    private val state: ChatState,
    private val dataManager: DataManager,
    private val messageManager: MessageManager,
    private val channelManager: ChannelManager,
    val privateChatManager: PrivateChatManager,
    private val commandProcessor: CommandProcessor,
    private val notificationManager: NotificationManager,
    private val verificationHandler: VerificationHandler,
    private val mediaSendingManager: MediaSendingManager,
    private val geohashSession: GeohashSession,
    private val groupChatSession: GroupChatSession,
    private val privateChatSession: PrivateChatSession,
    private val contactFavorites: ContactFavorites,
    private val conversationDirectory: ConversationDirectory,
    private val messageSender: MessageSender,
    private val chatSessionStartup: ChatSessionStartup,
    private val chatMeshDelegate: ChatMeshDelegate,
    private val bridgeRuntime: BridgeRuntime,
    private val panicClear: PanicClear,
    private val meshAccess: MeshAccess
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "ChatViewModel"

        /**
         * Direct test constructor avoiding Hilt test-runner overhead in fast JVM/Robolectric tests.
         */
        fun createForTest(
            application: Application,
            bluetoothMeshService: BluetoothMeshService,
            unifiedMeshService: MeshService,
            scope: CoroutineScope
        ): ChatViewModel {
            val sessionScope = ChatSessionScope.forTest(scope)
            val meshAccess = MeshAccess.forTest(bluetoothMeshService, unifiedMeshService)
            val state = ChatState(scope = scope)
            val dataManager = DataManager(application.applicationContext)
            val identityManager = SecureIdentityStateManager(application.applicationContext)
            val seenMessageStore = SeenMessageStore.getInstance(application.applicationContext)
            val conversationListPreferences =
                ConversationListPreferences.getInstance(application.applicationContext)
            val locationChannelManagerLazy = Lazy {
                LocationChannelManager.getInstance(application.applicationContext)
            }
            val nostrRelayManager = NostrRelayManager.getInstance(application.applicationContext)
            val placeFeedManager = PlaceFeedManager.getInstance()
            val groupRuntime = GroupRuntime.getInstance(application.applicationContext)
            val bridgeRuntime = BridgeRuntime.getInstance(application.applicationContext)
            val remoteMediaService = RemoteMediaService.getInstance(application.applicationContext)
            val powerManager = PowerManager.getInstance(application.applicationContext)
            val debugSettingsManager = DebugSettingsManager.getInstance()

            val messageManager = MessageManager(state)
            val channelManager = ChannelManager(
                state = state,
                messageManager = messageManager,
                dataManager = dataManager,
                coroutineScope = scope,
                onSwitchToMeshLocation = {
                    runCatching { locationChannelManagerLazy.get().select(ChannelID.Mesh) }
                }
            )
            val noiseDelegate = object : NoiseSessionDelegate {
                override fun hasEstablishedSession(peerID: String): Boolean = try {
                    val m = meshAccess.unified
                    m.getPeerInfo(peerID)?.isConnected == true && m.hasEstablishedSession(peerID)
                } catch (_: Exception) {
                    false
                }

                override fun initiateHandshake(peerID: String) {
                    meshAccess.unified.initiateNoiseHandshake(peerID)
                }

                override fun getMyPeerID(): String = meshAccess.myPeerID
            }
            val privateChatManager = PrivateChatManager(
                state = state,
                messageManager = messageManager,
                dataManager = dataManager,
                noiseSessionDelegate = noiseDelegate,
                hasReadReceiptBeenSent = { seenMessageStore.hasReadReceiptBeenSent(it) },
                markMessageReadLocally = { seenMessageStore.markReadLocally(it) }
            )
            val commandProcessor = CommandProcessor(
                state = state,
                messageManager = messageManager,
                channelManager = channelManager,
                privateChatManager = privateChatManager,
                coroutineScope = scope
            )
            val notificationManager = NotificationManager(
                application.applicationContext,
                NotificationManagerCompat.from(application.applicationContext)
            )
            val verificationHandler = VerificationHandler(
                context = application.applicationContext,
                scope = scope,
                getMeshService = { meshAccess.unified },
                identityManager = identityManager,
                state = state,
                notificationManager = notificationManager,
                messageManager = messageManager
            )
            val mediaSendingManager = MediaSendingManager(
                state = state,
                messageManager = messageManager,
                channelManager = channelManager,
                scope = scope,
                internetMedia = remoteMediaService,
                getString = application::getString,
                getMeshService = { meshAccess.unified }
            )
            val meshDelegateHandler = MeshDelegateHandler(
                state = state,
                messageManager = messageManager,
                channelManager = channelManager,
                privateChatManager = privateChatManager,
                notificationManager = notificationManager,
                coroutineScope = scope,
                onHapticFeedback = {
                    ChatViewModelUtils.triggerHapticFeedback(application.applicationContext)
                },
                getMyPeerID = { meshAccess.myPeerID },
                getMeshService = { meshAccess.unified },
                markMessageReadLocally = { seenMessageStore.markReadLocally(it) }
            )
            val geohashSession = GeohashSession(
                application = application,
                state = state,
                messageManager = messageManager,
                dataManager = dataManager,
                notificationManager = notificationManager,
                channelManager = channelManager,
                locationChannelManagerLazy = locationChannelManagerLazy,
                nostrRelayManager = nostrRelayManager,
                placeFeedManager = placeFeedManager,
                sessionScope = sessionScope
            )
            val groupChatSession = GroupChatSession(
                application = application,
                groupRuntime = groupRuntime,
                state = state,
                sessionScope = sessionScope
            )
            val privateChatSession = PrivateChatSession(
                state = state,
                privateChatManager = privateChatManager,
                notificationManager = notificationManager,
                geohashSession = geohashSession,
                groupRuntime = groupRuntime,
                meshAccess = meshAccess,
                sessionScope = sessionScope
            )
            val contactFavorites = ContactFavorites(
                application = application,
                state = state,
                dataManager = dataManager,
                privateChatManager = privateChatManager,
                identityManager = identityManager,
                meshAccess = meshAccess
            )
            val conversationDirectory = ConversationDirectory(
                state = state,
                privateChatManager = privateChatManager,
                notificationManager = notificationManager,
                conversationListPreferences = conversationListPreferences,
                seenMessageStore = seenMessageStore,
                contactFavorites = contactFavorites,
                geohashSession = geohashSession,
                privateChatSession = privateChatSession,
                meshAccess = meshAccess,
                sessionScope = sessionScope
            )
            val messageSender = MessageSender(
                application = application,
                state = state,
                messageManager = messageManager,
                channelManager = channelManager,
                privateChatManager = privateChatManager,
                commandProcessor = commandProcessor,
                geohashSession = geohashSession,
                groupChatSession = groupChatSession,
                privateChatSession = privateChatSession,
                contactFavorites = contactFavorites,
                meshAccess = meshAccess,
                sessionScope = sessionScope
            )
            val chatSessionStartup = ChatSessionStartup(
                application = application,
                state = state,
                dataManager = dataManager,
                messageManager = messageManager,
                channelManager = channelManager,
                privateChatManager = privateChatManager,
                verificationHandler = verificationHandler,
                mediaSendingManager = mediaSendingManager,
                geohashSession = geohashSession,
                contactFavorites = contactFavorites,
                conversationDirectory = conversationDirectory,
                identityManager = identityManager,
                seenMessageStore = seenMessageStore,
                debugSettingsManager = debugSettingsManager,
                powerManager = powerManager,
                meshAccess = meshAccess,
                sessionScope = sessionScope
            )
            val chatMeshDelegate = ChatMeshDelegate(
                meshDelegateHandler = meshDelegateHandler,
                verificationHandler = verificationHandler,
                mediaSendingManager = mediaSendingManager
            )
            val panicClear = PanicClear(
                application = application,
                locationChannelManager = locationChannelManagerLazy,
                groupRuntime = groupRuntime,
                bridgeRuntime = bridgeRuntime,
                mediaSendingManager = mediaSendingManager,
                remoteMediaService = remoteMediaService,
                liveVoiceManager = com.bitchat.android.features.voice.LiveVoiceManager.getInstance(application),
                geohashSession = geohashSession,
                meshAccess = meshAccess,
                messageManager = messageManager,
                channelManager = channelManager,
                privateChatManager = privateChatManager,
                messageSender = messageSender,
                chatSessionStartup = chatSessionStartup,
                sessionScope = sessionScope,
                cleanups = emptySet(),
                restarter = ProcessRestarter {}
            )
            return ChatViewModel(
                application = application,
                state = state,
                dataManager = dataManager,
                messageManager = messageManager,
                channelManager = channelManager,
                privateChatManager = privateChatManager,
                commandProcessor = commandProcessor,
                notificationManager = notificationManager,
                verificationHandler = verificationHandler,
                mediaSendingManager = mediaSendingManager,
                geohashSession = geohashSession,
                groupChatSession = groupChatSession,
                privateChatSession = privateChatSession,
                contactFavorites = contactFavorites,
                conversationDirectory = conversationDirectory,
                messageSender = messageSender,
                chatSessionStartup = chatSessionStartup,
                chatMeshDelegate = chatMeshDelegate,
                bridgeRuntime = bridgeRuntime,
                panicClear = panicClear,
                meshAccess = meshAccess
            )
        }
    }

    // ---- Monero state ----
    var moneroChatTransferManager: MoneroChatTransferManager? by mutableStateOf(null)
        private set

    private val meshMoneroAddresses = MutableStateFlow<Map<String, String>>(emptyMap())
    val peerMoneroAddresses: StateFlow<Map<String, String>> = combine(
        state.privateChats,
        meshMoneroAddresses
    ) { chats, meshAddresses ->
        val nostrAddresses = chats.mapNotNull { (peer, messages) ->
            messages.asReversed().firstNotNullOfOrNull { message ->
                val address = message.content.takeIf { it.startsWith("[MONERO_ADDRESS]") }
                    ?.removePrefix("[MONERO_ADDRESS]")?.trim()
                if (message.senderNostrPubkey != null &&
                    message.senderPeerID?.let(ContactDirectory::canonicalConversationId) == peer &&
                    address != null && com.bitchat.android.monero.utils.MoneroValidator.isValidAddress(address)
                ) peer to address else null
            }
        }.toMap()
        meshAddresses + nostrAddresses
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _transactionHistory = MutableStateFlow<List<TransactionInfo>>(emptyList())
    val transactionHistory: StateFlow<List<TransactionInfo>> = _transactionHistory.asStateFlow()

    private val _isTransactionHistoryLoading = MutableStateFlow(false)
    val isTransactionHistoryLoading: StateFlow<Boolean> = _isTransactionHistoryLoading.asStateFlow()

    private val _transactionHistoryError = MutableStateFlow<String?>(null)
    val transactionHistoryError: StateFlow<String?> = _transactionHistoryError.asStateFlow()

    var walletSuite by mutableStateOf<WalletSuite?>(null)
        private set

    lateinit var moneroMessageHandler: MoneroMessageHandler
        private set

    var isMoneroModeActive by mutableStateOf(false)
    var currentBalance by mutableStateOf("Loading...") // Shows while wallet initializes
    var totalBalance by mutableStateOf("Loading...")
    var walletSeed by mutableStateOf("")
    var walletHeight by mutableStateOf(0L)
    var daemonHeight by mutableStateOf(0L)
    var isSyncing by mutableStateOf(false)
        private set
    var syncProgress by mutableStateOf(0)
        private set
    var isRescanInProgress by mutableStateOf(false)
        private set
    var isRescanQueued by mutableStateOf(false)
        private set
    var walletStatusMessage by mutableStateOf("Initializing wallet...")
        private set
    var isWalletReady by mutableStateOf(false)
        private set

    private val _balanceAtomic = AtomicLong(0L)
    private val _unlockedBalanceAtomic = AtomicLong(0L)

    fun updateCachedBalance(balance: Long) {
        _balanceAtomic.set(balance)
    }

    fun updateCachedUnlockedBalance(unlockedBalance: Long) {
        _unlockedBalanceAtomic.set(unlockedBalance)
    }

    fun getCachedBalance(): Long = _balanceAtomic.get()

    fun getCachedUnlockedBalance(): Long = _unlockedBalanceAtomic.get()

    private val transactionMessages = mutableMapOf<String, BitchatMessage>()

    private val _myWalletAddress = MutableStateFlow<String?>(null)
    val myWalletAddress: StateFlow<String?> = _myWalletAddress.asStateFlow()

    var showDaemonConfigDialog by mutableStateOf(false)
        private set

    var daemonConfigLoading by mutableStateOf(false)
        private set

    private val _isWalletBusy = MutableStateFlow(false)
    val isWalletBusy: StateFlow<Boolean> = _isWalletBusy.asStateFlow()

    fun updateWalletBusyState(isBusy: Boolean) {
        _isWalletBusy.value = isBusy
    }

    fun showDaemonConfigDialog() {
        showDaemonConfigDialog = true
    }

    fun hideDaemonConfigDialog() {
        showDaemonConfigDialog = false
    }

    fun updateMyWalletAddress(address: String) {
        _myWalletAddress.value = address
    }

    fun saveDaemonConfigAndReconnect(config: DaemonConfig) {
        daemonConfigLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val success = saveDaemonConfig(getApplication(), config)
                if (success) {
                    withContext(Dispatchers.Main) {
                        walletSuite?.reloadConfiguration()
                        showDaemonConfigDialog = false
                        daemonConfigLoading = false
                        updateWalletReadyState(false)
                        updateWalletStatusMessage("Connecting with new daemon settings...")
                        initializeWalletSuite(getApplication(), object : WalletSuite.WalletStatusListener {
                            override fun onWalletInitialized(success: Boolean, message: String, address: String?) {
                                updateWalletReadyState(success)
                                if (success) {
                                    updateWalletStatusMessage("Connected to new daemon successfully")
                                    addSystemMessage("✅ Daemon configuration updated and connected")
                                    if (!address.isNullOrEmpty()) {
                                        updateMyWalletAddress(address)
                                    } else {
                                        walletSuite?.getAddress(object : WalletSuite.AddressCallback {
                                            override fun onSuccess(addr: String) { updateMyWalletAddress(addr) }
                                            override fun onError(error: String) { Log.e(TAG, "Failed to get address after daemon change: $error") }
                                        })
                                    }
                                } else {
                                    updateWalletStatusMessage("Failed to connect: $message")
                                    addSystemMessage("❌ Failed to connect to daemon: $message")
                                }
                            }
                            override fun onBalanceUpdated(balance: Long, unlockedBalance: Long) {
                                updateCurrentBalance(
                                    WalletSuite.convertAtomicToXmr(unlockedBalance),
                                    WalletSuite.convertAtomicToXmr(balance)
                                )
                            }
                            override fun onSyncProgress(height: Long, startHeight: Long, targetHeight: Long, percentDone: Double) {
                                val syncing = percentDone < 100.0
                                val progress = percentDone.toInt()
                                walletHeight = height
                                daemonHeight = targetHeight
                                updateSyncState(syncing, progress)
                                if (syncing) updateWalletStatusMessage("Syncing with new daemon: $progress% ($height/$targetHeight)")
                                else updateWalletStatusMessage("Synchronized with new daemon")
                            }
                        })
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        daemonConfigLoading = false
                        addSystemMessage("❌ Failed to save daemon configuration")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    daemonConfigLoading = false
                    addSystemMessage("❌ Error saving daemon config: ${e.message}")
                    Log.e(TAG, "Error saving daemon config", e)
                }
            }
        }
    }
    // ---- End Monero state ----

    private val moneroMessageInterceptor: (BitchatMessage) -> Boolean = ::interceptMoneroMessage

    init {
        moneroMessageHandler = createDefaultMoneroHandler()
        chatMeshDelegate.setMoneroMessageInterceptor(moneroMessageInterceptor)
        chatSessionStartup.start()
    }

    // MARK: - Transport access
    val meshService: BluetoothMeshService get() = meshAccess.bluetooth
    val meshServiceFacade: MeshService get() = meshAccess.unified
    val myPeerID: String get() = meshAccess.myPeerID

    fun getMeshPeerFingerprint(peerID: String): String? = meshAccess.unified.getPeerFingerprint(peerID)
    fun getMeshPeerInfo(peerID: String): PeerInfo? = meshAccess.unified.getPeerInfo(peerID)
    fun initiateMeshHandshake(peerID: String) = meshAccess.unified.initiateNoiseHandshake(peerID)
    fun getDebugStatus(): String = meshAccess.unified.getDebugStatus()

    // MARK: - Reactive UI state
    val messages: StateFlow<List<BitchatMessage>> = state.messages
    val connectedPeers: StateFlow<List<String>> = state.connectedPeers
    val nickname: StateFlow<String> = state.nickname
    val isConnected: StateFlow<Boolean> = state.isConnected
    val privateChats: StateFlow<Map<String, List<BitchatMessage>>> = state.privateChats
    val selectedPrivateChatPeer: StateFlow<String?> = state.selectedPrivateChatPeer
    val unreadPrivateMessages: StateFlow<Set<String>> = state.unreadPrivateMessages
    internal val conversationStoreState = AppStateStore.conversationStoreState
    internal val conversations: StateFlow<List<ConversationSummary>> = conversationDirectory.conversations
    val groups: StateFlow<List<BitchatGroup>> = groupChatSession.groups
    val unseenGroupIDs: StateFlow<Set<String>> = groupChatSession.unseenGroupIDs
    val joinedChannels: StateFlow<Set<String>> = state.joinedChannels
    val currentChannel: StateFlow<String?> = state.currentChannel
    val channelMessages: StateFlow<Map<String, List<BitchatMessage>>> = state.channelMessages
    val unreadChannelMessages: StateFlow<Map<String, Int>> = state.unreadChannelMessages
    val passwordProtectedChannels: StateFlow<Set<String>> = state.passwordProtectedChannels
    val showPasswordPrompt: StateFlow<Boolean> = state.showPasswordPrompt
    val passwordPromptChannel: StateFlow<String?> = state.passwordPromptChannel
    val hasUnreadChannels = state.hasUnreadChannels
    val hasUnreadPrivateMessages = state.hasUnreadPrivateMessages
    val showCommandSuggestions: StateFlow<Boolean> = state.showCommandSuggestions
    val commandSuggestions: StateFlow<List<CommandSuggestion>> = state.commandSuggestions
    val showMentionSuggestions: StateFlow<Boolean> = state.showMentionSuggestions
    val mentionSuggestions: StateFlow<List<String>> = state.mentionSuggestions
    val favoritePeers: StateFlow<Set<String>> = state.favoritePeers
    val peerFavoritedUs: StateFlow<Set<String>> = state.peerFavoritedUs
    val peerSessionStates: StateFlow<Map<String, String>> = state.peerSessionStates
    val peerFingerprints: StateFlow<Map<String, String>> = state.peerFingerprints
    val peerNicknames: StateFlow<Map<String, String>> = state.peerNicknames
    val peerRSSI: StateFlow<Map<String, Int>> = state.peerRSSI
    val peerDirect: StateFlow<Map<String, Boolean>> = state.peerDirect
    val showAppInfo: StateFlow<Boolean> = state.showAppInfo
    val showMeshPeerList: StateFlow<Boolean> = state.showMeshPeerList
    val privateChatSheetPeer: StateFlow<String?> = state.privateChatSheetPeer
    val showVerificationSheet: StateFlow<Boolean> = state.showVerificationSheet
    val showSecurityVerificationSheet: StateFlow<Boolean> = state.showSecurityVerificationSheet
    val verifiedFingerprints = verificationHandler.verifiedFingerprints
    val legacyPrivateMediaConsent: StateFlow<LegacyPrivateMediaConsentRequest?> =
        mediaSendingManager.legacyPrivateMediaConsent
    val selectedLocationChannel: StateFlow<ChannelID?> = state.selectedLocationChannel
    val isTeleported: StateFlow<Boolean> = state.isTeleported
    val geohashPeople: StateFlow<List<GeoPerson>> = state.geohashPeople
    val teleportedGeo: StateFlow<Set<String>> = state.teleportedGeo
    val geohashParticipantCounts: StateFlow<Map<String, Int>> = state.geohashParticipantCounts
    val replyTargets: StateFlow<Map<String, ReplyTarget>> = messageSender.replyTargets
    val bridgeUiState: StateFlow<BridgeUiState> = bridgeRuntime.uiState

    fun setBridgeEnabled(enabled: Boolean) {
        bridgeRuntime.setEnabled(enabled)
    }

    fun setBridgeNearbyOnly(nearbyOnly: Boolean) {
        bridgeRuntime.setNearbyOnly(nearbyOnly)
    }

    // MARK: - Media & Voice
    fun sendVoiceNote(toPeerIDOrNull: String?, channelOrNull: String?, filePath: String) =
        mediaSendingManager.sendVoiceNote(toPeerIDOrNull, channelOrNull, filePath)

    fun createVoiceRecorder(toPeerIDOrNull: String?, channelOrNull: String?): VoiceRecorder {
        val context = getApplication<Application>().applicationContext
        return VoiceRecorder(context, liveVoiceTarget(toPeerIDOrNull, channelOrNull))
    }

    /**
     * Whether a hold to [toPeerIDOrNull] (or the public mesh, when null) would stream live right
     * now, rather than only sending a voice note on release.
     */
    fun canStreamLiveVoice(toPeerIDOrNull: String?): Boolean =
        liveVoiceTarget(toPeerIDOrNull, channelOrNull = null) != null

    private fun liveVoiceTarget(toPeerIDOrNull: String?, channelOrNull: String?): LiveVoiceTarget? {
        val context = getApplication<Application>().applicationContext
        if (!LiveVoicePreferences.isEnabled(context)) return null
        val mesh = meshAccess.unified
        val recipientPeerID = toPeerIDOrNull?.let {
            PrivateMediaRecipientResolver.resolve(it, mesh)?.meshPeerID
        }
        return when {
            toPeerIDOrNull != null && recipientPeerID != null && mesh.hasEstablishedSession(recipientPeerID) ->
                LiveVoiceTarget { payload -> mesh.sendVoiceFrame(recipientPeerID, payload) }
            toPeerIDOrNull == null && channelOrNull == null && mesh.getActivePeerCount() > 0 ->
                LiveVoiceTarget { payload -> mesh.sendVoiceFrame(null, payload) }
            else -> null
        }
    }

    fun sendFileNote(toPeerIDOrNull: String?, channelOrNull: String?, filePath: String) =
        mediaSendingManager.sendFileNote(toPeerIDOrNull, channelOrNull, filePath)

    fun sendImageNote(toPeerIDOrNull: String?, channelOrNull: String?, filePath: String) =
        mediaSendingManager.sendImageNote(toPeerIDOrNull, channelOrNull, filePath)

    fun cancelMediaSend(messageId: String) = mediaSendingManager.cancelMediaSend(messageId)
    fun approveLegacyPrivateMedia(requestId: String) = mediaSendingManager.approveLegacyPrivateMedia(requestId)
    fun cancelLegacyPrivateMedia(requestId: String) = mediaSendingManager.cancelLegacyPrivateMedia(requestId)

    // MARK: - Identity & Verification
    fun getCurrentNpub(): String? = try {
        NostrIdentityBridge.getCurrentNostrIdentity(getApplication())?.npub
    } catch (_: Exception) {
        null
    }

    fun buildMyQRString(nickname: String, npub: String?): String =
        VerificationService.buildMyQRString(nickname, npub) ?: ""

    fun isPeerVerified(peerID: String, verifiedFingerprints: Set<String>): Boolean {
        if (peerID.startsWith("nostr_") || peerID.startsWith("nostr:")) return false
        val fingerprint = verificationHandler.getPeerFingerprintForDisplay(peerID)
        return fingerprint != null && verifiedFingerprints.contains(fingerprint)
    }

    fun isNoisePublicKeyVerified(noisePublicKey: ByteArray, verifiedFingerprints: Set<String>): Boolean {
        val fingerprint = verificationHandler.fingerprintFromNoiseBytes(noisePublicKey)
        return verifiedFingerprints.contains(fingerprint)
    }

    fun unverifyFingerprint(peerID: String) = verificationHandler.unverifyFingerprint(peerID)
    fun beginQRVerification(qr: VerificationService.VerificationQR): Boolean =
        verificationHandler.beginQRVerification(qr)
    fun getPeerFingerprintForDisplay(peerID: String): String? =
        verificationHandler.getPeerFingerprintForDisplay(peerID)
    fun getMyFingerprint(): String = verificationHandler.getMyFingerprint()
    fun resolvePeerDisplayNameForFingerprint(peerID: String): String =
        verificationHandler.resolvePeerDisplayNameForFingerprint(peerID)
    fun verifyFingerprintValue(fingerprint: String) = verificationHandler.verifyFingerprintValue(fingerprint)
    fun unverifyFingerprintValue(fingerprint: String) = verificationHandler.unverifyFingerprintValue(fingerprint)

    // MARK: - Nickname & Channels
    fun setNickname(newNickname: String) {
        state.setNickname(newNickname)
        dataManager.saveNickname(newNickname)
        meshAccess.unified.sendBroadcastAnnounce()
    }

    fun joinChannel(channel: String, password: String? = null): Boolean =
        channelManager.joinChannel(channel, password, meshAccess.myPeerID)

    fun hidePasswordPrompt() = channelManager.hidePasswordPrompt()
    fun switchToChannel(channel: String?) = channelManager.switchToChannel(channel)

    fun leaveChannel(channel: String) {
        channelManager.leaveChannel(channel)
        meshAccess.unified.sendMessage("left $channel", emptyList(), null)
    }

    // MARK: - Private Groups
    fun sendGroupMessage(content: String, groupPeerID: String, onAccepted: (Boolean) -> Unit = {}) =
        groupChatSession.sendGroupMessage(content, groupPeerID, onAccepted)

    fun handleGroupCommand(arguments: List<String>, onResult: (String) -> Unit) =
        groupChatSession.handleGroupCommand(arguments, privateChatSession::openGroup, onResult)

    fun createGroup(name: String, invitees: List<String>, onResult: (GroupCommandResult) -> Unit) =
        groupChatSession.createGroup(name, invitees, privateChatSession::openGroup, onResult)

    fun changeGroup(
        change: suspend GroupRuntime.() -> GroupCommandResult,
        onResult: (GroupCommandResult) -> Unit
    ) = groupChatSession.changeGroup(change, onResult)

    suspend fun groupInviteCandidates() = groupChatSession.inviteCandidates()
    suspend fun groupMemberRoutes(groupPeerID: String) = groupChatSession.memberRoutes(groupPeerID)

    // MARK: - Private Chat & Conversations
    suspend fun startPrivateChat(peerID: String) {
        privateChatSession.start(peerID)
    }

    fun endPrivateChat() = privateChatSession.end()

    fun endPrivateChatIfShowing(peerID: String) = privateChatSession.end(expectedConversationID = peerID)

    fun findMessageById(messageID: String?): BitchatMessage? {
        if (messageID == null) return null
        state.messages.value.lastOrNull { it.id == messageID }?.let { return it }
        state.channelMessages.value.values.forEach { list ->
            list.lastOrNull { it.id == messageID }?.let { return it }
        }
        state.privateChats.value.values.forEach { list ->
            list.lastOrNull { it.id == messageID }?.let { return it }
        }
        return null
    }

    internal suspend fun deletePrivateConversation(peerOrConversationID: String): DeletedPrivateConversation? =
        conversationDirectory.deletePrivateConversation(peerOrConversationID)

    internal suspend fun restoreDeletedConversation(deletion: DeletedPrivateConversation): Boolean =
        conversationDirectory.restoreDeletedConversation(deletion)

    internal suspend fun setConversationRead(conversationID: String, isRead: Boolean): Boolean =
        conversationDirectory.setConversationRead(conversationID, isRead)

    internal fun toggleConversationPinned(conversationID: String) =
        conversationDirectory.toggleConversationPinned(conversationID)

    internal fun toggleConversationMuted(conversationID: String) =
        conversationDirectory.toggleConversationMuted(conversationID)

    internal fun conversationDraft(conversationID: String?): String =
        conversationDirectory.conversationDraft(conversationID)

    internal fun setConversationDraft(conversationID: String?, text: String) =
        conversationDirectory.setConversationDraft(conversationID, text)

    fun openLatestUnreadPrivateChat() {
        conversationDirectory.openLatestUnreadPrivateChat()
    }

    // MARK: - Messaging, Replies, Reactions, Autocomplete
    fun sendMessage(content: String, onAccepted: (Boolean) -> Unit = {}) =
        messageSender.sendMessage(content, onAccepted)

    fun startReply(composer: String, target: ReplyTarget) = messageSender.startReply(composer, target)
    fun cancelReply(composer: String) = messageSender.cancelReply(composer)

    fun sendComposerMessage(composer: String, text: String, onAccepted: (Boolean) -> Unit = {}) =
        messageSender.sendComposerMessage(composer, text, onAccepted)

    fun sendPrivateChatSheetComposerMessage(
        sheetPeerID: String,
        text: String,
        onAccepted: (Boolean) -> Unit = {}
    ) = messageSender.sendPrivateChatSheetComposerMessage(sheetPeerID, text, onAccepted)

    fun toggleReaction(message: BitchatMessage, emoji: String, conversationPeerID: String? = null) =
        messageSender.toggleReaction(message, emoji, conversationPeerID)

    fun sendPrivateChatSheetMessage(
        sheetPeerID: String,
        content: String,
        onAccepted: (Boolean) -> Unit = {}
    ) = messageSender.sendPrivateChatSheetMessage(sheetPeerID, content, onAccepted)

    fun updateCommandSuggestions(input: String) = commandProcessor.updateCommandSuggestions(input)
    fun clearSuggestions() = commandProcessor.clearSuggestions()
    fun selectCommandSuggestion(suggestion: CommandSuggestion): String =
        commandProcessor.selectCommandSuggestion(suggestion)
    fun updateMentionSuggestions(input: String) =
        messageSender.updateMentionSuggestions(input, ::isGeohashPubkeyBlocked)
    fun selectMentionSuggestion(nickname: String, currentText: String): String =
        commandProcessor.selectMentionSuggestion(nickname, currentText)

    // MARK: - Favorites & Peer Lookup
    fun getPeerIDForNickname(nickname: String): String? = contactFavorites.getPeerIDForNickname(nickname)
    fun toggleFavorite(peerID: String) = contactFavorites.toggleFavorite(peerID)
    fun isFavorite(peerID: String): Boolean = chatMeshDelegate.isFavorite(peerID)

    // MARK: - Notifications & Sheet Visibility
    fun setCurrentPrivateChatPeer(peerID: String?) = notificationManager.setCurrentPrivateChatPeer(peerID)
    fun setCurrentGeohash(geohash: String?) = notificationManager.setCurrentGeohash(geohash)
    fun clearNotificationsForSender(peerID: String) = notificationManager.clearNotificationsForSender(peerID)
    fun clearNotificationsForGeohash(geohash: String) = notificationManager.clearNotificationsForGeohash(geohash)
    fun clearMeshMentionNotifications() = notificationManager.clearMeshMentionNotifications()

    fun showVerificationSheet() = state.setShowVerificationSheet(true)
    fun hideVerificationSheet() = state.setShowVerificationSheet(false)
    fun showSecurityVerificationSheet() = state.setShowSecurityVerificationSheet(true)
    fun hideSecurityVerificationSheet() = state.setShowSecurityVerificationSheet(false)
    fun showMeshPeerList() = state.setShowMeshPeerList(true)
    fun hideMeshPeerList() = state.setShowMeshPeerList(false)
    fun showPrivateChatSheet(peerID: String) = privateChatSession.showSheet(peerID)
    fun hidePrivateChatSheet() = privateChatSession.hideSheet()
    fun showAppInfo() = state.setShowAppInfo(true)
    fun hideAppInfo() = state.setShowAppInfo(false)

    // MARK: - Geohash
    fun geohashParticipantCount(geohash: String): Int = geohashSession.geohashParticipantCount(geohash)
    fun beginGeohashSampling(
        liveLocationGeohashes: Collection<String>,
        userSelectedGeohashes: Collection<String>
    ) = geohashSession.beginGeohashSampling(liveLocationGeohashes, userSelectedGeohashes)
    fun endGeohashSampling() = geohashSession.endGeohashSampling()
    fun isPersonTeleported(pubkeyHex: String): Boolean = geohashSession.isPersonTeleported(pubkeyHex)
    fun startGeohashDM(pubkeyHex: String) = geohashSession.startGeohashDM(pubkeyHex, privateChatSession::showSheet)
    fun startGeohashDMByNickname(nickname: String) =
        geohashSession.startGeohashDMByNickname(nickname, privateChatSession::showSheet)
    fun startGeohashDMByShortId(shortId: String) =
        geohashSession.startGeohashDMByShortId(shortId, privateChatSession::showSheet)
    fun selectLocationChannel(channel: ChannelID) = geohashSession.selectLocationChannel(channel)
    fun blockUserInGeohash(targetNickname: String, pubkeyHex: String? = null) =
        geohashSession.blockUserInGeohash(targetNickname, pubkeyHex)

    /**
     * Block a bridged `#mesh` author by their authenticated Nostr pubkey so subsequent bridged and
     * geohash events from that sender are suppressed without touching local mesh peers.
     */
    fun blockBridgedUser(targetNickname: String, pubkeyHex: String) {
        val pubkey = pubkeyHex.trim().lowercase()
        if (pubkey.isEmpty()) return
        dataManager.addGeohashBlockedUser(pubkey)
        runCatching {
            com.bitchat.android.services.MessageRouter.tryGetInstance()?.let { router ->
                router.cancelOutboxFor(pubkey)
                router.cancelOutboxFor("nostr_${pubkey.take(16)}")
            }
        }
        messageManager.removeBridgedMessagesFromSender(pubkey)
        messageManager.removeGeohashMessagesFromSender(pubkey)
        bridgeRuntime.onSenderBlocked(pubkey)
        messageManager.addSystemMessage("blocked $targetNickname")
    }

    fun getBlockedNostrPubkeys(): Set<String> =
        dataManager.geohashBlockedUsers.mapTo(HashSet()) { it.lowercase() }

    fun blockPlaceFeedAuthor(pubkeyHex: String) {
        val normalized = pubkeyHex.trim().lowercase()
        if (normalized.isEmpty()) return
        dataManager.addGeohashBlockedUser(normalized)
        runCatching {
            com.bitchat.android.services.MessageRouter.tryGetInstance()?.let { router ->
                router.cancelOutboxFor(normalized)
                router.cancelOutboxFor("nostr_${normalized.take(16)}")
            }
        }
        messageManager.removeGeohashMessagesFromSender(normalized)
        messageManager.removeBridgedMessagesFromSender(normalized)
        bridgeRuntime.onSenderBlocked(normalized)
    }

    fun unblockPlaceFeedAuthor(pubkeyHex: String) {
        val normalized = pubkeyHex.trim().lowercase()
        if (normalized.isEmpty()) return
        dataManager.removeGeohashBlockedUser(normalized)
    }

    /** True when this Nostr pubkey is blocked for geohash/location chats. */
    fun isGeohashPubkeyBlocked(pubkeyHex: String): Boolean =
        dataManager.isGeohashUserBlocked(pubkeyHex.lowercase())
    fun displayNameForGeohashConversation(pubkeyHex: String, sourceGeohash: String): String =
        geohashSession.displayNameForGeohashConversation(pubkeyHex, sourceGeohash)
    fun peerIdentityForMeshPeer(peerID: String): PeerIdentity = PeerIdentity.mesh(peerID)
    fun peerIdentityForNostrPubkey(pubkeyHex: String): PeerIdentity =
        geohashSession.peerIdentityForNostrPubkey(pubkeyHex)

    // MARK: - Back Navigation
    fun handleBackPressed(): Boolean {
        return when {
            state.getShowAppInfoValue() -> {
                hideAppInfo()
                true
            }
            state.getShowPasswordPromptValue() -> {
                state.setShowPasswordPrompt(false)
                state.setPasswordPromptChannel(null)
                true
            }
            state.getSelectedPrivateChatPeerValue() != null || state.getPrivateChatSheetPeerValue() != null -> {
                endPrivateChat()
                true
            }
            state.getCurrentChannelValue() != null -> {
                switchToChannel(null)
                true
            }
            else -> false
        }
    }

    fun addPrivateSystemMessage(peerID: String, message: String) {
        val systemMessage = BitchatMessage(
            sender = "system",
            content = message,
            timestamp = Date(),
            isRelay = false,
            senderPeerID = "system"
        )
        messageManager.addPrivateMessageNoUnread(peerID, systemMessage)
    }

    fun addSystemMessage(message: String) {
        messageManager.addSystemMessage(message)
    }

    fun sendDirectMessage(peer: String, message: String): Boolean {
        val mesh = meshServiceFacade
        val recipientNickname = mesh.getPeerNicknames()[peer]
        return privateChatManager.sendPrivateMessage(
            message,
            peer,
            recipientNickname,
            state.getNicknameValue(),
            mesh.myPeerID
        ) { messageContent, peerID, recipientNicknameParam, messageId ->
            val router = com.bitchat.android.services.MessageRouter.getInstance(getApplication(), mesh)
            router.sendPrivate(messageContent, peerID, recipientNicknameParam, messageId)
        }
    }

    private fun interceptMoneroMessage(message: BitchatMessage): Boolean {
        val address = message.content.takeIf { it.startsWith("[MONERO_ADDRESS]") }
            ?.removePrefix("[MONERO_ADDRESS]")
        if (address != null) {
            updatePeerMoneroAddress(message.senderPeerID ?: message.sender, address)
            addSystemMessage("${message.sender} shared Monero address")
            return true
        }
        return moneroMessageHandler.processMoneroMessage(message)
    }

    // ---- Monero methods ----

    private fun createDefaultMoneroHandler(): MoneroMessageHandler {
        return MoneroMessageHandler(
            onPaymentReceived = { payment ->
                if (!payment.signedTxBlob.isNullOrBlank()) {
                    processIncomingTransactionBlobAutomatically(payment)
                } else {
                    addSystemMessage("💰 Payment received: ${payment.amount} XMR from ${payment.fromUser}")
                }
            },
            onAddressShared = { address, fromUser ->
                addSystemMessage("📍 $fromUser shared Monero address: $address")
                updatePeerMoneroAddress(fromUser, address)
            },
            onPaymentRequested = { request ->
                addSystemMessage("💳 ${request.fromUser} requested ${request.amount} XMR - ${request.reason}")
            },
            onPaymentStatusUpdated = { txId, status ->
                updateTransactionStatus(txId, status)
            },
            onTransactionIdReceived = { txIdMsg ->
                addSystemMessage("🔑 TxID received: ${txIdMsg.txId} for ${txIdMsg.amount} XMR")
                trackTransactionMessage(txIdMsg.txId, BitchatMessage(
                    sender = txIdMsg.fromUser,
                    content = "Transaction ${txIdMsg.txId} received",
                    timestamp = java.util.Date(txIdMsg.timestamp),
                    isRelay = false
                ))
                processIncomingTransactionAutomatically(txIdMsg)
            }
        )
    }

    fun shareMoneroAddressWithPeer(peer: String, address: String) {
        Log.d(TAG, "=== SHARING MONERO ADDRESS === Target: $peer Address: $address")
        val messageContent = "[MONERO_ADDRESS]$address"
        try {
            if (sendDirectMessage(peer, messageContent)) {
                Log.i(TAG, "Successfully sent Monero address to $peer")
                addPrivateSystemMessage(peer, "INFO Shared Monero address")
            } else {
                Log.w(TAG, "Monero address was not queued for $peer")
                addPrivateSystemMessage(peer, "Failed to share address")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send Monero address: ${e.message}", e)
            addPrivateSystemMessage(peer, "Failed to share address")
        }
    }

    fun initializeWalletSuite(context: Context, listener: WalletSuite.WalletStatusListener) {
        val suite = WalletSuite.getInstance(context)
        walletSuite = suite
        moneroChatTransferManager?.shutdown()
        suite.setWalletStatusListener(listener)
        suite.setTransactionListener(object : WalletSuite.TransactionListener {
            override fun onTransactionCreated(txId: String, amount: Long) {
                addSystemMessage("💰 Transaction created: ${WalletSuite.convertAtomicToXmr(amount)} XMR (tx: $txId)")
            }
            override fun onTransactionConfirmed(txId: String) {
                updateTransactionStatus(txId, "confirmed")
                addSystemMessage("✅ Transaction confirmed: $txId")
            }
            override fun onTransactionFailed(txId: String, error: String) {
                updateTransactionStatus(txId, "failed")
                addSystemMessage("❌ Transaction failed: $txId - $error")
            }
            override fun onOutputReceived(amount: Long, txHash: String, isConfirmed: Boolean) {
                val amountXmr = WalletSuite.convertAtomicToXmr(amount)
                val status = if (isConfirmed) "confirmed" else "pending"
                addSystemMessage("💰 Output received: $amountXmr XMR ($status) - tx: $txHash")
            }
        })
        moneroChatTransferManager = MoneroChatTransferManager(
            context = context,
            viewModel = this@ChatViewModel,
            walletSuite = suite,
            messageHandler = moneroMessageHandler,
            sendMessageCallback = { peerID, content -> sendDirectMessage(peerID, content) }
        )
        // Wire signed-blob fallback to the same encrypted private-message
        // transport used by normal chat. This keeps large payload routing and
        // BLE fragmentation in one production path.
        moneroChatTransferManager?.initialize()
        // Create the automatic receive pipeline before wallet initialization;
        // a TxID received during startup is then persisted instead of being
        // dropped while the native wallet is still loading.
        suite.initializeWallet()
    }

    fun updateWalletReadyState(ready: Boolean) {
        isWalletReady = ready
    }

    fun fetchSeed() {
        if (walletSeed.isEmpty() || walletSeed == "••••••••••••••••••••••••••••••••") {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val seed = walletSuite?.getSeed() ?: ""
                    withContext(Dispatchers.Main) {
                        walletSeed = if (seed.isEmpty()) "Seed not available" else seed
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        walletSeed = "Error: ${e.message}"
                    }
                }
            }
        }
    }

    fun updateCurrentBalance(balance: String, total: String = balance) {
        currentBalance = balance
        totalBalance = total
    }
    fun updateSyncState(syncing: Boolean, progress: Int) {
        if (isSyncing && !syncing && progress == 100 && !isRescanQueued) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                android.widget.Toast.makeText(getApplication(), "Monero synchronization completed", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        isSyncing = syncing
        syncProgress = progress
    }

    fun startManualSync() {
        val initialProgress = if (daemonHeight > 0) {
            ((walletHeight.toDouble() / daemonHeight) * 100).toInt().coerceIn(0, 100)
        } else 0
        updateSyncState(true, initialProgress)
        walletSuite?.forceManualSync()
        updateWalletStatusMessage("Manual sync started...")
    }

    fun stopSync() {
        walletSuite?.stopSync()
        updateWalletStatusMessage("Sync stopped. Press Play to start.")
        isSyncing = false
    }
    fun updateWalletStatusMessage(message: String) { walletStatusMessage = message }

    fun getBirthdayHeight(): Long {
        return walletSuite?.birthdayHeight ?: 0L
    }

    fun rescanFromBirthdayBlock(customHeight: Long? = null) {
        if (isRescanInProgress) return

        val suite = walletSuite
        if (suite == null) {
            updateWalletStatusMessage("Wallet is not ready yet.")
            return
        }

        val targetHeight = customHeight ?: suite.birthdayHeight
        isRescanInProgress = true
        isRescanQueued = false
        updateSyncState(true, 0)
        updateWalletStatusMessage("Preparing wallet scan...")
        val requestResult = suite.rescanFromHeight(targetHeight, object : WalletSuite.RescanCallback {
            override fun onStarted() {
                isRescanQueued = false
                updateSyncState(true, 0)
                updateWalletStatusMessage("Scanning wallet from Birthday Block...")
            }

            override fun onComplete(newBalance: Long, newUnlockedBalance: Long) {
                isRescanInProgress = false
                isRescanQueued = false
                updateSyncState(false, 0)
                updateWalletStatusMessage("Wallet scan completed.")
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(getApplication(), "Wallet scan completed", android.widget.Toast.LENGTH_LONG).show()
                }
            }

            override fun onError(error: String) {
                isRescanInProgress = false
                isRescanQueued = false
                updateSyncState(false, 0)
                val friendlyError = when {
                    error.contains("closing", ignoreCase = true) -> "Wallet is closing. Try again in a moment."
                    error.contains("reopen", ignoreCase = true) -> "Wallet could not be reopened. Try again in a moment."
                    error.contains("interrupted", ignoreCase = true) -> "Wallet scan was interrupted. You can try again."
                    else -> "Wallet scan could not be completed. Try again in a moment."
                }
                updateWalletStatusMessage(friendlyError)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(getApplication(), friendlyError, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        })

        when (requestResult) {
            WalletSuite.RescanRequestResult.STARTED -> {
                updateWalletStatusMessage("Scanning wallet from Birthday Block...")
            }
            WalletSuite.RescanRequestResult.QUEUED -> {
                isRescanQueued = true
                updateWalletStatusMessage("Wallet is busy syncing. Scan queued and will start automatically.")
            }
            WalletSuite.RescanRequestResult.REJECTED -> {
                isRescanInProgress = false
                isRescanQueued = false
                updateSyncState(false, 0)
                updateWalletStatusMessage("Wallet scan could not be started. Try again in a moment.")
            }
        }
    }

    fun changeWalletFromSeed(seed: String, birthdayBlock: Long, onComplete: ((Boolean, String) -> Unit)? = null) {
        // INSTANTLY reset UI state so old address, balance, and height are cleared immediately
        updateMyWalletAddress("Generating address...")
        walletSeed = ""
        walletHeight = Math.max(0L, birthdayBlock)
        daemonHeight = 0L
        currentBalance = "Loading..."
        totalBalance = "Loading..."
        updateCachedBalance(0L)
        updateCachedUnlockedBalance(0L)
        isWalletReady = false
        updateSyncState(true, 0)
        updateWalletStatusMessage("Clearing old wallet and initializing new seed...")
        walletSuite?.changeWalletFromSeed(seed, birthdayBlock, object : WalletSuite.WalletStatusListener {
            override fun onWalletInitialized(success: Boolean, message: String, address: String?) {
                isWalletReady = success
                if (success) {
                    walletSeed = seed
                    updateWalletStatusMessage("New wallet set up. Rescan started...")
                    if (!address.isNullOrEmpty()) {
                        updateMyWalletAddress(address)
                    } else {
                        walletSuite?.getAddress(object : WalletSuite.AddressCallback {
                            override fun onSuccess(addr: String) {
                                updateMyWalletAddress(addr)
                            }
                            override fun onError(error: String) {}
                        })
                    }
                } else {
                    updateSyncState(false, 0)
                    updateWalletStatusMessage("Wallet change error: $message")
                }
                onComplete?.invoke(success, message)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    val toastMsg = if (success) "New wallet restored and rescan started" else "Wallet restore error: $message"
                    android.widget.Toast.makeText(getApplication(), toastMsg, android.widget.Toast.LENGTH_LONG).show()
                }
            }

            override fun onBalanceUpdated(balance: Long, unlocked: Long) {
                updateCachedBalance(balance)
                updateCachedUnlockedBalance(unlocked)
                updateCurrentBalance(WalletSuite.convertAtomicToXmr(unlocked), WalletSuite.convertAtomicToXmr(balance))
            }

            override fun onSyncProgress(height: Long, startHeight: Long, endHeight: Long, percentDone: Double) {
                val syncing = percentDone < 100.0 && (endHeight <= 0 || (endHeight - height) > 3)
                val displayTarget = if (endHeight > 0) Math.max(height, endHeight) else height
                walletHeight = height
                daemonHeight = displayTarget
                val progress = if (!syncing) 100 else percentDone.toInt().coerceIn(0, 99)
                updateSyncState(syncing, progress)
                if (syncing) updateWalletStatusMessage("Syncing wallet: $progress% ($height/$displayTarget)")
                else updateWalletStatusMessage("Synchronized")
            }
        })
    }

    fun addPeerMoneroAddress(peer: String, address: String) {
        meshMoneroAddresses.update { it + (ContactDirectory.canonicalConversationId(peer) to address) }
    }

    fun String.isHex(): Boolean = this.matches(Regex("^[0-9a-fA-F]+$"))

    fun updatePeerMoneroAddress(peerID: String, address: String) {
        if (com.bitchat.android.monero.utils.MoneroValidator.isValidAddress(address)) {
            addPeerMoneroAddress(peerID, address)
        }
    }

    fun trackTransactionMessage(txId: String, message: BitchatMessage) {
        transactionMessages[txId] = message
    }

    fun addMoneroTransactionMessage(txId: String, amount: String, recipientAddress: String) {
        val content = "Sending $amount XMR... (⏳ pending)"
        val transactionMessage = BitchatMessage(
            id = "tx_$txId",
            sender = "System",
            content = content,
            timestamp = java.util.Date(),
            isRelay = false,
            senderPeerID = "system"
        )
        transactionMessages[txId] = transactionMessage
        val selectedPeer = state.getSelectedPrivateChatPeerValue()
        val currentChannelValue = state.getCurrentChannelValue()
        messageManager.addMessage(transactionMessage)
    }

    fun setTransactionFlowMode(mode: MoneroChatTransferManager.TransactionFlowMode) {
        moneroChatTransferManager?.setTransactionFlowMode(mode)
    }

    private fun processIncomingTransactionAutomatically(
        txIdMessage: MoneroMessageHandler.TransactionIdMessage
    ) {
        viewModelScope.launch {
            repeat(120) {
                val manager = moneroChatTransferManager
                if (manager != null) {
                    manager.handleIncomingTransactionId(
                        txIdMessage,
                        onSuccess = { Log.d(TAG, "Incoming Monero transaction confirmed automatically") },
                        onError = { error ->
                            Log.e(TAG, "Automatic Monero transaction confirmation failed: $error")
                            addSystemMessage("⛔ Could not start automatic transaction confirmation: $error")
                        }
                    )
                    return@launch
                }
                delay(1000L)
            }
            addSystemMessage("⏳ Automatic transaction confirmation is waiting for the wallet service to start")
        }
    }

    private fun processIncomingTransactionBlobAutomatically(
        payment: MoneroMessageHandler.MoneroPaymentMessage
    ) {
        viewModelScope.launch {
            repeat(120) {
                val manager = moneroChatTransferManager
                if (manager != null) {
                    manager.handleIncomingTransactionBlob(
                        payment,
                        onSuccess = {
                            addSystemMessage("✅ Signed transaction imported and submitted automatically")
                        },
                        onError = { error ->
                            addSystemMessage("⛔ Could not import the signed transaction: $error")
                        }
                    )
                    return@launch
                }
                delay(1000L)
            }
            addSystemMessage("⏳ Signed transaction import is waiting for the wallet service to start")
        }
    }

    fun loadTransactionHistory() {
        val suite = walletSuite
        if (suite == null) {
            _isTransactionHistoryLoading.value = false
            _transactionHistoryError.value = "Wallet is not ready"
            return
        }

        _isTransactionHistoryLoading.value = true
        _transactionHistoryError.value = null
        suite.getTransactionHistory(object : WalletSuite.TransactionHistoryCallback {
            override fun onSuccess(transactions: List<TransactionInfo>) {
                _transactionHistory.value = transactions
                _isTransactionHistoryLoading.value = false
            }

            override fun onError(error: String) {
                _isTransactionHistoryLoading.value = false
                _transactionHistoryError.value = error
            }
        })
    }

    fun updateTransactionStatus(txId: String, status: String) {
        Log.d(TAG, "Updating transaction $txId status to: $status")
        val existingMessage = transactionMessages[txId]
        if (existingMessage != null) {
            val statusText = when (status.lowercase()) {
                "confirmed" -> "✅ Transaction $txId confirmed"
                "failed" -> "❌ Transaction $txId failed"
                "pending" -> "⏳ Transaction $txId is pending"
                else -> "ℹ️ Transaction $txId status: $status"
            }
            addSystemMessage(statusText)
        } else {
            addSystemMessage("ℹ️ Transaction $txId: $status")
        }
    }

    // ---- End Monero methods ----

    override fun onCleared() {
        chatMeshDelegate.clearMoneroMessageInterceptor(moneroMessageInterceptor)
        moneroChatTransferManager?.shutdown()
        super.onCleared()
    }

    // MARK: - Emergency Clear (Fail-closed SandboxWipe + fresh process restart)
    fun panicClearAllData() {
        meshMoneroAddresses.value = emptyMap()
        panicClear.launch()
    }
}
