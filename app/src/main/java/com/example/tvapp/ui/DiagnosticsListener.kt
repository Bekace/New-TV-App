package com.example.tvapp.ui

import com.example.tvapp.engine.PlaybackEngine

/**
 * An interface for communication between the DiagnosticsFragment and its host Activity.
 * This allows the fragment to access application-level components like the PlaybackEngine
 * without being tightly coupled to MainActivity.
 */
interface DiagnosticsListener {
    /**
     * Provides a reference to the active PlaybackEngine instance.
     * @return The PlaybackEngine instance, or null if it's not available.
     */
    fun getPlaybackEngine(): PlaybackEngine?
}
