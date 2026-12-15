package app.own.launcher

import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.AlarmClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.Collator

class MainActivity : Activity() {
    private lateinit var setHome: Button
    private lateinit var homeStatus: TextView
    private lateinit var message: TextView
    private lateinit var emptyApps: TextView
    private lateinit var appAdapter: ArrayAdapter<LaunchableApp>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        }
        setContentView(R.layout.activity_main)

        val appList = findViewById<ListView>(R.id.apps)
        appList.setItemsCanFocus(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            appList.setOnApplyWindowInsetsListener { view, insets ->
                val safeArea = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(safeArea.left, safeArea.top, safeArea.right, safeArea.bottom)
                insets
            }
        }

        val controls = layoutInflater.inflate(R.layout.launcher_controls, appList, false)
        setHome = controls.findViewById(R.id.set_home)
        homeStatus = controls.findViewById(R.id.home_status)
        message = controls.findViewById(R.id.action_message)
        emptyApps = controls.findViewById(R.id.empty_apps)
        setHome.setOnClickListener { requestHome() }
        controls.findViewById<Button>(R.id.home_settings).setOnClickListener {
            openHomeSettings()
        }
        controls.findViewById<Button>(R.id.phone).setOnClickListener {
            openSystemActivity(Intent(Intent.ACTION_DIAL), R.string.phone_unavailable)
        }
        controls.findViewById<Button>(R.id.alarms).setOnClickListener {
            openSystemActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS), R.string.alarms_unavailable)
        }

        appAdapter = object : ArrayAdapter<LaunchableApp>(this, R.layout.launcher_app_row) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = (convertView ?: layoutInflater.inflate(
                    R.layout.launcher_app_row, parent, false
                )) as TextView
                val app = checkNotNull(getItem(position))
                row.text = app.label
                val iconSize = (32 * resources.displayMetrics.density).toInt()
                val icon = app.info.loadIcon(packageManager)
                icon.setBounds(0, 0, iconSize, iconSize)
                row.setCompoundDrawablesRelative(icon, null, null, null)
                return row
            }
        }
        appList.addHeaderView(controls, null, false)
        appList.adapter = appAdapter
        appList.setOnItemClickListener { list, _, position, _ ->
            val app = list.getItemAtPosition(position) as? LaunchableApp
            if (app != null) launchApp(app)
        }
    }

    override fun onResume() {
        super.onResume()
        updateHomeStatus()
        refreshApps()
    }

    private fun updateHomeStatus() {
        val roles = getSystemService(RoleManager::class.java)
        val available = roles?.isRoleAvailable(RoleManager.ROLE_HOME) == true
        val held = available && roles?.isRoleHeld(RoleManager.ROLE_HOME) == true
        setHome.visibility = if (available && !held) View.VISIBLE else View.GONE
        homeStatus.setText(
            when {
                held -> R.string.home_selected
                available -> R.string.home_required
                else -> R.string.home_unavailable
            }
        )
    }

    @Suppress("DEPRECATION")
    private fun requestHome() {
        hideMessage()
        val roles = getSystemService(RoleManager::class.java)
        if (roles == null || !roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
            openHomeSettings()
            return
        }
        try {
            startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 1)
        } catch (_: ActivityNotFoundException) {
            openHomeSettings()
        } catch (_: SecurityException) {
            openHomeSettings()
        }
    }

    private fun openHomeSettings() {
        hideMessage()
        if (tryStart(Intent(Settings.ACTION_HOME_SETTINGS))) return
        if (tryStart(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) return
        showMessage(R.string.home_request_unavailable)
        tryStart(Intent(Settings.ACTION_SETTINGS))
    }

    @Suppress("DEPRECATION")
    private fun refreshApps() {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val collator = Collator.getInstance(resources.configuration.locales[0])
        val apps = packageManager.queryIntentActivities(launcherIntent, 0)
            .filter { it.activityInfo.exported && it.activityInfo.packageName != packageName }
            .map { LaunchableApp(it.loadLabel(packageManager).toString(), it) }
            .sortedWith { first, second -> collator.compare(first.label, second.label) }
        appAdapter.setNotifyOnChange(false)
        appAdapter.clear()
        appAdapter.addAll(apps)
        appAdapter.notifyDataSetChanged()
        emptyApps.visibility = if (apps.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun launchApp(app: LaunchableApp) {
        hideMessage()
        val apps = getSystemService(LauncherApps::class.java)
        val info = app.info.activityInfo
        val component = ComponentName(info.packageName, info.name)
        try {
            if (apps != null) {
                apps.startMainActivity(component, Process.myUserHandle(), null, null)
                return
            }
        } catch (_: ActivityNotFoundException) {
            // The app may have been removed while the list was visible.
        } catch (_: SecurityException) {
            // The component may no longer accept launcher requests.
        }
        Toast.makeText(this, R.string.app_unavailable, Toast.LENGTH_SHORT).show()
        refreshApps()
    }

    private fun openSystemActivity(intent: Intent, failureMessage: Int) {
        hideMessage()
        if (!tryStart(intent)) showMessage(failureMessage)
    }

    private fun tryStart(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun showMessage(textId: Int) {
        message.setText(textId)
        message.visibility = View.VISIBLE
    }

    private fun hideMessage() {
        message.visibility = View.GONE
    }

    private data class LaunchableApp(val label: String, val info: ResolveInfo)
}
