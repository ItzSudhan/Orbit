package dev.orbit.android.update

import android.app.job.JobParameters
import android.app.job.JobService
import dev.orbit.android.data.OrbitRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Daily update check (JobScheduler, network-connected constraint). Platform API instead of
 * WorkManager so the APK doesn't pull in Room/SQLite for one periodic job.
 */
class UpdateJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        OrbitRepository.init(this)
        Updater.init(this)
        job = scope.launch {
            try { Updater.runDailyJob() } finally { jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }
}
