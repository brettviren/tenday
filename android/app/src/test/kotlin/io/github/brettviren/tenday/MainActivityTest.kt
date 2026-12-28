package io.github.brettviren.tenday

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The app's side of showing the page; there is no web engine here to run the page itself. */
@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    private val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    private val activity = controller.get()
    private val web = activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as WebView
    private val client = shadowOf(web).webViewClient

    private fun request(url: String) = object : WebResourceRequest {
        override fun getUrl() = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun servesThePageFromTheApp() {
        val home = client.shouldInterceptRequest(web, request(shadowOf(web).lastLoadedUrl))!!
        assertEquals("text/html", home.mimeType)
        assertTrue("<title>Ten Day</title>" in home.data.bufferedReader().readText())
        val base = shadowOf(web).lastLoadedUrl
        assertEquals("image/png", client.shouldInterceptRequest(web, request(base + "icon-192.png"))!!.mimeType)
        assertEquals(404, client.shouldInterceptRequest(web, request(base + "nothing.html"))!!.statusCode)
        assertNull(client.shouldInterceptRequest(web, request("https://api.open-meteo.com/v1/forecast")))
    }

    @Test fun otherSitesOpenInTheBrowser() {
        assertTrue(!client.shouldOverrideUrlLoading(web, request(shadowOf(web).lastLoadedUrl)))
        assertTrue(client.shouldOverrideUrlLoading(web, request("https://open-meteo.com/")))
        assertEquals("https://open-meteo.com/", shadowOf(activity).nextStartedActivity.dataString)
    }

    @Test fun placesAndUnitsReachTheWidgets() {
        controller.pause()
        val places = """[{"id":"1","name":"Paris","lat":48.85,"lon":2.35,"wu":null}]"""
        // As WebView gives it: the script's result, a string, as JSON.
        val result = JSONObject.quote(JSONArray(listOf(places, "true")).toString())
        shadowOf(web).lastEvaluatedJavascriptCallback.onReceiveValue(result)
        assertEquals(listOf(Place("Paris", 48.85, 2.35)), Shared(activity).webPlaces)
        assertTrue(Shared(activity).metric)
        shadowOf(web).lastEvaluatedJavascriptCallback.onReceiveValue("null") // the page never loaded
        assertEquals(1, Shared(activity).webPlaces.size)
    }

    @Test fun thePageAsksForLocationThroughAndroid() {
        val answers = mutableListOf<Boolean>()
        shadowOf(web).webChromeClient.onGeolocationPermissionsShowPrompt("https://page") { _, allow, _ -> answers += allow }
        assertEquals(ACCESS_COARSE_LOCATION, shadowOf(activity).lastRequestedPermission.requestedPermissions.single())
        activity.onRequestPermissionsResult(0, arrayOf(ACCESS_COARSE_LOCATION), intArrayOf(0))
        assertEquals(listOf(true), answers)
    }
}
