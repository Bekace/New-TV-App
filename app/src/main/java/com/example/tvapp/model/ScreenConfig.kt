package com.example.tvapp.model

import com.squareup.moshi.Json

// Represents the top-level JSON object from /api/devices/config/[deviceCode]
data class ScreenConfigResponse(
    val screen: Screen,
    val content: List<ContentItem>
)

// Represents the 'screen' object containing config and content, matching the new API structure
data class Screen(
    val id: String,
    val name: String,
    val orientation: String,
    @Json(name = "rotation_degrees") val rotationDegrees: Int?,
    val shuffle: Boolean?,
    @Json(name = "scale_image") val scaleImage: String?,
    @Json(name = "scale_video") val scaleVideo: String?,
    @Json(name = "scale_document") val scaleDocument: String?,
    @Json(name = "background_color") val backgroundColor: String?,
    @Json(name = "default_transition") val defaultTransition: String?,
    @Json(name = "enable_audio_management") val enableAudioManagement: Boolean?,
    val volume: Int?,
    val brightness: Int?
)

// Represents an item in the 'content' array, matching the API documentation
data class ContentItem(
    val id: String,
    @Json(name = "duration_override") val durationOverride: Long?,
    // mute field is no longer needed here
    val media: Media?
) {
    // Helper function to map the new API structure to our internal PlaylistItem
    fun toPlaylistItem(
        imageScaleMode: String,
        videoScaleMode: String,
        documentScaleMode: String
    ): PlaylistItem? {
        if (media == null) return null

        val isGoogleSlides = media.filePath.contains("docs.google.com/presentation")
        val isYouTube = media.mimeType == "video/youtube"

        val type = when {
            isGoogleSlides -> "googleslides"
            isYouTube -> "web"
            media.mimeType?.startsWith("video/") == true -> "video"
            media.mimeType?.startsWith("image/") == true -> "image"
            else -> "web"
        }

        // Use the appropriate scale mode based on content type
        val scaleMode = when (type) {
            "video" -> videoScaleMode
            "image" -> imageScaleMode
            "googleslides", "web" -> documentScaleMode
            else -> "fit"
        }

        val durationInMs = (durationOverride ?: media.duration)?.times(1000)

        return PlaylistItem(
            id = this.id,
            type = type,
            src = media.filePath,
            duration = durationInMs,
            fit = scaleMode,
            cachePolicy = "download"
            // mute is handled globally now
        )
    }
}

// Represents the nested 'media' object inside a ContentItem
data class Media(
    val id: String,
    val name: String?,
    @Json(name = "file_path") val filePath: String,
    @Json(name = "mime_type") val mimeType: String?,
    val duration: Long?
)
