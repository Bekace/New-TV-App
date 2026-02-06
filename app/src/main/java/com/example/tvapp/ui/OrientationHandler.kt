package com.example.tvapp.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.View

/**
 * A modular handler for applying orientation and rotation settings to an Activity/View.
 */
class OrientationHandler {

    /**
     * Sets the screen orientation and view rotation based on a CMS directive.
     * This method handles both standard orientation and fixed rotation values.
     *
     * @param activity The target Activity.
     * @param view The root content View to apply rotation transformations to.
     * @param orientationDirective The desired orientation from the CMS, which can be one of:
     * "landscape", "portrait", "rotate-90", "rotate-180", "rotate-270".
     */
    fun apply(activity: Activity, view: View, orientationDirective: String) {
        when (orientationDirective.lowercase()) {
            "landscape" -> {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                applyRotation(view, 0)
            }
            "portrait" -> {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                applyRotation(view, 0)
            }
            "rotate-90" -> {
                // Set a base orientation and then rotate the view
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                applyRotation(view, 90)
            }
            "rotate-180" -> {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                applyRotation(view, 180)
            }
            "rotate-270" -> {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                applyRotation(view, 270)
            }
            else -> {
                // Default or unspecified behavior
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                applyRotation(view, 0)
            }
        }
    }

    /**
     * Applies a rotation transformation to a given View, acting as a fallback for devices
     * where system-level rotation is unreliable. It also scales the view to ensure it fits
     * the screen bounds perfectly after rotation.
     *
     * @param view The View to rotate (e.g., the main fragment container).
     * @param rotationDegrees The rotation angle (0, 90, 180, 270).
     */
    private fun applyRotation(view: View, rotationDegrees: Int) {
        val rotation = rotationDegrees.toFloat()
        view.rotation = rotation

        if (rotation == 90f || rotation == 270f) {
            // When rotating by 90 or 270, the view's width becomes its height and vice versa.
            // We need to scale it to fit the original screen dimensions.
            val rootView = view.rootView
            val screenWidth = rootView.width.toFloat()
            val screenHeight = rootView.height.toFloat()

            if (screenWidth > 0 && screenHeight > 0) {
                // Scale the view to fit the parent's original bounds
                view.scaleX = screenHeight / screenWidth
                view.scaleY = screenWidth / screenHeight
            }
        } else {
            // For 0 and 180 degrees, no scaling is needed.
            view.scaleX = 1f
            view.scaleY = 1f
        }
    }
}
