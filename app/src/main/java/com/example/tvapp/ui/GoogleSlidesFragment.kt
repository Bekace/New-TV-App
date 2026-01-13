package com.example.tvapp.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.fragment.app.Fragment
import com.example.tvapp.databinding.FragmentGoogleSlidesBinding

class GoogleSlidesFragment : Fragment() {

    private var _binding: FragmentGoogleSlidesBinding? = null
    private val binding get() = _binding!!

    private lateinit var webView: WebView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentGoogleSlidesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val url = arguments?.getString(ARG_WEB_URL) ?: return

        // Get the shared WebView instance
        webView = WebViewManager.getWebView(requireContext())

        // Add the WebView to our fragment's layout
        binding.root.addView(
            webView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Only load the URL if it's different from the one already in the WebView
        if (webView.url != url) {
            binding.progressBar.visibility = View.VISIBLE
            webView.visibility = View.INVISIBLE
            webView.loadUrl(url)
        } else {
            // If the URL is the same, the content is already loaded.
            // Hide the progress bar immediately.
            binding.progressBar.visibility = View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // Detach the WebView from this fragment's view hierarchy
        // so it can be re-used by the next fragment.
        WebViewManager.detachWebView()
        _binding = null
    }

    companion object {
        private const val ARG_WEB_URL = "web_url"
        private const val ARG_WEB_DURATION = "web_duration"

        fun newInstance(url: String, duration: Long): GoogleSlidesFragment {
            return GoogleSlidesFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_WEB_URL, url)
                    putLong(ARG_WEB_DURATION, duration)
                }
            }
        }
    }
}