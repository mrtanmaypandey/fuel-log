package app.fuellog

import android.app.Application
import androidx.room.Room
import app.fuellog.data.AppDatabase
import app.fuellog.data.Prefs
import app.fuellog.data.Repository
import app.fuellog.sync.SyncManager
import app.fuellog.work.ReminderWorker

class FuelLogApp : Application() {
    /** Lazy, because the car home screen can query [app.fuellog.car.CarProvider] before onCreate has finished. */
    val repo: Repository by lazy {
        seedForTesting()
        val db = Room.databaseBuilder(this, AppDatabase::class.java, "fuellog.db").build()
        Repository(db, Prefs(this)).also { it.onDataChanged = { ReminderWorker.checkNow(this) } }
    }
    lateinit var sync: SyncManager
        private set

    override fun onCreate() {
        super.onCreate()
        ReminderWorker.schedule(this)
        sync = SyncManager(this, repo)
    }

    /**
     * Debuggable builds only (never release): a database pushed to Android/data/<app>/files/seed.db replaces
     * this app's database on start. Used to test upgrades from older database versions on a real phone.
     */
    private fun seedForTesting() {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val seed = java.io.File(getExternalFilesDir(null) ?: return, "seed.db")
        if (!seed.isFile) return
        val target = getDatabasePath("fuellog.db")
        target.parentFile?.mkdirs()
        listOf("", "-wal", "-shm", "-journal").forEach { java.io.File(target.path + it).delete() }
        seed.copyTo(target, overwrite = true)
        seed.delete()
    }
}
