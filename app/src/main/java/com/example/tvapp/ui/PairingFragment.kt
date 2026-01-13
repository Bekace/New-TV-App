package com.example.tvapp.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.fragment.app.Fragment
import com.example.tvapp.databinding.FragmentPairingBinding

class PairingFragment : Fragment() {

    private var _binding: FragmentPairingBinding? = null
    private val binding get() = _binding!!
    private var callback: PairingListener? = null

    interface PairingListener {
        fun onPairingComplete(deviceCode: String)
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)
        callback = context as? PairingListener
            ?: throw ClassCastException("$context must implement PairingListener")
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPairingBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val pairingCode = arguments?.getString(ARG_PAIRING_CODE) ?: return
        setupWebView(pairingCode)
        binding.webView.loadUrl("https://v0-xkreen-ai.vercel.app/player?tv=true")
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(pairingCode: String) {
        binding.webView.apply {
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    binding.progressBar.visibility = View.VISIBLE
                    binding.webView.visibility = View.INVISIBLE
                }

                override fun onPageFinished(view: WebView, url: String) {
                    binding.progressBar.visibility = View.GONE
                    binding.webView.visibility = View.VISIBLE
                    // Inject the pairing code into the loaded page
                    val script = "if(typeof window.displayPairingCode === 'function') { window.displayPairingCode('$pairingCode'); }"
                    view.evaluateJavascript(script, null)
                }
            }

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_NO_CACHE // Pairing page should always be fresh
            }

            addJavascriptInterface(WebAppInterface(onComplete = {
                // When the web page calls onPairingComplete(), we trigger our native callback
                activity?.runOnUiThread {
                    callback?.onPairingComplete(pairingCode) // Pass the code back
                }
            }), "AndroidInterface")

            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        }
    }

    override fun onDetach() {
        super.onDetach()
        callback = null
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.webView.destroy()
        _binding = null
    }

    companion object {
        private const val ARG_PAIRING_CODE = "pairing_code"
        fun newInstance(pairingCode: String) = PairingFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_PAIRING_CODE, pairingCode)
            }
        }
    }
}