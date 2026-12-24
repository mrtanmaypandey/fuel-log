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
}
