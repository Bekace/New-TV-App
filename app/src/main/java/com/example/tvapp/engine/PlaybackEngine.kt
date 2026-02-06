package com.example.tvapp.engine

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.media3.common.PlaybackException
import coil.imageLoader
import coil.request.ImageRequest
import com.example.tvapp.cms.CmsService
import com.example.tvapp.model.DeviceInfo
import com.example.tvapp.model.DeviceRegisterRequest
import com.example.tvapp.model.PlaylistItem
import com.example.tvapp.model.HeartbeatPayload
import com.example.tvapp.model.PlaybackEventPayload
import com.example.tvapp.player.PlaybackListener
import com.example.tvapp.player.PlayerController
import com.example.tvapp.preferences.DevicePreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import retrofit2.HttpException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import java.util.concurrent.Executors
import kotlin.system.exitProcess

sealed class PlaybackState {
    data object Idle : PlaybackState()
    data class NeedsPairing(val pairingCode: String) : PlaybackState()
    data object Syncing : PlaybackState()
    data object NoContent : PlaybackState() // New state for empty playlist
    data class Preparing(val item: PlaylistItem) : PlaybackState()
    data class Playing(val item: PlaylistItem, val assetUri: Uri) : PlaybackState()
    data class PlayingWeb(val item: PlaylistItem) : PlaybackState()
    data class Error(val message: String) : PlaybackState()
}

private val PlaybackEngineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

