package com.example.tvapp.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.IBinder
import android.view.View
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

class MainActivity : FragmentActivity(), PairingFragment.PairingListener {

    private lateinit var binding: ActivityMainBinding
    private var playbackEngine: PlaybackEngine? = null
    private var playerController: PlayerController? = null
    private var isBound = false
    private var currentPairingCode: String? = null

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
                            applyOrientation(orientation)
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

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Removed startService from here. It will now start in onStart().
    }

    override fun onStart() {
        super.onStart()
        val serviceIntent = Intent(this, PlaybackService::class.java)
        startService(serviceIntent) // Service now starts when activity is visible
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
        // Explicitly stop the service when the activity is no longer visible
        val serviceIntent = Intent(this, PlaybackService::class.java)
        stopService(serviceIntent)
    }

    override fun onPairingComplete(deviceCode: String) {
        // 1. Remove the web pairing fragment to reveal the native UI underneath.
        supportFragmentManager.findFragmentById(R.id.fragment_container)?.let {
            supportFragmentManager.beginTransaction().remove(it).commit()
        }

        // 2. Tell the engine that pairing is successful, passing the deviceCode saved by the web.
        playbackEngine?.onPairingSuccess(deviceCode)
    }

    private fun applyOrientation(orientation: String) {
        requestedOrientation = when (orientation.lowercase()) {
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun updateUiForState(state: PlaybackState) {
        if (state is PlaybackState.NeedsPairing) {
            // The engine generates the code, and we pass it to the fragment.
            this.currentPairingCode = state.pairingCode
            swapFragment(PairingFragment.newInstance(state.pairingCode))
            binding.statusTextview.visibility = View.GONE
            binding.fragmentContainer.visibility = View.VISIBLE
            return
        }

        val statusMessage = when (state) {
            is PlaybackState.Syncing -> "Syncing..."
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

        val isPlayingOrPreparing = state is PlaybackState.Playing ||
                state is PlaybackState.PlayingWeb ||
                state is PlaybackState.Preparing

        if (isPlayingOrPreparing) {
            binding.fragmentContainer.visibility = View.VISIBLE
        } else {
            binding.fragmentContainer.visibility = View.GONE
        }

        if (state is PlaybackState.Playing || state is PlaybackState.PlayingWeb) {
            val newFragment = when (state) {
                is PlaybackState.Playing -> {
                    when (state.item.type) {
                        "video" -> VideoFragment.newInstance().apply {
                            playerController?.let { setPlayerController(it) }
                        }
                        "image" -> ImageFragment.newInstance(state.assetUri.toString())
                        else -> null
                    }
                }
                is PlaybackState.PlayingWeb -> {
                    val duration = state.item.duration ?: 60000L
                    when (state.item.type) {
                        "googleslides" -> GoogleSlidesFragment.newInstance(state.item.src, duration)
                        else -> WebFragment.newInstance(state.item.src, duration)
                    }
                }
                else -> null
            }
            newFragment?.let { swapFragment(it) }
        }
    }

    private fun swapFragment(fragment: Fragment) {
        if (!isFinishing && !isDestroyed) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commit()
        }
    }
}