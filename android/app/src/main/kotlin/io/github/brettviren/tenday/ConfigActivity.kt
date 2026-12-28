package io.github.brettviren.tenday

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import java.io.IOException
import java.util.concurrent.Executors

/** A widget's settings, shown when it is placed and again from its long-press menu. */
class ConfigActivity : Activity() {
    private var id = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var options: WidgetOptions
    private var followPhone = true
    private var chosen: Place? = null // kept while "Current location" is selected
    private var here: Place? = null
    private val background = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED) // leaving without saving doesn't place the widget
        id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()

        val store = WidgetStore(this)
        val shared = Shared(this)
        val saved = store.load(id)
        options = saved ?: WidgetOptions.of(store.preset(id), shared.metric).copy(place = shared.webPlaces.firstOrNull())
        chosen = options.place
        followPhone = options.place == null
        here = shared.lastLocation

        setContentView(R.layout.config)
        setUpPlace()
        setUpContents()
        setUpLook()
        findViewById<Button>(R.id.save).apply {
            setText(if (saved == null) R.string.add_widget else R.string.save)
            setOnClickListener { save() }
        }
        findViewById<View>(R.id.preview).addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (r - l != oldR - oldL) findViewById<View>(R.id.preview).post(::preview)
        }
        change { this }
        if (followPhone) locate() else loadForecast(chosen)
    }

    override fun onDestroy() {
        background.shutdown()
        super.onDestroy()
    }

    private fun save() {
        if (!followPhone && chosen == null) return status(getString(R.string.choose_place))
        WidgetStore(this).save(id, options)
        Widgets.show(this, id)
        RefreshJob.schedule(this, restart = true)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        finish()
    }

    private fun change(edit: WidgetOptions.() -> WidgetOptions) {
        options = options.edit().copy(place = chosen.takeUnless { followPhone })
        findViewById<TextView>(R.id.days_label).text = resources.getQuantityString(R.plurals.days, options.days, options.days)
        findViewById<TextView>(R.id.graphs_label).text =
            if (options.graphs == 0) getString(R.string.no_graphs)
            else resources.getQuantityString(R.plurals.graphs, options.graphs, options.graphs, Chart.GRAPH_NAMES.take(options.graphs).joinToString(", "))
        preview()
    }

    /** The widget itself at its real size, shrunk if need be. Uses made-up weather until there is a forecast. */
    private fun preview() {
        val frame = findViewById<FrameLayout>(R.id.preview)
        if (frame.width == 0) return
        val place = if (followPhone) here else chosen
        val real = place?.let { ForecastCache(this).load(it) }
            ?.let { runCatching { Forecast(it.forecast, Units(options.metric), options.days) }.getOrNull() }
        val forecast = real ?: Forecast(Forecast.sample(), Units(options.metric), options.days)
        val (width, height) = Widgets.sizes(this, id).first
        val density = resources.displayMetrics.density
        val views = Widgets.build(this, options, forecast, place?.name ?: getString(if (followPhone) R.string.current_location else R.string.show_place), width, height)
        val view = views.apply(applicationContext, frame)
        val scale = minOf(1f, frame.width * .94f / (width * density), frame.height * .94f / (height * density))
        view.scaleX = scale
        view.scaleY = scale
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        view.setOnClickListener(null)
        view.isClickable = false
        frame.removeAllViews()
        frame.addView(view, FrameLayout.LayoutParams((width * density).toInt(), (height * density).toInt(), Gravity.CENTER))
    }

    // ---- where

    private fun setUpPlace() {
        val group = findViewById<RadioGroup>(R.id.where)
        group.check(if (followPhone) R.id.current_location else R.id.one_place)
        group.setOnCheckedChangeListener { _, checked ->
            followPhone = checked == R.id.current_location
            showPlace()
            change { this }
            if (followPhone) locate() else loadForecast(chosen)
        }
        findViewById<Button>(R.id.allow).setOnClickListener {
            requestPermissions(arrayOf(if (Locator.allowed(this)) ACCESS_BACKGROUND_LOCATION else ACCESS_COARSE_LOCATION), 0)
        }
        val query = findViewById<EditText>(R.id.query)
        query.setOnEditorActionListener { _, _, event -> if (event == null || event.action == KeyEvent.ACTION_DOWN) search(); true }
        findViewById<Button>(R.id.search).setOnClickListener { search() }
        showPlace()
        offer(Shared(this).webPlaces)
    }

    private fun showPlace() {
        findViewById<View>(R.id.finder).visibility = if (followPhone) View.GONE else View.VISIBLE
        findViewById<View>(R.id.allow).visibility =
            if (followPhone && !Locator.allowedInBackground(this)) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.allow).setText(if (Locator.allowed(this)) R.string.allow_background else R.string.allow_location)
        status(
            when {
                !followPhone -> chosen?.label ?: getString(R.string.choose_place)
                !Locator.allowed(this) -> getString(R.string.needs_location)
                !Locator.allowedInBackground(this) -> getString(R.string.needs_background)
                else -> here?.name ?: getString(R.string.locating)
            },
        )
    }

    private fun status(text: String) {
        findViewById<TextView>(R.id.status).text = text
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) = locate()

    private fun locate() {
        showPlace()
        if (!Locator.allowed(this)) return
        work({ Locator.find(this) }) { found ->
            here = found
            if (followPhone) {
                showPlace()
                if (found == null) status(getString(R.string.not_located))
                loadForecast(found)
            }
        }
    }

    private fun search() {
        val query = findViewById<EditText>(R.id.query)
        if (query.text.isBlank()) return
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(query.windowToken, 0)
        status(getString(R.string.searching))
        work({ runCatching { OpenMeteo.search(query.text.toString()) } }) { found ->
            offer(found.getOrDefault(emptyList()).take(8))
            status(getString(if (found.isFailure) R.string.search_failed else if (found.getOrThrow().isEmpty()) R.string.no_match else R.string.choose_place))
        }
    }

    private fun offer(places: List<Place>) {
        val list = findViewById<LinearLayout>(R.id.results)
        list.removeAllViews()
        for (place in places) {
            val button = Button(this, null, android.R.attr.borderlessButtonStyle)
            button.text = place.label
            button.isAllCaps = false
            button.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            button.setOnClickListener {
                chosen = place
                list.removeAllViews() // out of the way of the settings below
                showPlace()
                change { this }
                loadForecast(place)
            }
            list.addView(button)
        }
    }

    private fun loadForecast(place: Place?) {
        if (place == null) return
        work({
            try {
                ForecastCache(this).refresh(place)
            } catch (e: IOException) {
                null // the widget will keep trying
            }
        }) { if (it != null) preview() }
    }

    private fun <T> work(job: () -> T, done: (T) -> Unit) = background.execute {
        val result = job()
        runOnUiThread { if (!isDestroyed) done(result) }
    }

    // ---- what

    private fun setUpContents() {
        slider(R.id.days, options.days) { copy(days = it) }
        slider(R.id.graphs, options.graphs) { copy(graphs = it) }
        switch(R.id.icons, options.icons) { copy(icons = it) }
        switch(R.id.show_place, options.showPlace) { copy(showPlace = it) }
        switch(R.id.show_clock, options.showClock) { copy(showClock = it) }
        findViewById<RadioGroup>(R.id.units).apply {
            check(if (options.metric) R.id.metric else R.id.us)
            setOnCheckedChangeListener { _, checked -> change { copy(metric = checked == R.id.metric) } }
        }
    }

    private fun setUpLook() {
        val names = WidgetOptions.BACKGROUNDS.keys.toList()
        val colors = WidgetOptions.BACKGROUNDS.values.toList()
        spinner(R.id.background, names, colors.indexOf(options.background)) { copy(background = colors[it]) }
        spinner(R.id.text_color, resources.getStringArray(R.array.text_colors).toList(), options.text.ordinal) {
            copy(text = TextColor.entries[it])
        }
    }

    private fun slider(view: Int, value: Int, edit: WidgetOptions.(Int) -> WidgetOptions) = findViewById<SeekBar>(view).run {
        progress = value
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) = change { edit(value) }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    private fun switch(view: Int, value: Boolean, edit: WidgetOptions.(Boolean) -> WidgetOptions) = findViewById<Switch>(view).run {
        isChecked = value
        setOnCheckedChangeListener { _, checked -> change { edit(checked) } }
    }

    private fun spinner(view: Int, names: List<String>, value: Int, edit: WidgetOptions.(Int) -> WidgetOptions) =
        findViewById<Spinner>(view).run {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, names)
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(maxOf(0, value))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>, item: View?, position: Int, itemId: Long) = change { edit(position) }
                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }
        }
}
