package xyz.serenitty.volume

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/** A settings change is a wake-up signal; AudioManager is the source of the media level. */
class WidgetLevelJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (VolumeWidget.refresh(this, onlyIfChanged = true)) {
            // Content triggers are one-shot. Re-arm after the read, even if the level didn't change.
            schedule(this)
        }
        return false
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 1

        fun ensureScheduled(context: Context) {
            if (scheduler(context).getPendingJob(ID) == null) schedule(context)
        }

        fun cancel(context: Context) = scheduler(context).cancel(ID)

        private fun scheduler(context: Context) = requireNotNull(context.getSystemService(JobScheduler::class.java))

        private fun schedule(context: Context) {
            val trigger = JobInfo.TriggerContentUri(Settings.System.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
            scheduler(context).schedule(JobInfo.Builder(ID, ComponentName(context, WidgetLevelJob::class.java))
                .addTriggerContentUri(trigger)
                .setTriggerContentUpdateDelay(500)
                .setTriggerContentMaxDelay(2000)
                .build())
        }
    }
}
