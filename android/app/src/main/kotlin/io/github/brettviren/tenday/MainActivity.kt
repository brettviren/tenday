package io.github.brettviren.tenday

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.graphics.Color
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.GeolocationPermissions
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONTokener
import java.io.IOException

/** The Ten Day web page, from inside the app, filling the screen. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private var answerLocation: ((Boolean) -> Unit)? = null

    @SuppressLint("SetJavaScriptEnabled") // it is our own page
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.setBackgroundColor(Color.TRANSPARENT) // no white flash in the dark
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        setContentView(web)
        window.setDecorFitsSystemWindows(false)
        web.loadUrl(HOME)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        window.insetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    }

    /** Pass the page's places and units on to the widgets' settings. */
    override fun onPause() {
        super.onPause()
        web.evaluateJavascript("JSON.stringify([localStorage.getItem('td.places'), localStorage.getItem('td.metric')])") { result ->
            try {
                val saved = JSONArray(JSONTokener(result).nextValue() as? String ?: return@evaluateJavascript)
                val shared = Shared(this)
                if (!saved.isNull(0)) shared.webPlaces =
                    JSONArray(saved.getString(0)).let { a -> (0 until a.length()).map { Place.fromJson(a.getJSONObject(it)) } }
                if (!saved.isNull(1)) shared.metric = saved.getString(1) == "true"
            } catch (e: JSONException) {
                // The page hasn't saved anything we understand; the widgets do without.
            }
        }
        // The app being open is a chance to find the phone without background permission.
        RefreshJob.schedule(this)
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("(d => d.open && (d.close(), true))(document.getElementById('dlg'))") {
            if (it != "true") finish()
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        answerLocation?.invoke(results.firstOrNull() == PERMISSION_GRANTED)
        answerLocation = null
    }

    private inner class Client : WebViewClient() {
        /** Serve the page from the app's assets, under an address reserved by Google for this. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.url.host != HOST) return null
            val path = request.url.path.orEmpty().trim('/').ifEmpty { "index.html" }
            val type = when (path.substringAfterLast('.')) {
                "html" -> "text/html"
                "js" -> "text/javascript"
                "png" -> "image/png"
                "webmanifest" -> "application/manifest+json"
                else -> "application/octet-stream"
            }
            return try {
                WebResourceResponse(type, "utf-8", assets.open(path))
            } catch (e: IOException) {
                WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), "".byteInputStream())
            }
        }

        /** Android stops the page's process when short of memory, and would stop the app with it. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (detail.didCrash()) finish() else recreate()
            return true
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.host == HOST) return false
            try {
                startActivity(Intent(Intent.ACTION_VIEW, request.url))
            } catch (e: ActivityNotFoundException) {
                // No browser: stay here.
            }
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            if (Locator.allowed(this@MainActivity)) return callback.invoke(origin, true, false)
            answerLocation = { callback.invoke(origin, it, false) }
            requestPermissions(arrayOf(ACCESS_COARSE_LOCATION), 0)
        }
    }

    private companion object {
        const val HOST = "appassets.androidplatform.net"
        const val HOME = "https://$HOST/"
    }
}
