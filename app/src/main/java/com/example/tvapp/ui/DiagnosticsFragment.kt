package com.example.tvapp.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.tvapp.databinding.FragmentDiagnosticsBinding
import com.example.tvapp.engine.PlaybackEngine
import com.example.tvapp.engine.PlaybackState
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
// import java.text.DecimalFormat // Commented out

class DiagnosticsFragment : Fragment() {

    private var _binding: FragmentDiagnosticsBinding? = null
    private val binding get() = _binding!!
    private var listener: DiagnosticsListener? = null
    private var playbackEngine: PlaybackEngine? = null

    override fun onAttach(context: Context) {
        super.onAttach(context)
        if (context is DiagnosticsListener) {
            listener = context
        } else {
            throw RuntimeException("$context must implement DiagnosticsListener")
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDiagnosticsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        playbackEngine = listener?.getPlaybackEngine()

        if (playbackEngine == null) {
            binding.deviceCodeTextview.text = "Error: PlaybackEngine not available."
            // Disable buttons if engine is not available
            binding.forceSyncButton.isEnabled = false
            binding.clearCacheButton.isEnabled = false
            binding.repairDeviceButton.isEnabled = false
            binding.rebootAppButton.isEnabled = false
            return
        }

        populateInfo()
        setupClickListeners()
        setupFocus()
        setupKeyListener(view)
    }

    private fun populateInfo() {
        binding.deviceCodeTextview.text = "Device Code: ${playbackEngine?.deviceCode ?: "N/A"}"
        // binding.appVersionTextview.text = "App Version: ${context?.packageManager?.getPackageInfo(context?.packageName ?: "", 0)?.versionName ?: "N/A"}" // Commented out
        binding.appVersionTextview.text = "App Version: (Not available)"

        viewLifecycleOwner.lifecycleScope.launch {
            playbackEngine?.state?.collectLatest { state ->
                val statusText = when (state) {
                    is PlaybackState.Playing -> "Status: Playing (${state.item.type})"
                    is PlaybackState.PlayingWeb -> "Status: Playing (${state.item.type})"
                    is PlaybackState.Preparing -> "Status: Preparing content..."
                    is PlaybackState.Syncing -> "Status: Syncing..."
                    is PlaybackState.NoContent -> "Status: Waiting for content"
                    is PlaybackState.NeedsPairing -> "Status: Awaiting Pairing"
                    is PlaybackState.Error -> "Status: Error"
                    else -> "Status: Idle"
                }
                binding.statusTextview.text = statusText

                val contentText = when (state) {
                    is PlaybackState.Playing -> "Current Content: ${state.item.src}"
                    is PlaybackState.PlayingWeb -> "Current Content: ${state.item.src}"
                    is PlaybackState.Preparing -> "Preparing: ${state.item.src}"
                    else -> "Current Content: None"
                }
                binding.currentContentTextview.text = contentText
                
                // Hide progress bar when not syncing
                binding.progressBar.isVisible = state is PlaybackState.Syncing
            }
        }
        
        // viewLifecycleOwner.lifecycleScope.launch { // Commented out
        //     playbackEngine?.cacheUsageBytes?.collectLatest { bytes -> // Commented out
        //         binding.cacheUsageTextview.text = "Cache Usage: ${formatBytes(bytes)} / ${formatBytes(PlayerController.CACHE_SIZE_BYTES)}" // Commented out
        //     } // Commented out
        // } // Commented out
        binding.cacheUsageTextview.text = "Cache Usage: (Not available)"
    }

    private fun setupClickListeners() {
        binding.forceSyncButton.setOnClickListener {
            binding.progressBar.isVisible = true
            playbackEngine?.forceSync()
        }

        binding.clearCacheButton.setOnClickListener {
            binding.progressBar.isVisible = true
            playbackEngine?.clearCache()
        }
        
        binding.repairDeviceButton.setOnClickListener {
            binding.progressBar.isVisible = true
            playbackEngine?.rePairDevice()
            parentFragmentManager.popBackStack()
        }

        binding.rebootAppButton.setOnClickListener {
            playbackEngine?.rebootApp()
        }
    }

    private fun setupFocus() {
        binding.forceSyncButton.requestFocus()
    }

    private fun setupKeyListener(view: View) {
        view.isFocusableInTouchMode = true
        view.requestFocus()
        view.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_BACK) {
                parentFragmentManager.popBackStack()
                return@setOnKeyListener true
            }
            return@setOnKeyListener false
        }
    }

    // private fun formatBytes(bytes: Long): String { // Commented out
    //     if (bytes <= 0) return "0 B" // Commented out
    //     val units = arrayOf("B", "KB", "MB", "GB", "TB") // Commented out
    //     val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt() // Commented out
    //     return DecimalFormat("#,##0.#").format(bytes / Math.pow(1024.0, digitGroups.toDouble())) + " " + units[digitGroups] // Commented out
    // } // Commented out

    override fun onDetach() {
        super.onDetach()
        listener = null
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "DiagnosticsFragment"
        fun newInstance(): DiagnosticsFragment {
            return DiagnosticsFragment()
        }
    }
}