class PlaybackEngine(
    private val context: Context,
    private val cmsService: CmsService,
    private val devicePreferences: DevicePreferences,
    private val playerController: PlayerController
) : PlaybackListener {

    private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _orientation = MutableStateFlow("landscape")
    val orientation: StateFlow<String> = _orientation.asStateFlow()

    private val _backgroundColor = MutableStateFlow("#000000")
    val backgroundColor: StateFlow<String> = _backgroundColor.asStateFlow()

    private val _defaultTransition = MutableStateFlow("none")
    val defaultTransition: StateFlow<String> = _defaultTransition.asStateFlow()

    private val _deviceVolume = MutableStateFlow(-1)
    val deviceVolume: StateFlow<Int> = _deviceVolume.asStateFlow()

    private val _screenBrightness = MutableStateFlow(-1)
    val screenBrightness: StateFlow<Int> = _screenBrightness.asStateFlow()

    // private val _cacheUsageBytes = MutableStateFlow(0L) // Commented out: New StateFlow for cache usage
    // val cacheUsageBytes: StateFlow<Long> = _cacheUsageBytes.asStateFlow() // Commented out

    private val engineScope = CoroutineScope(PlaybackEngineDispatcher + SupervisorJob())
    private var playbackJob: Job? = null
    private var heartbeatJob: Job? = null
    private var configPollJob: Job? = null
    private var mediaContinuation: CancellableContinuation<Unit>? = null
    
    val deviceCode: String?
        get() = devicePreferences.screenCode

    @Volatile
    private var playlistHasUpdate = false

    // --- Diagnostics Actions ---
    fun forceSync() {
        Log.d("PlaybackEngine", "Force sync requested.")
        playlistHasUpdate = true
        // Interrupt the current delay to make the sync happen faster
        mediaContinuation?.cancel()
    }

    fun clearCache() {
        Log.d("PlaybackEngine", "Clear cache requested.")
        engineScope.launch {
            // Clear video cache
            playerController.clearCache()
            // Clear image cache
            context.imageLoader.diskCache?.clear()
            context.imageLoader.memoryCache?.clear()
            // Update UI immediately after clearing
            // updateCacheUsage() // Commented out
            // Force a sync to re-download necessary content
            forceSync()
        }
    }

    fun rePairDevice() {
        Log.d("PlaybackEngine", "Re-pair requested.")
        engineScope.launch {
            // Clear saved device code
            devicePreferences.screenCode = null
            // Force a restart of the lifecycle to trigger re-registration
            forceSync()
        }
    }

    fun rebootApp() {
        Log.d("PlaybackEngine", "Reboot requested.")
        // A simple and effective way to restart the entire application process.
        // The foreground service should be automatically restarted by the OS.
        exitProcess(0)
    }
    // -------------------------

    fun start() {
        if (playbackJob?.isActive == true) return
        MainScope().launch {
            playerController.setListener(this@PlaybackEngine)
        }
        playbackJob = engineScope.launch {
            runLifecycle()
        }
    }

    fun stop() {
        engineScope.cancel()
        MainScope().launch {
            playerController.setListener(null)
        }
        mediaContinuation?.cancel()
        PlaybackEngineDispatcher.close()
    }

    fun pauseHeartbeat() {
        Log.d("PlaybackEngine", "Heartbeat paused.")
        heartbeatJob?.cancel()
    }

    fun resumeHeartbeat() {
        Log.d("PlaybackEngine", "Heartbeat resumed.")
        deviceCode?.let { startHeartbeat(it) }
    }

    private suspend fun CoroutineScope.runLifecycle() {
        while (isActive) {
            try {
                val deviceCode = getOrRegisterDevice()
                if (!checkAndPollUntilPaired(deviceCode)) {
                    delay(15_000)
                    continue
                }
                startHeartbeat(deviceCode)
                startConfigPolling(deviceCode)
                runContentLoop(deviceCode)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Log.e("PlaybackEngine", "Critical error in lifecycle", t)
                withContext(Dispatchers.Main) {
                    _state.value = PlaybackState.Error("A critical error occurred: ${t.message}. Retrying...")
                }
                delay(15_000)
            }
        }
    }

    private suspend fun CoroutineScope.getOrRegisterDevice(): String {
        return devicePreferences.screenCode ?: run {
            val newDeviceCode = generateDeviceCode()
            withContext(Dispatchers.Main) { _state.value = PlaybackState.Syncing }
            
            while (isActive) {
                try {
                    val deviceInfo = DeviceInfo(userAgent = "Android TV App / ${Build.MODEL}", timestamp = getIsoTimestamp(), url = "https://v0-xkreen-ai.vercel.app/player")
                    val request = DeviceRegisterRequest(newDeviceCode, deviceInfo)
                    cmsService.registerDevice(request)
                    devicePreferences.screenCode = newDeviceCode
                    return@run newDeviceCode
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e("PlaybackEngine", "Failed to register device", e)
                    withContext(Dispatchers.Main) { _state.value = PlaybackState.Error("Failed to register with server. Retrying...") }
                    delay(10_000)
                }
            }
            throw CancellationException("Scope inactive, cannot register device")
        }
    }
    
    private suspend fun CoroutineScope.checkAndPollUntilPaired(deviceCode: String): Boolean {
        withContext(Dispatchers.Main) { _state.value = PlaybackState.Syncing }
        try {
            val initialStatus = cmsService.getDeviceStatus(deviceCode)
            if (initialStatus.device.isPaired) {
                return true
            }
        } catch (e: Exception) {
            if (e is CancellationException) return false
            val errorMsg = if (e is HttpException) "Server returned error ${e.code()}" else e.message
            Log.e("PlaybackEngine", "Failed to perform initial pairing check: $errorMsg", e)
            withContext(Dispatchers.Main) { _state.value = PlaybackState.Error("Failed to check pairing status ($errorMsg). Retrying...") }
            delay(5000)
            return false
        }

        withContext(Dispatchers.Main) { _state.value = PlaybackState.NeedsPairing(deviceCode) }
        while (isActive) {
            try {
                val status = cmsService.getDeviceStatus(deviceCode)
                if (status.device.isPaired) {
                    return true
                }
                delay(2000)
            } catch (e: Exception) {
                if (e is CancellationException) return false
                Log.w("PlaybackEngine", "Polling for pairing status failed", e)
                withContext(Dispatchers.Main) { _state.value = PlaybackState.NeedsPairing(deviceCode) }
                delay(5000)
            }
        }
        return false
    }

    private fun startHeartbeat(deviceCode: String) {
        heartbeatJob?.cancel()
        heartbeatJob = engineScope.launch {
            while (isActive) {
                try {
                    val currentItem = when (val currentState = _state.value) {
                        is PlaybackState.Playing -> currentState.item
                        is PlaybackState.PlayingWeb -> currentState.item
                        else -> null
                    }
                    val payload = HeartbeatPayload(
                        appVersion = "1.0.0",
                        status = "online",
                        currentItemId = currentItem?.id,
                        cacheUsageBytes = 0L // Passed a default value
                    )
                    cmsService.postHeartbeat(deviceCode, payload)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("PlaybackEngine", "Failed to send heartbeat", e)
                }
                delay(30_000)
            }
        }
    }

    private fun sendEvent(eventType: String, deviceCode: String, itemId: String, message: String? = null) {
        engineScope.launch {
            try {
                val payload = PlaybackEventPayload(eventType, itemId, message)
                cmsService.postEvent(deviceCode, payload)
            } catch (e: Exception) {
                Log.w("PlaybackEngine", "Failed to send event $eventType for item $itemId", e)
            }
        }
    }

    private suspend fun CoroutineScope.runContentLoop(deviceCode: String) {
        var playlistItems: List<PlaylistItem> = emptyList()
        var shuffleIsEnabled = false
        var audioManagementIsEnabled = false

        while (isActive) {
            try {
                if (playlistHasUpdate || playlistItems.isEmpty()) {
                    withContext(Dispatchers.Main) { _state.value = PlaybackState.Syncing }
                    val screenConfig = cmsService.getScreenConfig(deviceCode)
                    val screen = screenConfig.screen

                    val configSignature = (
                            screenConfig.content.joinToString { it.id } +
                            screen.orientation +
                            (screen.shuffle ?: false) +
                            screen.scaleImage +
                            screen.scaleVideo +
                            screen.scaleDocument +
                            screen.backgroundColor +
                            screen.defaultTransition +
                            (screen.enableAudioManagement ?: true) +
                            (screen.volume ?: -1) +
                            (screen.brightness ?: -1)
                        ).hashCode()
                    
                    devicePreferences.configHash = configSignature

                    shuffleIsEnabled = screen.shuffle == true
                    audioManagementIsEnabled = screen.enableAudioManagement ?: true

                    withContext(Dispatchers.Main) {
                        _orientation.value = screen.orientation
                        _backgroundColor.value = screen.backgroundColor ?: "#000000"
                        _defaultTransition.value = screen.defaultTransition ?: "none"
                        _deviceVolume.value = screen.volume ?: -1
                        _screenBrightness.value = screen.brightness ?: -1
                    }
                    
                    val imageScaleMode = screen.scaleImage ?: "fit"
                    val videoScaleMode = screen.scaleVideo ?: "fit"
                    val documentScaleMode = screen.scaleDocument ?: "fit"
                    
                    var tempPlaylist = screenConfig.content.mapNotNull { 
                        it.toPlaylistItem(
                            imageScaleMode = imageScaleMode, 
                            videoScaleMode = videoScaleMode,
                            documentScaleMode = documentScaleMode
                        ) 
                    }
                    
                    if (shuffleIsEnabled) {
                        tempPlaylist = tempPlaylist.shuffled()
                    }
                    
                    playlistItems = tempPlaylist
                    playlistHasUpdate = false
                    
                    // updateCacheUsage() // Commented out
                }

                if (playlistItems.isEmpty()) {
                    withContext(Dispatchers.Main) { _state.value = PlaybackState.NoContent }
                    delay(30_000)
                    continue
                }

                for (i in playlistItems.indices) {
                    if (playlistHasUpdate) {
                        Log.d("PlaybackEngine", "Playlist update detected, restarting content loop.")
                        break
                    }

                    val currentItem = playlistItems[i]
                    val nextItem = playlistItems.getOrNull(i + 1) ?: playlistItems.first()

                    preloadItem(nextItem)

                    withContext(Dispatchers.Main) { _state.value = PlaybackState.Preparing(currentItem) }
                    sendEvent("item_started", deviceCode, currentItem.id)

                    when (currentItem.type) {
                        "video" -> handleVideoItem(currentItem, audioManagementIsEnabled)
                        "image" -> handleMediaItem(currentItem)
                        "web", "googleslides" -> handleWebItem(currentItem)
                        else -> Log.w("PlaybackEngine", "Unsupported content type: ${currentItem.type}")
                    }
                    sendEvent("item_ended", deviceCode, currentItem.id)
                    if (!isActive) break
                }

                if (shuffleIsEnabled) {
                    Log.d("PlaybackEngine", "Reshuffling playlist for next loop.")
                    playlistItems = playlistItems.shuffled()
                }

            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e("PlaybackEngine", "Error in content loop", e)
                val currentItem = (_state.value as? PlaybackState.Playing)?.item
                currentItem?.let { sendEvent("item_error", deviceCode, it.id, e.message) }

                withContext(Dispatchers.Main) {
                    val errorMsg = if (e is HttpException) "Server returned error ${e.code()}" else e.message
                    _state.value = PlaybackState.Error("Error loading content: $errorMsg. Retrying...")
                }
                delay(10_000)
            }
        }
    }

    private fun CoroutineScope.preloadItem(item: PlaylistItem) {
        launch(Dispatchers.IO) {
            try {
                when (item.type) {
                    "video" -> playerController.preload(item.src)
                    "image" -> {
                        val request = ImageRequest.Builder(context)
                            .data(item.src)
                            .build()
                        context.imageLoader.enqueue(request)
                    }
                }
            } catch (e: Exception) {
                Log.w("PlaybackEngine", "Failed to preload item: ${item.src}", e)
            }
        }
    }

    // private fun updateCacheUsage() { // Commented out
    //     engineScope.launch(Dispatchers.IO) { // Commented out
    //         val videoCacheSize = playerController.getCacheSizeBytes() // Commented out
    //         val imageCacheSize = context.imageLoader.diskCache?.size ?: 0L // Commented out
    //         _cacheUsageBytes.emit(videoCacheSize + imageCacheSize) // Commented out
    //     } // Commented out

    private fun startConfigPolling(deviceCode: String) {
        configPollJob?.cancel()
        configPollJob = engineScope.launch(Dispatchers.IO) {
            while(isActive) {
                delay(30_000)
                try {
                    val newConfig = cmsService.getScreenConfig(deviceCode)
                    val newScreen = newConfig.screen

                    val newConfigSignature = (
                            newConfig.content.joinToString { it.id } +
                            newScreen.orientation +
                            (newScreen.shuffle ?: false) +
                            newScreen.scaleImage +
                            newScreen.scaleVideo +
                            newScreen.scaleDocument +
                            newScreen.backgroundColor +
                            newScreen.defaultTransition +
                            (newScreen.enableAudioManagement ?: true) +
                            (newScreen.volume ?: -1) +
                            (newScreen.brightness ?: -1)
                        ).hashCode()

                    if (newConfigSignature != devicePreferences.configHash) {
                        playlistHasUpdate = true
                        Log.d("PlaybackEngine", "Config update detected by poller.")
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("PlaybackEngine", "Config poll failed.", e)
                }
            }
        }
    }

    private suspend fun handleVideoItem(item: PlaylistItem, audioManagementEnabled: Boolean) {
        withContext(Dispatchers.Main) {
            playerController.setMuted(audioManagementEnabled)
            
            _state.value = PlaybackState.Playing(item, Uri.parse(item.src))
            suspendCancellableCoroutine { continuation ->
                mediaContinuation = continuation
                playerController.play(item.src)
            }
        }
    }

    private suspend fun handleMediaItem(item: PlaylistItem) {
        withContext(Dispatchers.Main) {
            _state.value = PlaybackState.Playing(item, Uri.parse(item.src))
        }
        waitForDuration(item.duration ?: 30000L)
    }

    private suspend fun handleWebItem(item: PlaylistItem) {
        withContext(Dispatchers.Main) { _state.value = PlaybackState.PlayingWeb(item) }
        waitForDuration(item.duration ?: 60000L)
    }

    private suspend fun waitForDuration(duration: Long) {
        suspendCancellableCoroutine { continuation ->
            mediaContinuation = continuation
            val waitJob = engineScope.launch(Dispatchers.Default) {
                try {
                    delay(duration)
                } finally {
                    if (continuation.isActive) {
                        continuation.resume(Unit)
                    }
                }
            }
            continuation.invokeOnCancellation {
                waitJob.cancel()
            }
        }
    }

    private fun generateDeviceCode() = (1..5).map { "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".random() }.joinToString("")

    private fun getIsoTimestamp(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }

    override fun onPlaybackEnded() {
        mediaContinuation?.resume(Unit)
        mediaContinuation = null
    }

    override fun onPlaybackError(error: PlaybackException) {
        Log.e("PlayerController", "Playback Error", error)
        val currentItem = (_state.value as? PlaybackState.Playing)?.item
        currentItem?.let { sendEvent("playback_error", deviceCode ?: "unknown", it.id, error.message) }
        mediaContinuation?.resume(Unit)
        mediaContinuation = null
    }
}
