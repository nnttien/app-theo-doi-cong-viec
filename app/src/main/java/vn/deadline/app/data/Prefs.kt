package vn.deadline.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import vn.deadline.app.core.PlanPrefs
import vn.deadline.app.core.ReminderPrefs

private val Context.store by preferencesDataStore("settings")

data class Settings(
    val onboarded: Boolean = false,
    /** 0: theo máy, 1: sáng, 2: tối */
    val theme: Int = 0,
    val calendarMode: Int = 1,
    val overviewMin: Int = 420,
    val reviewMin: Int = 1290,
    val maxPerDay: Int = 240,
    val minFree: Int = 120,
    val focusFrom: Int = 480,
    val focusTo: Int = 660,
    val focusMinutes: Int = 50,
    val strictFocus: Boolean = false,
    val soundId: String? = null,
    val volume: Float = 0.45f,
    val lastBackup: Long = 0,
    val installedAt: Long = 0,
    val breakEndsAt: Long = 0,
) {
    val plan get() = PlanPrefs(maxPerDay, minFree, focusFrom, focusTo)
    val reminders get() = ReminderPrefs(overviewMin, reviewMin)
}

class Prefs(private val ctx: Context) {
    private object K {
        val onboarded = booleanPreferencesKey("onboarded")
        val theme = intPreferencesKey("theme")
        val mode = intPreferencesKey("calendarMode")
        val overview = intPreferencesKey("overview")
        val review = intPreferencesKey("review")
        val maxPerDay = intPreferencesKey("maxPerDay")
        val minFree = intPreferencesKey("minFree")
        val focusFrom = intPreferencesKey("focusFrom")
        val focusTo = intPreferencesKey("focusTo")
        val focusMinutes = intPreferencesKey("focusMinutes")
        val strict = booleanPreferencesKey("strictFocus")
        val sound = stringPreferencesKey("sound")
        val volume = floatPreferencesKey("volume")
        val lastBackup = longPreferencesKey("lastBackup")
        val installed = longPreferencesKey("installedAt")
        val breakEnds = longPreferencesKey("breakEndsAt")
    }

    val flow: Flow<Settings> = ctx.store.data.map(::read)

    private fun read(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            p[K.onboarded] ?: d.onboarded, p[K.theme] ?: d.theme, p[K.mode] ?: d.calendarMode, p[K.overview] ?: d.overviewMin,
            p[K.review] ?: d.reviewMin, p[K.maxPerDay] ?: d.maxPerDay, p[K.minFree] ?: d.minFree, p[K.focusFrom] ?: d.focusFrom,
            p[K.focusTo] ?: d.focusTo, p[K.focusMinutes] ?: d.focusMinutes, p[K.strict] ?: d.strictFocus, p[K.sound], p[K.volume] ?: d.volume,
            p[K.lastBackup] ?: 0, p[K.installed] ?: 0, p[K.breakEnds] ?: 0,
        )
    }

    suspend fun update(f: (Settings) -> Settings) {
        ctx.store.edit { p ->
            val s = f(read(p))
            p[K.onboarded] = s.onboarded; p[K.theme] = s.theme; p[K.mode] = s.calendarMode; p[K.overview] = s.overviewMin
            p[K.review] = s.reviewMin; p[K.maxPerDay] = s.maxPerDay; p[K.minFree] = s.minFree; p[K.focusFrom] = s.focusFrom
            p[K.focusTo] = s.focusTo; p[K.focusMinutes] = s.focusMinutes; p[K.strict] = s.strictFocus
            s.soundId.let { if (it == null) p.remove(K.sound) else p[K.sound] = it }
            p[K.volume] = s.volume; p[K.lastBackup] = s.lastBackup; p[K.installed] = s.installedAt; p[K.breakEnds] = s.breakEndsAt
        }
    }
}
