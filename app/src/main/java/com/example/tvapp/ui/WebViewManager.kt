package com.example.tvapp.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Manages a single, persistent WebView instance to be shared across fragments.
 * This prevents reloading web content and improves performance.
 */
@SuppressLint("SetJavaScriptEnabled")
object WebViewManager {

    private var webView: WebView? = null
    private var isWebViewLoading = false

    fun getWebView(context: Context): WebView {
        if (webView == null) {
            // Use application context to avoid memory leaks
            webView = WebView(context.applicationContext).apply {
                // Apply all the necessary settings once
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        isWebViewLoading = true
                        // Make it invisible during initial load to prevent flashes
                        visibility = View.INVISIBLE
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        super.onPageFinished(view, url)
                        isWebViewLoading = false
                        // Show it only after it has finished loading
                        visibility = View.VISIBLE
                    }
                }

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.0.0 Safari/537.36"
                    cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                }

                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                isFocusable = false
                isClickable = false
                setOnTouchListener { _, _ -> true }
            }
        }
        return webView!!
    }

    /**
     * Detaches the WebView from its current parent.
     * Must be called before adding it to a new parent.
     */
    fun detachWebView() {
        webView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }
    }
}