package vn.deadline.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vn.deadline.app.audio.SoundPlayer
import vn.deadline.app.data.AppDb
import vn.deadline.app.data.Prefs
import vn.deadline.app.data.Repo
import vn.deadline.app.notify.AlarmScheduler
import vn.deadline.app.notify.DailySync
import vn.deadline.app.notify.FocusControl
import vn.deadline.app.notify.Notifier

class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = Room.databaseBuilder(app, AppDb::class.java, "deadline.db").build()
    val prefs = Prefs(app)
    val repo = Repo(app, db, scope)
    val notifier = Notifier(app)
    val sound = SoundPlayer(app, prefs, scope)
    val alarms = AlarmScheduler(app, db.alarms(), repo, prefs, notifier).also { repo.alarms = it }
    val focus = FocusControl(repo, prefs, alarms, notifier, sound)
}

class App : Application() {
    lateinit var c: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        c = AppContainer(this)
        c.notifier.createChannels()
        DailySync.enqueue(this)
        c.scope.launch {
            c.repo.seed()
            c.prefs.update { if (it.installedAt == 0L) it.copy(installedAt = System.currentTimeMillis()) else it }
        }
    }
}

val Context.container get() = (applicationContext as App).c
