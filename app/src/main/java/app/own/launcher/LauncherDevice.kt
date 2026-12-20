package app.own.launcher

import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Process
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import java.text.Collator

const val PHONE = "@phone"
private const val STRAVA = "com.strava"
private const val GCASH = "com.globe.gcash.android"

/** Only select explicitly supported, launchable packages; other banking apps are user-selected. */
fun recommendedAppKeys(
    installed: Set<String>, messages: String?, music: String?, camera: String?,
    dialer: String?, focus: Boolean
): Set<String> {
    val defaults = linkedSetOf(PHONE)
    listOfNotNull(messages, GCASH, music, camera, STRAVA.takeIf { focus })
        .filterTo(defaults) { it in installed && it != dialer }
    return defaults
}

data class LaunchableApp(val key: String, val label: String, val info: ResolveInfo? = null)

class LauncherDevice(private val activity: Activity) {
    private val manager get() = activity.packageManager
    private val roles get() = activity.getSystemService(RoleManager::class.java)
    val canRequestHome get() = roles?.isRoleAvailable(RoleManager.ROLE_HOME) == true
    val isHome get() = canRequestHome && roles?.isRoleHeld(RoleManager.ROLE_HOME) == true

    @Suppress("DEPRECATION")
    fun requestHome(): Boolean {
        val roleManager = roles ?: return false
        if (!canRequestHome) return false
        return try {
            activity.startActivityForResult(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME), 1)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun homeSettings(): Boolean =
        open(Intent(Settings.ACTION_HOME_SETTINGS)) ||
            open(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) ||
            open(Intent(Settings.ACTION_SETTINGS))

    @Suppress("DEPRECATION")
    fun activeHomeLabel(): String? = try {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        manager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.let {
            if (it.activityInfo.packageName == "android") null else it.loadLabel(manager)?.toString()
        }
    } catch (_: RuntimeException) { null }

    fun openDialer(): Boolean = open(Intent(Intent.ACTION_DIAL))

    fun openAlarms(): Boolean = open(Intent(AlarmClock.ACTION_SHOW_ALARMS))

    fun phone() = LaunchableApp(PHONE, activity.getString(R.string.phone))

    @Suppress("DEPRECATION")
    fun launchableApps(): List<LaunchableApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val collator = Collator.getInstance(activity.resources.configuration.locales[0])
        return manager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.exported && it.activityInfo.packageName != activity.packageName }
            .map { LaunchableApp(it.activityInfo.packageName, it.loadLabel(manager).toString(), it) }
            .distinctBy { it.key }
            .sortedWith { first, second -> collator.compare(first.label, second.label) }
    }

    fun dialerPackage(): String? = activity.getSystemService(TelecomManager::class.java)
        ?.defaultDialerPackage

    fun defaultApps(apps: List<LaunchableApp>, focus: Boolean): Set<String> {
        val installed = apps.map { it.key }.toSet()
        val messages = Telephony.Sms.getDefaultSmsPackage(activity)
        val music = systemApp(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC))
        val camera = systemApp(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        return recommendedAppKeys(installed, messages, music, camera, dialerPackage(), focus)
    }

    fun icon(app: LaunchableApp): Drawable? =
        app.info?.loadIcon(manager) ?: activity.getDrawable(R.drawable.ic_phone)

    fun launch(app: LaunchableApp): Boolean {
        if (app.key == PHONE || app.key == dialerPackage()) return openDialer()
        val apps = activity.getSystemService(LauncherApps::class.java) ?: return false
        val info = app.info?.activityInfo ?: return false
        val component = ComponentName(info.packageName, info.name)
        return try {
            apps.startMainActivity(component, Process.myUserHandle(), null, null)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun systemApp(intent: Intent): String? =
        manager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

    private fun open(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
