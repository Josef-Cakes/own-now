package app.own.launcher

import android.app.AlarmManager
import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.net.Uri
import android.provider.Settings
import java.time.Instant

/** Best-effort background cleanup; the expiry is also checked whenever OWN resumes. */
object SessionTimer {
    private val handler = Handler(Looper.getMainLooper())
    private var pendingCleanup: Runnable? = null

    private fun token(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 919, Intent(context, SessionExpiryReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun openExactAlarmSettings(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return try {
            activity.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${activity.packageName}")
            })
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun schedule(context: Context, session: Session): Boolean {
        val app = context.applicationContext
        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = token(context)
        alarm.cancel(pending)
        pendingCleanup?.let(handler::removeCallbacks)
        pendingCleanup = null
        val deadline = session.expiresAt ?: return true
        if (!canScheduleExact(context)) return false
        try {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline.toEpochMilli(), pending)
        } catch (_: SecurityException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }
        deadline.let {
            val task = Runnable { expireIfDue(app) }
            pendingCleanup = task
            handler.postDelayed(task, (it.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0))
        }
        return true
    }

    fun cancel(context: Context) {
        pendingCleanup?.let(handler::removeCallbacks)
        pendingCleanup = null
        val pending = token(context)
        context.getSystemService(AlarmManager::class.java).cancel(pending)
        pending.cancel()
    }

    internal fun expireIfDue(context: Context) {
        val store = OwnStore(context)
        try {
            val session = store.session() ?: return
            val expiry = session.expiresAt ?: return
            if (Instant.now() >= expiry) {
                val reminderApps = store.grants(session.key).keys.toList()
                if (store.endSession(session.key)) {
                    AccessExpiry.clearReminders(context, reminderApps)
                    cancel(context)
                }
            } else {
                // A stale callback or clock change must not end a newer session.
                schedule(context, session)
            }
        } finally {
            store.close()
        }
    }
}

class SessionExpiryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SessionTimer.expireIfDue(context)
    }
}
