package id.dwiki.pusatpribadi

import android.app.Application
import androidx.work.Configuration
import id.dwiki.pusatpribadi.sync.InboxWorker
import id.dwiki.pusatpribadi.sync.SyncScheduler

/** WorkManager is initialised on demand from this provider (default initializer removed in the manifest). */
class PusatApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.quickCard.start()
        SyncScheduler.schedulePeriodic(this)
        InboxWorker.schedule(this)
    }
}
