package com.example.tvapp.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.tvapp.R
import com.example.tvapp.databinding.ActivityMainBinding
import com.example.tvapp.engine.PlaybackEngine
import com.example.tvapp.engine.PlaybackState
import com.example.tvapp.player.PlayerController
import com.example.tvapp.service.PlaybackService
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity(), DiagnosticsListener {

    private lateinit var binding: ActivityMainBinding
    private var playbackEngine: PlaybackEngine? = null
    private var playerController: PlayerController? = null
    private var isBound = false
    private val orientationHandler = OrientationHandler()
    private lateinit var audioManager: AudioManager

    // --- Logic for diagnostics menu activation ---
    private var leftPressCount = 0
    private var lastLeftPressTime: Long = 0
    private val TRIPLE_PRESS_TIMEOUT = 1000L // 1 second
    // -----------------------------------------

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(className: ComponentName, service: IBinder) {
            val binder = service as PlaybackService.LocalBinder
            playbackEngine = binder.getEngine()
            playerController = binder.getPlayerController()
            isBound = true

            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    launch {
                        playbackEngine?.state?.collectLatest { state ->
                            updateUiForState(state)
                        }
                    }
                    launch {
                        playbackEngine?.orientation?.collectLatest { orientation ->
                            orientationHandler.apply(this@MainActivity, binding.fragmentContainer, orientation)
                        }
                    }
                    launch {
                        playbackEngine?.backgroundColor?.collectLatest { colorString ->
                            try {
                                binding.root.setBackgroundColor(Color.parseColor(colorString))
                            } catch (e: IllegalArgumentException) {
                                Log.w("MainActivity", "Invalid background color format: $colorString")
                                binding.root.setBackgroundColor(Color.BLACK) // Fallback to black
                            }
                        }
                    }
                    launch {
                        playbackEngine?.deviceVolume?.collectLatest { volumePercent ->
                            setDeviceVolume(volumePercent)
                        }
                    }
                    launch {
                        playbackEngine?.screenBrightness?.collectLatest { brightnessPercent ->
                            setScreenBrightness(brightnessPercent)
                        }
                    }
                }
            }
        }

        override fun onServiceDisconnected(arg0: ComponentName) {
            isBound = false
            playbackEngine = null
            playerController = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            startActivity(intent)
            return
        }

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val serviceIntent = Intent(this, PlaybackService::class.java)
        startService(serviceIntent)
    }

    override fun onStart() {
        super.onStart()
        Intent(this, PlaybackService::class.java).also {
            bindService(it, connection, Context.BIND_AUTO_CREATE)
        }
    }

    override fun onStop() {
        super.onStop()
        if (isBound) {
            unbindService(connection)
            isBound = false
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            val currentTime = SystemClock.uptimeMillis()
            if (currentTime - lastLeftPressTime < TRIPLE_PRESS_TIMEOUT) {
                leftPressCount++
            } else {
                leftPressCount = 1
            }
            lastLeftPressTime = currentTime

            if (leftPressCount == 3) {
                showDiagnosticsFragment()
                leftPressCount = 0 // Reset after activation
            }
            return true // Consume the left press event
        } else {
            leftPressCount = 0 // Reset if any other key is pressed
        }

        return super.onKeyDown(keyCode, event)
    }

    private fun showDiagnosticsFragment() {
        // Prevent adding multiple instances
        if (supportFragmentManager.findFragmentByTag(DiagnosticsFragment.TAG) == null) {
            supportFragmentManager.beginTransaction()
                .add(android.R.id.content, DiagnosticsFragment.newInstance(), DiagnosticsFragment.TAG)
                .addToBackStack(null)
                .commit()
        }
    }
    
    private fun setDeviceVolume(percent: Int) {
        if (percent !in 0..100) return

        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val targetVolume = (maxVolume * (percent / 100.0f)).toInt()
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, 0)
    }

    private fun setScreenBrightness(percent: Int) {
        if (percent !in 0..100) return

        val brightnessValue = percent / 100.0f
        val layoutParams = window.attributes
        layoutParams.screenBrightness = brightnessValue
        window.attributes = layoutParams
    }


    private fun updateUiForState(state: PlaybackState) {
        updateStatusMessage(state)
        updateFragment(state)
        styleStatusOverlay(state)
    }

    private fun updateStatusMessage(state: PlaybackState) {
        val statusMessage = when (state) {
            is PlaybackState.NeedsPairing -> "Pairing Code:\n${state.pairingCode}"
            is PlaybackState.Syncing -> "Syncing..."
            is PlaybackState.NoContent -> "No content assigned. Waiting for playlist from CMS..."
            is PlaybackState.Preparing -> "Preparing ${state.item.type}..."
            is PlaybackState.Error -> "Error: ${state.message}"
            else -> null
        }

        if (statusMessage != null) {
            binding.statusTextview.text = statusMessage
            binding.statusTextview.visibility = View.VISIBLE
        } else {
            binding.statusTextview.visibility = View.GONE
        }
    }

    private fun updateFragment(state: PlaybackState) {
        val isPlayingOrPreparing = state is PlaybackState.Playing ||
                state is PlaybackState.PlayingWeb ||
                state is PlaybackState.Preparing

        binding.fragmentContainer.visibility = if (isPlayingOrPreparing) View.VISIBLE else View.GONE

        if (state is PlaybackState.Playing || state is PlaybackState.PlayingWeb) {
            val newFragment = when (state) {
                is PlaybackState.Playing -> {
                    when (state.item.type) {
                        "video" -> VideoFragment.newInstance(state.item.fit).apply {
                            playerController?.let { setPlayerController(it) }
                        }
                        "image" -> ImageFragment.newInstance(state.assetUri.toString(), state.item.fit)
                        else -> null
                    }
                }
                is PlaybackState.PlayingWeb -> {
                    val duration = state.item.duration ?: 60000L
                    when (state.item.type) {
                        "googleslides" -> GoogleSlidesFragment.newInstance(state.item.src, duration, state.item.fit)
                        else -> WebFragment.newInstance(state.item.src, duration, state.item.fit)
                    }
                }
                else -> null
            }
            newFragment?.let { swapFragment(it) }
        }
    }

    private fun styleStatusOverlay(state: PlaybackState) {
        // A blocking state is one that should take over the full screen
        val isBlocking = state is PlaybackState.NeedsPairing || state is PlaybackState.Error || state is PlaybackState.NoContent
        if (isBlocking) {
            binding.statusTextview.apply {
                gravity = Gravity.CENTER
                // Use a red background only for critical errors
                setBackgroundColor(if (state is PlaybackState.Error) Color.RED else Color.TRANSPARENT)
                textSize = if (state is PlaybackState.NeedsPairing) 48f else 20f
                updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                    height = ViewGroup.LayoutParams.MATCH_PARENT
                    setMargins(0, 0, 0, 0)
                }
            }
        } else {
            binding.statusTextview.apply {
                gravity = Gravity.START
                background = getDrawable(R.drawable.status_background)
                textSize = 16f
                updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    width = ViewGroup.LayoutParams.WRAP_CONTENT
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    setMargins(24, 24, 24, 24)
                }
            }
        }
    }

    private fun swapFragment(fragment: Fragment) {
        if (!isFinishing && !isDestroyed) {
            val transaction = supportFragmentManager.beginTransaction()
            val transitionType = playbackEngine?.defaultTransition?.value ?: "none"

            when (transitionType) {
                "fade" -> transaction.setCustomAnimations(R.anim.fade_in, R.anim.fade_out)
                "slide_left" -> transaction.setCustomAnimations(R.anim.slide_in_from_right, R.anim.slide_out_to_left)
                "slide_right" -> transaction.setCustomAnimations(R.anim.slide_in_from_left, R.anim.slide_out_to_right)
                // "none" or any other value will have no animation
            }

            transaction.replace(R.id.fragment_container, fragment)
            transaction.commit()
        }
    }
    
    override fun getPlaybackEngine(): PlaybackEngine? {
        return playbackEngine
    }
}
