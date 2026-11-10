package io.github.matchaparfait.classcue.android

import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.getcapacitor.BridgeActivity
import com.getcapacitor.BridgeWebViewClient

class MainActivity : BridgeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(ClassCuePlugin::class.java)
        registerPlugin(ClassCueLinkPlugin::class.java)
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        bridge.webView.settings.textZoom = (resources.configuration.fontScale * 100).toInt().coerceIn(80, 200)
        val media = MediaResponse(this)
        bridge.webView.webViewClient = object : BridgeWebViewClient(bridge) {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                media.intercept(request) ?: super.shouldInterceptRequest(view, request)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme != "https" || request.url.host != "localhost"
        }
        ViewCompat.setOnApplyWindowInsetsListener(bridge.webView) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(bridge.webView)
    }
}
