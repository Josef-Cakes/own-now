package app.own.launcher

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import java.time.Instant
import java.time.ZoneId

/** Reports and extends a session grant only while its original session remains active. */
object AccessExpiry {
    enum class ScheduleResult { EXACT, INEXACT, FAILED }
    private const val CHANNEL = "session_access_expiry"
    private const val APP = "app"
    private const val PERIOD = "period"
    private const val DEADLINE = "deadline"
    private const val EXTEND = "app.own.launcher.EXTEND_ACCESS"

    /** Remove session-owned reminders after the corresponding durable session has ended. */
    fun clearReminders(context: Context, apps: Collection<String>) {
        apps.forEach { cancelReminder(context, it) }
        ExpiryOverlay.dismissAll(context)
    }

    /** Cancel only the superseded grant for this app, not other apps' notices. */
    fun clearReminder(context: Context, app: String, period: String) {
        cancelReminder(context, app)
        ExpiryOverlay.dismissApp(context, app, period)
    }

    private fun cancelReminder(context: Context, app: String) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val intent = Intent(context, AccessExpiryReceiver::class.java).apply {
            data = Uri.fromParts("own-access", app, null)
        }
        PendingIntent.getBroadcast(context, 0, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { pending ->
            alarms.cancel(pending)
            pending.cancel()
        }
        notifications.cancel(app.hashCode())
    }

    fun schedule(context: Context, app: String, period: String, deadline: Long): ScheduleResult {
        val intent = Intent(context, AccessExpiryReceiver::class.java).apply {
            data = Uri.fromParts("own-access", app, null)
            putExtra(APP, app)
            putExtra(PERIOD, period)
            putExtra(DEADLINE, deadline)
        }
        val pending = PendingIntent.getBroadcast(context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarm = context.getSystemService(AlarmManager::class.java)
        if (SessionTimer.canScheduleExact(context)) {
            try {
                alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, pending)
                return ScheduleResult.EXACT
            } catch (_: SecurityException) { } catch (_: IllegalArgumentException) { }
        }
        return try {
            alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, pending)
            ScheduleResult.INEXACT
        } catch (_: SecurityException) { ScheduleResult.FAILED }
        catch (_: IllegalArgumentException) { ScheduleResult.FAILED }
    }

    fun notificationsEnabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(CHANNEL)
        return (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled() && (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
    }

    internal fun expiredGrant(context: Context, app: String, period: String, deadline: Long): AppAccess? {
        if (deadline < 0 || SystemClock.elapsedRealtime() < deadline) return null
        val store = OwnStore(context)
        return try {
            val role = context.getSystemService(RoleManager::class.java)
            val mode = protectionAt(store.settings().schedule, store.session(),
                role?.isRoleHeld(RoleManager.ROLE_HOME) == true, Instant.now(), ZoneId.systemDefault())
            val grant = store.access(app)
            grant?.takeIf { mode is Session && mode.key == period && it.period == period && it.grantUntil == deadline }
        } catch (_: android.database.sqlite.SQLiteException) {
            null
        } finally {
            store.close()
        }
    }

    internal fun extend(context: Context, app: String, period: String, deadline: Long): Boolean {
        val grant = expiredGrant(context, app, period, deadline) ?: return false
        val minutes = grant.durationMinutes?.takeIf { it in 1..60 } ?: return false
        val store = OwnStore(context)
        try {
            val now = Instant.now()
            val role = context.getSystemService(RoleManager::class.java)
            val session = protectionAt(store.settings().schedule, store.session(),
                role?.isRoleHeld(RoleManager.ROLE_HOME) == true, now, ZoneId.systemDefault()) as? Session ?: return false
            if (session.key != period) return false
            val elapsed = SystemClock.elapsedRealtime()
            val next = grantDeadline(session, now, elapsed, minutes)
            if (next <= elapsed || !store.extendAccess(app, period, deadline, elapsed, next)) return false
            when (schedule(context, app, period, next)) {
                ScheduleResult.FAILED -> {
                    store.replaceExpiry(app, period, next, deadline)
                    return false
                }
                ScheduleResult.INEXACT -> Toast.makeText(context, R.string.access_notification_delayed, Toast.LENGTH_LONG).show()
                ScheduleResult.EXACT -> Unit
            }
            context.getSystemService(NotificationManager::class.java).cancel(app.hashCode())
            return true
        } catch (_: android.database.sqlite.SQLiteException) {
            return false
        } finally {
            store.close()
        }
    }

    internal fun homeIntent(context: Context) = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_HOME)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    fun receive(context: Context, intent: Intent) {
        val app = intent.getStringExtra(APP) ?: return
        val period = intent.getStringExtra(PERIOD) ?: return
        val deadline = intent.getLongExtra(DEADLINE, -1)
        if (intent.action == EXTEND) {
            if (!extend(context, app, period, deadline)) {
                Toast.makeText(context, R.string.access_extend_failed, Toast.LENGTH_LONG).show()
                context.getSystemService(NotificationManager::class.java).cancel(app.hashCode())
            }
            ExpiryOverlay.dismiss(context, app, period, deadline)
            return
        }
        val grant = expiredGrant(context, app, period, deadline) ?: return
        try {
            val interactive = context.getSystemService(PowerManager::class.java).isInteractive
            val unlocked = !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
            if (interactive && unlocked && Settings.canDrawOverlays(context)) {
                ExpiryOverlay.show(context, app, period, deadline, grant.durationMinutes)
            }
            if (!notificationsEnabled(context)) return
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.access_notification_channel), NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(context, 0, homeIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification = android.app.Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.own_logo)
                .setContentTitle(context.getString(R.string.access_expired_title))
                .setContentText(context.getString(R.string.access_expired_body))
                .setContentIntent(open).setAutoCancel(true)
            grant.durationMinutes?.takeIf { it in 1..60 }?.let { minutes ->
                val intent = Intent(context, AccessExpiryReceiver::class.java).apply {
                    action = EXTEND
                    data = Uri.fromParts("own-access-extend", app, null)
                    putExtra(APP, app); putExtra(PERIOD, period); putExtra(DEADLINE, deadline)
                }
                val action = PendingIntent.getBroadcast(context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                notification.addAction(android.app.Notification.Action.Builder(null,
                    context.getString(R.string.access_extend, minutes), action).build())
            }
            notification.addAction(android.app.Notification.Action.Builder(null,
                context.getString(R.string.access_return_session), open).build())
            manager.notify(app.hashCode(), notification.build())
        } catch (_: android.database.sqlite.SQLiteException) {
            // A later launch still checks the stored deadline.
        } catch (_: SecurityException) {
            // Notification permission can be revoked while an alarm is pending.
        }
    }
}

class AccessExpiryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AccessExpiry.receive(context, intent)
}
