package com.example.tvapp.ui

import android.webkit.JavascriptInterface

/**
 * A dedicated bridge class to expose native Android functions to the WebView.
 */
class WebAppInterface(
    /**
     * A lambda function that will be invoked when the web page calls the onPairingComplete method.
     */
    private val onComplete: () -> Unit
) {
    /**
     * This function is exposed to the JavaScript running in the WebView.
     * It is called by the web page when the pairing process is successful.
     */
    @JavascriptInterface
    fun onPairingComplete() {
        onComplete()
    }
}