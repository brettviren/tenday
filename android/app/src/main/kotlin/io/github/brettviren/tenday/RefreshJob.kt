package io.github.brettviren.tenday

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.io.IOException
import kotlin.concurrent.thread

/** Fetches what the widgets need, once there is a network, and redraws them. */
class RefreshJob : JobService() {
    @Volatile
    private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            val done = refresh(this)
            if (!stopped) jobFinished(params, !done) // Android tries again later if not done
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return true
    }

    companion object {
        private const val ID = 1

        /**
         * Refresh all widgets soon. Scheduling a job again cancels it if it is running, and Android
         * updates widgets one kind at a time, so this leaves a waiting or running job alone unless
         * told to [restart], as is needed when there is a new place to fetch.
         */
        fun schedule(context: Context, restart: Boolean = false) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!restart && scheduler.getPendingJob(ID) != null) return
            val job = JobInfo.Builder(ID, ComponentName(context, RefreshJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build()
            scheduler.schedule(job)
        }

        /** Returns whether every forecast is now up to date. Blocking. */
        fun refresh(context: Context): Boolean {
            val widgets = Widgets.all(context).values
            val here = if (widgets.any { it.place == null }) Locator.find(context) else null
            val cache = ForecastCache(context)
            val done = widgets.mapNotNull { it.place ?: here }.distinctBy { it.lat to it.lon }.map {
                try {
                    cache.refresh(it)
                    true
                } catch (e: IOException) {
                    false
                }
            }.all { it }
            Widgets.showAll(context)
            return done
        }
    }
}
