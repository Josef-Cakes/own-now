package app.own.launcher

import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** Guidance only: OWN does not read, dismiss, store or control notifications. */
class NotificationSetupActivity : Activity() {
    companion object {
        const val EXTRA_MODE = "app.own.launcher.notification.MODE"
        const val EXTRA_MORNING_APPS = "app.own.launcher.notification.MORNING_APPS"
        const val EXTRA_SESSION_APPS = "app.own.launcher.notification.SESSION_APPS"
        const val MODE_MORNING = "morning"
        const val MODE_SESSION = "session"
    }

    private val ui by lazy { OwnViews(this) }
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(getColor(R.color.background))
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(24))
        }
        scroll.addView(body, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setContentView(scroll)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                body.setPadding(ui.dp(20) + bars.left, ui.dp(24) + bars.top,
                    ui.dp(20) + bars.right, ui.dp(24) + bars.bottom)
                insets
            }
            scroll.requestApplyInsets()
        }
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    private fun draw() {
        body.removeAllViews()
        ui.title(body, getString(R.string.notification_setup_title))
        ui.gap(body, 8)
        ui.text(body, getString(R.string.notification_manual_notice))
        ui.gap(body)
        val filter = getSystemService(NotificationManager::class.java).currentInterruptionFilter
        val filterText = when (filter) {
            NotificationManager.INTERRUPTION_FILTER_ALL -> R.string.notification_filter_all
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> R.string.notification_filter_priority
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> R.string.notification_filter_alarms
            NotificationManager.INTERRUPTION_FILTER_NONE -> R.string.notification_filter_none
            else -> R.string.notification_filter_unknown
        }
        val status = ui.panel(body)
        ui.text(status, getString(filterText), bold = true)
        ui.gap(status, 6)
        ui.caption(status, getString(R.string.notification_status_limit))

        ui.gap(body)
        ui.text(body, getString(R.string.notification_instructions), 16)
        ui.gap(body)
        val mode = intent.getStringExtra(EXTRA_MODE)
        when (mode) {
            MODE_MORNING -> showApps(R.string.notification_morning_apps, EXTRA_MORNING_APPS)
            MODE_SESSION -> showApps(R.string.notification_session_apps, EXTRA_SESSION_APPS)
            else -> {
                showApps(R.string.notification_morning_apps, EXTRA_MORNING_APPS)
                ui.gap(body)
                showApps(R.string.notification_session_apps, EXTRA_SESSION_APPS)
            }
        }
        ui.gap(body)
        ui.caption(body, getString(R.string.notification_snapshot_notice))
        ui.gap(body)
        ui.button(body, getString(R.string.notification_open_settings)) { openSystemSettings() }
        ui.gap(body, 8)
        ui.button(body, getString(R.string.notification_close), ButtonStyle.LINK) { finish() }
    }

    private fun showApps(title: Int, extra: String) {
        ui.text(body, getString(title), 16, bold = true, heading = true)
        val selected = intent.getStringArrayListExtra(extra).orEmpty()
        if (selected.isEmpty()) {
            ui.caption(body, getString(R.string.notification_no_apps))
        } else {
            selected.forEach { app ->
                ui.gap(body, 6)
                ui.text(body, app, 14)
            }
        }
    }

    private fun openSystemSettings() {
        try {
            startActivity(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.notification_settings_unavailable, Toast.LENGTH_LONG).show()
            }
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.notification_settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }
}
