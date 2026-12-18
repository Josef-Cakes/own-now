package app.own.launcher

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Snapshot only alarms that may have been active when the old OWN alarm was retired. */
data class RetiredAlarmNotice(val hour: Int, val minute: Int)

fun retiredAlarmNotice(enabled: Boolean, ringing: Boolean, hour: Int, minute: Int): RetiredAlarmNotice? =
    if ((enabled || ringing) && hour in 0..23 && minute in 0..59) RetiredAlarmNotice(hour, minute) else null

/** Cancels only the old OWN alarm token and preserves a durable handoff reminder. */
object RetiredAlarmMigration {
    private const val LEGACY_PREFS = "own_alarm"
    private const val RETIREMENT_PREFS = "own_alarm_retirement"
    private const val PROCESSED = "processed"
    private const val NEEDS_NOTICE = "needs_notice"

    @Synchronized
    fun run(context: Context) {
        val app = context.applicationContext
        val legacy = app.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val retirement = app.getSharedPreferences(RETIREMENT_PREFS, Context.MODE_PRIVATE)
        var saved = retirement.getBoolean(PROCESSED, false)
        if (!saved) {
            val notice = retiredAlarmNotice(
                legacy.getBoolean("enabled", false), legacy.getBoolean("ringing", false),
                legacy.getInt("hour", 7), legacy.getInt("minute", 0)
            )
            val edit = retirement.edit().putBoolean(NEEDS_NOTICE, notice != null)
                .putBoolean(PROCESSED, true)
            if (notice != null) edit.putInt("hour", notice.hour).putInt("minute", notice.minute)
            saved = edit.commit()
        }

        // This is the same request code, component and immutable flag used by the old app.
        // NO_CREATE prevents creating an alarm or modifying the phone Clock's alarms.
        val intent = Intent().setClassName(app.packageName, "app.own.launcher.OwnAlarmReceiver")
        val oldAlarm = PendingIntent.getBroadcast(app, 0, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        oldAlarm?.let {
            app.getSystemService(AlarmManager::class.java).cancel(it)
            it.cancel()
        }
        try {
            app.stopService(Intent().setClassName(app.packageName, "app.own.launcher.OwnAlarmService"))
        } catch (_: SecurityException) { }
        app.getSystemService(NotificationManager::class.java).apply {
            cancel(803)
            cancel(804)
        }
        if (saved) legacy.edit().putBoolean("enabled", false).putBoolean("ringing", false).commit()
    }

    fun pendingNotice(context: Context): RetiredAlarmNotice? {
        val prefs = context.getSharedPreferences(RETIREMENT_PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(NEEDS_NOTICE, false)) return null
        return retiredAlarmNotice(true, false, prefs.getInt("hour", -1), prefs.getInt("minute", -1))
    }

    fun acknowledge(context: Context) {
        context.getSharedPreferences(RETIREMENT_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(NEEDS_NOTICE, false).commit()
    }
}

class OwnApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        RetiredAlarmMigration.run(this)
    }
}

class RetiredAlarmUpgradeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) RetiredAlarmMigration.run(context)
    }
}
