package io.github.brettviren.tenday

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class WidgetTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val manager = AppWidgetManager.getInstance(context)
    private val paris = Place("Paris", 48.85, 2.35, "France")
    private val today = LocalDate.now(ZoneOffset.UTC)

    private fun place(preset: Preset, options: WidgetOptions? = null): Int {
        val id = shadowOf(manager).createWidget(PROVIDERS.getValue(preset), R.layout.widget)
        val info = AppWidgetProviderInfo().apply { provider = ComponentName(context, PROVIDERS.getValue(preset)) }
        shadowOf(manager).addBoundWidget(id, info)
        options?.let { WidgetStore(context).save(id, it) }
        return id
    }

    @Test fun optionsSurviveSaving() {
        val store = WidgetStore(context)
        for (options in listOf(
            WidgetOptions.of(Preset.STRIP, true),
            WidgetOptions(3, 2, true, false, paris, false, true, Color.TRANSPARENT, TextColor.DARK),
        )) {
            store.save(7, options)
            assertEquals(options, store.load(7))
        }
        store.delete(intArrayOf(7))
        assertNull(store.load(7))
    }

    @Test fun showsSavedForecast() {
        ForecastCache(context).save(paris, Forecast.sample(today))
        val id = place(Preset.FIVE_DAYS, WidgetOptions.of(Preset.FIVE_DAYS, false).copy(place = paris, showClock = true))
        Widgets.show(context, id)
        val view = shadowOf(manager).getViewFor(id)
        assertEquals("Paris", view.findViewById<TextView>(R.id.place).text)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.clock).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.chart).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.message).visibility)
    }

    @Test fun saysHowOldAnOldForecastIs() {
        ForecastCache(context).save(paris, Forecast.sample(today), System.currentTimeMillis() - 5 * 3_600_000L)
        val id = place(Preset.FIVE_DAYS, WidgetOptions.of(Preset.FIVE_DAYS, false).copy(place = paris))
        Widgets.show(context, id)
        assertEquals("Paris · 5 h old", shadowOf(manager).getViewFor(id).findViewById<TextView>(R.id.place).text)
    }

    @Test fun saysWhyItIsEmpty() {
        fun message(place: Place?): CharSequence {
            val id = place(Preset.FIVE_DAYS, WidgetOptions.of(Preset.FIVE_DAYS, false).copy(place = place))
            Widgets.show(context, id)
            return shadowOf(manager).getViewFor(id).findViewById<TextView>(R.id.message).text
        }
        assertTrue(message(null).startsWith("Can't tell where"))
        assertEquals("Waiting for the forecast", message(paris))
    }

    @Test fun currentLocationIsRememberedForWhenItCannotBeRead() {
        assertNull(Locator.find(context))
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(ACCESS_COARSE_LOCATION)
        val locations = shadowOf(context.getSystemService(LocationManager::class.java))
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        locations.simulateLocation(Location(LocationManager.NETWORK_PROVIDER).apply {
            latitude = 40.7128; longitude = -74.006; time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        })
        assertEquals(40.71 to -74.01, Locator.find(context)?.let { it.lat to it.lon })
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(ACCESS_COARSE_LOCATION)
        assertEquals(40.71, Locator.find(context)?.lat)
    }

    @Test fun cacheIsFreshForAnHour() {
        val cache = ForecastCache(context)
        assertNull(cache.load(paris))
        cache.save(paris, Forecast.sample(today), 1_000_000_000_000)
        val entry = cache.load(paris)!!
        assertTrue(entry.isFresh(1_000_000_000_000 + 54 * 60_000))
        assertTrue(!entry.isFresh(1_000_000_000_000 + 55 * 60_000))
        assertTrue(!entry.isFresh(999_999_999_999))
    }

    @Test fun updatesDoNotCancelARefreshAlreadyUnderWay() {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        FiveDaysWidget().onUpdate(context, manager, intArrayOf())
        val first = scheduler.allPendingJobs.single()
        StripWidget().onUpdate(context, manager, intArrayOf())
        assertSame(first, scheduler.allPendingJobs.single())
        RefreshJob.schedule(context, restart = true)
        assertNotSame(first, scheduler.allPendingJobs.single())
    }

    @Test fun settingsScreen() {
        Shared(context).webPlaces = listOf(Place.fromJson(JSONObject("""{"id":"1","name":"Paris","lat":48.85,"lon":2.35,"wu":null}""")))
        ForecastCache(context).save(paris, Forecast.sample(today)) // so that nothing is fetched
        val id = place(Preset.TODAY)
        val intent = Intent(context, ConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        val activity = Robolectric.buildActivity(ConfigActivity::class.java, intent).setup().get()
        fun <T : View> find(view: Int): T = activity.findViewById(view)

        assertEquals("Paris", find<TextView>(R.id.status).text)
        assertEquals("1 graph: temperature", find<TextView>(R.id.graphs_label).text)
        find<SeekBar>(R.id.days).progress = 4
        find<SeekBar>(R.id.graphs).progress = 2
        find<Switch>(R.id.icons).isChecked = true
        find<Switch>(R.id.show_clock).isChecked = true
        find<RadioGroup>(R.id.units).check(R.id.metric)
        find<Spinner>(R.id.background).setSelection(0)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("4 days", find<TextView>(R.id.days_label).text)
        assertEquals(1, find<FrameLayout>(R.id.preview).childCount)
        find<View>(R.id.save).performClick()

        assertTrue(activity.isFinishing)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(activity).resultCode)
        val saved = WidgetStore(context).load(id)!!
        assertEquals(WidgetOptions(4, 2, true, true, Place("Paris", 48.85, 2.35), true, true, Color.TRANSPARENT), saved)
    }

    @Test fun settingsNeedAPlace() {
        val id = place(Preset.TODAY)
        val intent = Intent(context, ConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        val activity = Robolectric.buildActivity(ConfigActivity::class.java, intent).setup().get()
        activity.findViewById<RadioGroup>(R.id.where).check(R.id.one_place)
        activity.findViewById<View>(R.id.save).performClick()
        assertTrue(!activity.isFinishing)
        assertNull(WidgetStore(context).load(id))
        assertNotNull(activity.findViewById<EditText>(R.id.query))
    }

    @Test fun everyPresetIsInThePicker() {
        val receivers = context.packageManager.queryBroadcastReceivers(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(context.packageName), 0)
        assertEquals(PROVIDERS.values.map { ComponentName(context, it).className }.toSet(), receivers.map { it.activityInfo.name }.toSet())
        assertEquals(Preset.entries.toSet(), PROVIDERS.keys)
    }
}
