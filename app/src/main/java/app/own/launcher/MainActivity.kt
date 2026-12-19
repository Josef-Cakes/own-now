package app.own.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteException
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import java.util.Calendar
import java.util.UUID

private enum class Page {
    WELCOME, ONBOARD_PRIVACY, PERMISSION, DASHBOARD, SETTINGS, SCHEDULE, ESSENTIALS,
    DELAY, ALARM, PRIVACY, LAUNCHER, RESTRICTED, WAIT, SESSION_SETUP, REVIEW, SESSION, THOUGHTS, CAPTURE, DELETE
}

class MainActivity : Activity() {
    private val device by lazy { LauncherDevice(this) }
    private val dictation by lazy {
        ThoughtDictation(this) { field -> page == Page.THOUGHTS && captureField === field }
    }
    private val store by lazy { OwnStore(this) }
    private val ui by lazy { OwnViews(this) }
    private val screens by lazy { OwnScreens(this, ui) }
    private val handler = Handler(Looper.getMainLooper())
    private val timer = Runnable { refreshVisible() }
    private val backCallback by lazy { OnBackInvokedCallback { goBack() } }
    private val bootToken by lazy {
        val bootCount = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
        if (bootCount >= 0) "boot:$bootCount" else "process:${UUID.randomUUID()}"
    }
    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshVisible()
    }
    private val locale get() = resources.configuration.locales[0]
    private val zone get() = ZoneId.systemDefault()

    private lateinit var content: FrameLayout
    private var page = Page.WELCOME
    private var captureOrigin = Page.THOUGHTS
    private var requestedApp: String? = null
    private var deleteId: Long? = null
    private var draft = ""
    private var draftSelectionStart = -1
    private var draftSelectionEnd = -1
    private var captureField: EditText? = null
    private var focusThoughtOnRender = false
    private var scheduleStart = 300
    private var scheduleEnd = 540
    private var scheduleDays = ALL_DAYS
    private var selection: MutableSet<String>? = null
    private var delayDraft: Int? = null
    private var timedSession = false
    private var durationDraft = ""
    private var beforeOnboarding = false
    private var welcomeMotionShown = false

    private var settings = OwnSettings()
    private var session: Session? = null
    private var storageReady = false
    private var roleHeld: Boolean? = null
    private var evaluatedModeKey: String? = null
    private var apps: List<LaunchableApp> = emptyList()
    private var morningDefaults: Set<String> = setOf(PHONE)
    private var focusDefaults: Set<String> = setOf(PHONE)
    private var dialer: String? = null
    private var resumed = false
    private var rendered = false
    private var backRegistered = false
    private var waitPaint: ((Long, Boolean) -> Unit)? = null
    private var lastModeKey: String? = null
    private var mountedLauncher: GridView? = null
    private var refreshMountedLauncher: ((Protection?) -> Unit)? = null
    private val launcherDebug by lazy { applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 }
    private var launcherAnchorKey: String? = null
    private var launcherAnchorPosition = 0
    private var launcherAnchorTop = 0
    private var offeredRetiredAlarm = false
    private var endSessionDialog: AlertDialog? = null
    private var confirmingSessionKey: String? = null
    private var thoughtDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        }
        setContentView(R.layout.activity_main)
        content = findViewById(R.id.content)
        val logo = getDrawable(R.drawable.own_logo)
        logo?.setBounds(0, 0, ui.dp(34), ui.dp(34))
        findViewById<TextView>(R.id.brand).setCompoundDrawablesRelative(logo, null, null, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            findViewById<View>(R.id.root).setOnApplyWindowInsetsListener { root, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                val gestureBottom = insets.getInsets(WindowInsets.Type.systemGestures()).bottom
                root.setPadding(ui.dp(20) + bars.left, bars.top, ui.dp(20) + bars.right,
                    maxOf(bars.bottom, gestureBottom))
                insets
            }
        }
        reloadStorage()
        restorePage(savedInstanceState)
        if (savedInstanceState == null && intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_HOME) && settings.onboarded) page = momentPage()
        dictation.restoreState(savedInstanceState)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(clockReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(clockReceiver, filter)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        reloadStorage()
        reloadApps()
        initializeMissingSelections()
        if (!rendered || page in dynamicPages || page == Page.SETTINGS) render() else scheduleRefresh()
        dictation.resumePending()
        showRetiredAlarmNotice()
    }

    private fun showRetiredAlarmNotice() {
        if (offeredRetiredAlarm) return
        val notice = RetiredAlarmMigration.pendingNotice(this) ?: return
        offeredRetiredAlarm = true
        val oldTime = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, notice.hour)
            set(Calendar.MINUTE, notice.minute)
        }.time
        val formatted = DateFormat.getTimeFormat(this).format(oldTime)
        AlertDialog.Builder(this)
            .setTitle(R.string.retired_alarm_title)
            .setMessage(getString(R.string.retired_alarm_message, formatted))
            .setPositiveButton(R.string.retired_alarm_open) { _, _ ->
                if (device.openAlarms()) RetiredAlarmMigration.acknowledge(this)
                else {
                    offeredRetiredAlarm = false
                    notify(R.string.alarms_unavailable)
                }
            }
            .setNegativeButton(R.string.retired_alarm_later) { _, _ -> offeredRetiredAlarm = false }
            .setCancelable(false)
            .show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && resumed) dictation.resumePending()
        if (hasFocus && resumed && storageReady && roleHeld != device.isHome &&
            (page in dynamicPages || page == Page.SETTINGS)
        ) render()
    }

    override fun onPause() {
        dictation.onPause()
        resumed = false
        handler.removeCallbacks(timer)
        super.onPause()
    }

    override fun onStop() {
        unregisterReceiver(clockReceiver)
        super.onStop()
    }

    override fun onDestroy() {
        thoughtDialog?.dismiss()
        endSessionDialog?.dismiss()
        dictation.detach()
        store.close()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            if (settings.onboarded) go(momentPage())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", page.name)
        outState.putString("origin", captureOrigin.name)
        outState.putString("draft", captureField?.text?.toString() ?: draft)
        outState.putInt("draftSelectionStart", captureField?.selectionStart ?: draftSelectionStart)
        outState.putInt("draftSelectionEnd", captureField?.selectionEnd ?: draftSelectionEnd)
        outState.putString("app", requestedApp)
        outState.putLong("delete", deleteId ?: -1)
        selection?.let { outState.putStringArrayList("selection", ArrayList(it)) }
        outState.putInt("scheduleStart", scheduleStart)
        outState.putInt("scheduleEnd", scheduleEnd)
        outState.putInt("scheduleDays", scheduleDays)
        outState.putInt("delay", delayDraft ?: -1)
        outState.putBoolean("timedSession", timedSession)
        outState.putString("durationDraft", durationDraft)
        outState.putBoolean("onboard", beforeOnboarding)
        outState.putBoolean("welcomeMotionShown", welcomeMotionShown)
        dictation.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    // API 33+ uses the OnBackInvokedDispatcher registered for pages with a back target.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Used with the Android Back button on API 29–32")
    override fun onBackPressed() {
        if (page == Page.SESSION) return
        if (backTarget() == null) super.onBackPressed() else goBack()
    }

    private fun restorePage(state: Bundle?) {
        page = state?.getString("page")?.let(Page::valueOf)
            ?: if (settings.onboarded) Page.DASHBOARD else Page.WELCOME
        captureOrigin = state?.getString("origin")?.let(Page::valueOf) ?: Page.THOUGHTS
        draft = state?.getString("draft").orEmpty()
        draftSelectionStart = state?.getInt("draftSelectionStart", -1) ?: -1
        draftSelectionEnd = state?.getInt("draftSelectionEnd", -1) ?: -1
        requestedApp = state?.getString("app")
        deleteId = state?.getLong("delete", -1)?.takeIf { it >= 0 }
        selection = state?.getStringArrayList("selection")?.toMutableSet()
        delayDraft = state?.getInt("delay", -1)?.takeIf { it >= 0 }
        timedSession = state?.getBoolean("timedSession") ?: false
        durationDraft = state?.getString("durationDraft").orEmpty()
        beforeOnboarding = state?.getBoolean("onboard") ?: false
        welcomeMotionShown = state?.getBoolean("welcomeMotionShown") ?: false
        if (page == Page.SCHEDULE && state != null) {
            scheduleStart = state.getInt("scheduleStart")
            scheduleEnd = state.getInt("scheduleEnd")
            scheduleDays = state.getInt("scheduleDays")
        }
    }

    private fun reloadStorage() {
        try {
            store.ensureBoot(bootToken)
            settings = store.settings()
            session = store.session()
            storageReady = true
        } catch (_: SQLiteException) {
            storageReady = false
            session = null
        }
    }

    private fun reloadApps() {
        apps = device.launchableApps()
    }

    private fun initializeMissingSelections() {
        if (!storageReady || !settings.onboarded ||
            (settings.morningApps != null && settings.sessionApps != null)) return
        try {
            settings = store.initializeAppSelections(device.defaultApps(apps, false), device.defaultApps(apps, true))
        } catch (_: SQLiteException) {
            storageReady = false
            notify(R.string.write_failed)
        }
    }

    private fun mode(now: Instant = Instant.now()): Protection? {
        val hasRole = device.isHome
        if (!storageReady) return null
        val active = protectionAt(settings.schedule, session, hasRole, now, zone)
        try {
            if (session != null && active !is Session) {
                session = null
                store.endSession()
                SessionTimer.cancel(this)
            }
            val previous = evaluatedModeKey
            if ((!hasRole && roleHeld != false) || (previous != null && previous != active?.key)) {
                store.clearGrantsForPreviousPeriods(active?.key)
                localAccess.entries.removeAll { it.value.period != active?.key }
            }
            evaluatedModeKey = active?.key
        } catch (_: SQLiteException) {
            storageReady = false
            return null
        }
        roleHeld = hasRole
        return active
    }

    private fun momentPage() = if (mode() is Session) Page.SESSION else Page.DASHBOARD

    private fun go(next: Page) {
        if (page == Page.LAUNCHER && next != Page.LAUNCHER) {
            mountedLauncher?.let { grid ->
                val position = grid.firstVisiblePosition.coerceAtLeast(0)
                launcherAnchorPosition = position
                launcherAnchorKey = (grid.adapter?.getItem(position) as? LaunchableApp)?.key
                launcherAnchorTop = grid.getChildAt(0)?.top ?: 0
            }
        } else if (next == Page.LAUNCHER && page !in setOf(Page.RESTRICTED, Page.WAIT)) {
            launcherAnchorKey = null
            launcherAnchorPosition = 0
            launcherAnchorTop = 0
        }
        thoughtDialog?.dismiss()
        dictation.detach()
        captureField?.let {
            draft = it.text.toString()
            draftSelectionStart = it.selectionStart
            draftSelectionEnd = it.selectionEnd
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0)
        }
        captureField = null
        page = next
        render()
    }

    private fun goBack() {
        backTarget()?.let(::go)
    }

    private fun backTarget(): Page? = when (page) {
        Page.WELCOME, Page.DASHBOARD -> null
        Page.ONBOARD_PRIVACY -> Page.WELCOME
        Page.PERMISSION -> if (beforeOnboarding) Page.ONBOARD_PRIVACY else Page.SETTINGS
        Page.SCHEDULE, Page.ESSENTIALS, Page.DELAY, Page.ALARM, Page.PRIVACY -> Page.SETTINGS
        Page.RESTRICTED -> Page.LAUNCHER
        Page.WAIT -> Page.RESTRICTED
        Page.CAPTURE -> captureOrigin
        Page.DELETE -> Page.THOUGHTS
        Page.SESSION -> null
        Page.REVIEW -> Page.SESSION_SETUP
        else -> momentPage()
    }

    private fun render() {
        rendered = true
        waitPaint = null
        val current = mode()
        if (endSessionDialog != null && current?.key != confirmingSessionKey) {
            endSessionDialog?.dismiss()
        }
        if (current !is Session && (page == Page.SESSION ||
            (lastModeKey?.startsWith("session:") == true && page == Page.LAUNCHER))) page = Page.DASHBOARD
        if (page in setOf(Page.SESSION_SETUP, Page.REVIEW) && current is MorningWindow) page = Page.DASHBOARD
        if (page in setOf(Page.WAIT, Page.RESTRICTED) && current == null) page = Page.LAUNCHER
        if (page == Page.WAIT && current != null &&
            requestedApp?.let { accessOf(it)?.waitingUntil(current) } == null
        ) page = Page.RESTRICTED
        lastModeKey = current?.key

        val back = findViewById<Button>(R.id.back)
        val gear = findViewById<ImageButton>(R.id.settings)
        val hasBack = page !in setOf(Page.WELCOME, Page.DASHBOARD, Page.SESSION)
        back.visibility = if (hasBack && page != Page.RESTRICTED) View.VISIBLE else View.GONE
        back.background = ui.ripple(android.graphics.Color.TRANSPARENT, 14)
        back.setOnClickListener { goBack() }
        gear.visibility = if (page == Page.DASHBOARD || page == Page.SESSION) View.VISIBLE else View.GONE
        val isWelcome = page == Page.WELCOME
        findViewById<View>(R.id.root).setBackgroundColor(
            getColor(if (isWelcome) R.color.welcome_background else R.color.background)
        )
        val brand = findViewById<TextView>(R.id.brand)
        val brandIcon = if (page == Page.SESSION) null else getDrawable(R.drawable.own_logo)?.apply {
            val size = ui.dp(if (isWelcome) 32 else 34)
            setBounds(0, 0, size, size)
        }
        brand.setCompoundDrawablesRelative(brandIcon, null, null, null)
        brand.textSize = when (page) {
            Page.WELCOME -> 15f
            Page.SESSION -> 18f
            else -> 24f
        }
        gear.setOnClickListener {
            if (page == Page.SESSION) sessionMenu(gear) else go(Page.SETTINGS)
        }
        val interceptBack = hasBack || page == Page.SESSION
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backRegistered != interceptBack) {
            if (interceptBack) {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback
                )
            } else {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
            }
            backRegistered = interceptBack
        }

        if (page == Page.LAUNCHER && mountedLauncher?.isAttachedToWindow == true) {
            if (launcherDebug) android.util.Log.d("OWNGrid", "refresh: reusing mounted grid")
            refreshMountedLauncher?.invoke(current)
            renderDashboardAction(current)
            scheduleRefresh()
            return
        }
        mountedLauncher = null
        refreshMountedLauncher = null
        content.removeAllViews()
        if (page in setOf(Page.LAUNCHER, Page.ESSENTIALS, Page.REVIEW)) {
            renderGrid(current)
        } else {
            val screen = layoutInflater.inflate(R.layout.screen_body, content, false)
            content.addView(screen)
            val body = screen.findViewById<LinearLayout>(R.id.body)
            body.isFocusableInTouchMode = true
            body.requestFocus()
            renderPage(body, current)
        }
        renderDashboardAction(current)
        scheduleRefresh()
    }

    private fun renderDashboardAction(current: Protection?) {
        val area = findViewById<LinearLayout>(R.id.dashboard_action)
        area.removeAllViews()
        val canStart = current == null && device.isHome && storageReady
        val show = page == Page.DASHBOARD && (canStart || current is Session)
        area.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        val action = if (current is Session) R.string.return_to_session else R.string.start_session
        ui.button(area, getString(action), ButtonStyle.SECONDARY) {
            when (mode()) {
                is Session -> go(Page.SESSION)
                null -> if (device.isHome && storageReady) {
                    selection = savedApps(true).toMutableSet()
                    timedSession = false
                    durationDraft = ""
                    go(Page.SESSION_SETUP)
                } else render()
                else -> render()
            }
        }
    }

    private fun refreshVisible() {
        if (!resumed) return
        val current = mode()
        val sameMode = current?.key == lastModeKey
        if (page == Page.WAIT && sameMode && waitPaint != null) {
            paintWait(current)
            scheduleRefresh()
        } else if (page in dynamicPages) {
            render()
        } else {
            scheduleRefresh()
        }
    }

    private fun scheduleRefresh() {
        handler.removeCallbacks(timer)
        if (!resumed || page !in dynamicPages) return
        val now = Instant.now()
        val current = mode(now)
        val elapsed = SystemClock.elapsedRealtime()
        val wallBoundary = (current as? MorningWindow)?.end
            ?: settings.schedule.nextStart(now, zone)
        val boundaryDelay = wallBoundary?.toEpochMilli()?.minus(now.toEpochMilli()) ?: Long.MAX_VALUE
        val wait = if (page == Page.WAIT && current != null) {
            requestedApp?.let { accessOf(it)?.waitingUntil(current) }
        } else null
        val waitDelay = if (wait != null && wait > elapsed) {
            val remainder = (wait - elapsed) % 1_000
            if (remainder == 0L) 1_000L else remainder
        } else Long.MAX_VALUE
        val grantDelay = if (page == Page.LAUNCHER && current != null) nextGrantExpiry(current, elapsed)
            else Long.MAX_VALUE
        val sessionDelay = (current as? Session)?.expiresAt?.toEpochMilli()?.minus(now.toEpochMilli()) ?: Long.MAX_VALUE
        val next = minOf(boundaryDelay, waitDelay, grantDelay, sessionDelay)
        if (next != Long.MAX_VALUE) handler.postDelayed(timer, next.coerceAtLeast(1L))
    }

    private fun nextGrantExpiry(current: Protection, elapsed: Long): Long {
        return visibleGrants.values.asSequence()
            .filter { it.permits(current, elapsed) }
            .mapNotNull { it.grantUntil?.minus(elapsed) }
            .minOrNull() ?: Long.MAX_VALUE
    }

    private fun renderPage(body: LinearLayout, active: Protection?) {
        when (page) {
            Page.WELCOME -> {
                screens.welcome(body, playMotion = !welcomeMotionShown) {
                    beforeOnboarding = true
                    go(Page.ONBOARD_PRIVACY)
                }
                welcomeMotionShown = true
            }
            Page.ONBOARD_PRIVACY -> screens.onboardPrivacy(body) { go(Page.PERMISSION) }
            Page.PERMISSION -> screens.permission(body, device.canRequestHome,
                onRequest = {
                    finishOnboarding()
                    if (!device.isHome && !device.requestHome() && !device.homeSettings()) {
                        notify(R.string.home_unavailable)
                    }
                },
                onSkip = { finishOnboarding() }
            )
            Page.DASHBOARD -> dashboard(body, active)
            Page.SETTINGS -> renderSettings(body)
            Page.SCHEDULE -> renderSchedule(body)
            Page.DELAY -> renderDelay(body)
            Page.ALARM -> ui.button(body, getString(R.string.alarm), ButtonStyle.SECONDARY) {
                if (!device.openAlarms()) notify(R.string.alarms_unavailable)
            }
            Page.PRIVACY -> screens.privacy(body)
            Page.SESSION -> sessionScreen(body)
            Page.SESSION_SETUP -> sessionSetup(body)
            Page.RESTRICTED -> restricted(body, active)
            Page.WAIT -> waitScreen(body, active)
            Page.THOUGHTS -> thoughts(body)
            Page.CAPTURE -> capture(body)
            Page.DELETE -> delete(body)
            Page.LAUNCHER, Page.ESSENTIALS, Page.REVIEW -> error("Grid pages use their own layout")
        }
    }

    private fun finishOnboarding() {
        if (!settings.onboarded) {
            val next = initializeMissingAppSelections(
                settings, device.defaultApps(apps, false), device.defaultApps(apps, true)
            ).copy(onboarded = true)
            if (!saveSettings(next)) return
        }
        go(momentPage())
    }

    private fun dashboard(body: LinearLayout, active: Protection?) {
        val now = Instant.now().atZone(zone)
        val date = now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", locale)).uppercase(locale)
        screens.dashboard(
            body, date, now.hour < 12, status(active), visibleShortcuts(false),
            onThoughts = { openThoughts() },
            onHome = { go(Page.LAUNCHER) }
        )
    }

    private fun status(active: Protection?): String = when {
        !storageReady -> getString(R.string.storage_unavailable)
        active is MorningWindow -> getString(R.string.active_until, formatTime(active.end))
        !device.canRequestHome -> getString(R.string.home_no_role)
        !device.isHome -> getString(R.string.home_required)
        !settings.schedule.enabled -> getString(R.string.paused)
        else -> getString(R.string.scheduled, scheduleText())
    }

    private fun scheduleText() = getString(
        R.string.schedule_times,
        formatMinute(settings.schedule.startMinute),
        formatMinute(settings.schedule.endMinute)
    )

    private fun savedApps(focus: Boolean): Set<String> {
        val saved = if (focus) settings.sessionApps else settings.morningApps
        return (saved ?: device.defaultApps(apps, focus)) + PHONE
    }

    private fun visibleShortcuts(focus: Boolean): List<Tile> {
        val selected = savedApps(focus)
        return orderedApps(focus).filter { it.key in selected }.map { entry ->
            appTile(entry, click = { openApp(entry.key) })
        }
    }

    private fun orderedApps(focus: Boolean): List<LaunchableApp> {
        val preferred = device.defaultApps(apps, focus).toList()
        val dialer = device.dialerPackage()
        return listOf(device.phone()) + apps.filter { it.key != dialer }
            .sortedBy { preferred.indexOf(it.key).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE }
    }

    private fun appTile(
        app: LaunchableApp,
        selected: Boolean? = null,
        detail: String? = null,
        click: (() -> Unit)? = null
    ) = Tile(app.label, { device.icon(app) }, selected, detail, click)

    private fun lookup(key: String): LaunchableApp? =
        if (key == PHONE) device.phone() else apps.find { it.key == key }

    private fun openApp(key: String) {
        val app = lookup(key)
        if (app == null) {
            notify(R.string.app_unavailable)
            return
        }
        val active = mode()
        if (key == PHONE || key == device.dialerPackage() || active == null ||
            key in savedApps(active is Session) ||
            accessOf(key)?.permits(active, SystemClock.elapsedRealtime()) == true
        ) {
            launch(app)
        } else {
            requestedApp = key
            go(Page.RESTRICTED)
        }
    }

    private fun launch(app: LaunchableApp) {
        if (!device.launch(app)) {
            notify(if (app.key == PHONE) R.string.phone_unavailable else R.string.app_unavailable)
            reloadApps()
            if (page == Page.LAUNCHER) render()
        }
    }

    private val visibleGrants = mutableMapOf<String, AppAccess>()
    private val localAccess = mutableMapOf<String, AppAccess>()

    private fun accessOf(key: String): AppAccess? {
        if (!storageReady) return null
        localAccess[key]?.let { return it }
        return try {
            store.access(key)
        } catch (_: SQLiteException) {
            null
        }
    }

    private fun writeAccess(key: String, access: AppAccess) {
        try {
            store.saveAccess(key, access)
            localAccess.remove(key)
        } catch (_: SQLiteException) {
            localAccess[key] = access
            notify(R.string.write_failed)
        }
    }

    private fun restricted(body: LinearLayout, active: Protection?) {
        val app = requestedApp?.let(::lookup)
        if (app == null || active == null) {
            screens.error(body, getString(R.string.app_unavailable))
            return
        }
        screens.restricted(
            body, app.label, if (active is Session) null else getString(R.string.protection),
            onReturn = { go(momentPage()) },
            onAccess = { requestAccess(app.key) }
        )
    }

    private fun requestAccess(key: String) {
        val active = mode()
        val app = lookup(key)
        if (active == null || app == null) {
            openApp(key)
            return
        }
        val elapsed = SystemClock.elapsedRealtime()
        val access = accessOf(key)
        if (access?.permits(active, elapsed) == true) {
            launch(app)
            return
        }
        if (access?.waitingUntil(active) == null) {
            writeAccess(key, AppAccess(active.key, readyAt = elapsed + settings.delay * MINUTE_MS))
        }
        go(Page.WAIT)
    }

    private fun waitScreen(body: LinearLayout, active: Protection?) {
        waitPaint = screens.waitScreen(
            body, onAllow = { grantRequested(false) },
            onReturn = { go(momentPage()) }, onUrgent = { grantRequested(true) }
        )
        paintWait(active)
    }

    private fun paintWait(active: Protection?) {
        val elapsed = SystemClock.elapsedRealtime()
        val readyAt = if (active != null) requestedApp?.let { accessOf(it)?.waitingUntil(active) }
            else null
        val remaining = readyAt?.minus(elapsed)?.coerceAtLeast(0L) ?: 0
        waitPaint?.invoke(remaining, active == null || readyAt != null && remaining == 0L)
    }

    private fun grantRequested(urgent: Boolean) {
        val key = requestedApp ?: return
        val app = lookup(key)
        if (app == null) {
            notify(R.string.app_unavailable)
            go(Page.LAUNCHER)
            return
        }
        val now = Instant.now()
        val active = mode(now)
        val elapsed = SystemClock.elapsedRealtime()
        if (active != null) {
            val access = accessOf(key) ?: AppAccess(active.key)
            if (!access.canGrant(active, elapsed, urgent)) return
            writeAccess(key, AppAccess(active.key, grantUntil = grantDeadline(active, now, elapsed)))
        }
        go(Page.LAUNCHER)
        launch(app)
    }

    private fun renderGrid(active: Protection?) {
        val layout = layoutInflater.inflate(R.layout.launcher_grid, content, false) as LinearLayout
        content.addView(layout)
        val launcher = page == Page.LAUNCHER
        val focus = page == Page.REVIEW
        layout.findViewById<TextView>(R.id.grid_title).setText(
            when {
                launcher -> R.string.home_screen
                focus -> R.string.review_title
                else -> R.string.essentials_title
            }
        )
        if (!launcher) {
            layout.findViewById<TextView>(R.id.grid_subtitle).apply {
                setText(if (focus) R.string.review_copy else R.string.essential_pick)
                visibility = View.VISIBLE
            }
        }
        val grid = layout.findViewById<GridView>(R.id.apps)
        grid.numColumns = ui.columns
        val entries = (if (launcher) orderedApps(false).sortedWith(
            compareBy<LaunchableApp> { it.key != PHONE }.thenBy {
                it.label.lowercase(locale)
            }
        ) else orderedApps(focus)).toMutableList()
        val selected = if (launcher) mutableSetOf<String>()
            else selection ?: savedApps(focus).toMutableSet().also { selection = it }
        var activeState = active
        var allowed = if (launcher && active != null) savedApps(active is Session) else emptySet()
        visibleGrants.clear()
        if (launcher && active != null) {
            try {
                visibleGrants.putAll(store.grants(active.key))
            } catch (_: SQLiteException) {
                // A grant that cannot be read does not authorize a launch.
            }
            visibleGrants.putAll(localAccess)
        }
        val adapter = object : BaseAdapter() {
            override fun getCount() = entries.size
            override fun getItem(position: Int) = entries[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val bindStart = if (launcher && launcherDebug) SystemClock.uptimeMillis() else 0L
                val entry = getItem(position)
                val view = convertView as? TextView ?: layoutInflater.inflate(
                    R.layout.app_tile, parent, false
                ) as TextView
                val detail = when {
                    !launcher && entry.key == PHONE -> getString(R.string.always_available)
                    launcher && activeState != null && entry.key !in allowed &&
                        visibleGrants[entry.key]?.permits(activeState!!, SystemClock.elapsedRealtime()) != true ->
                            getString(R.string.locked)
                    else -> null
                }
                ui.bindTile(view, appTile(entry, selected = if (launcher) null else entry.key in selected,
                    detail = detail))
                if (launcher && launcherDebug) {
                    val elapsed = SystemClock.uptimeMillis() - bindStart
                    if (elapsed >= 8) android.util.Log.d("OWNGrid", "slow bind ms=$elapsed key=${entry.key}")
                }
                return view
            }

            override fun isEnabled(position: Int) = launcher || entries[position].key != PHONE
        }
        grid.adapter = adapter
        if (launcher) {
            mountedLauncher = grid
            if (launcherAnchorKey != null) {
                val position = restoreLauncherAnchor(entries.map { it.key }, launcherAnchorKey, launcherAnchorPosition)
                val top = launcherAnchorTop
                grid.post { grid.setSelectionFromTop(position, top) }
            }
            if (launcherDebug) {
                android.util.Log.d("OWNGrid", "attached entries=${entries.size}")
                grid.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
                    override fun onScrollStateChanged(view: android.widget.AbsListView, state: Int) {
                        val position = view.firstVisiblePosition
                        val key = entries.getOrNull(position)?.key ?: "none"
                        val top = view.getChildAt(0)?.top ?: 0
                        android.util.Log.d("OWNGrid", "scroll state=$state key=$key top=$top")
                    }
                    override fun onScroll(view: android.widget.AbsListView, first: Int, visible: Int, total: Int) = Unit
                })
            }
            var appSignature = apps.map { Triple(it.key, it.label, it.info?.activityInfo?.name) }
            var locked = launcherLockedKeys(entries, activeState, allowed)
            refreshMountedLauncher = { newActive ->
                val signature = apps.map { Triple(it.key, it.label, it.info?.activityInfo?.name) }
                val changedEntries = signature != appSignature
                val anchorPosition = grid.firstVisiblePosition.coerceAtLeast(0)
                val anchorKey = entries.getOrNull(anchorPosition)?.key
                val anchorTop = grid.getChildAt(0)?.top ?: 0
                if (changedEntries) {
                    val updated = orderedApps(false).sortedWith(compareBy<LaunchableApp> { it.key != PHONE }
                        .thenBy { it.label.lowercase(locale) })
                    entries.clear()
                    entries.addAll(updated)
                    appSignature = signature
                }
                activeState = newActive
                allowed = if (newActive != null) savedApps(newActive is Session) else emptySet()
                visibleGrants.clear()
                if (newActive != null) {
                    try { visibleGrants.putAll(store.grants(newActive.key)) } catch (_: SQLiteException) { }
                    visibleGrants.putAll(localAccess)
                }
                val nextLocked = launcherLockedKeys(entries, newActive, allowed)
                if (changedEntries) {
                    adapter.notifyDataSetChanged()
                    val position = restoreLauncherAnchor(entries.map { it.key }, anchorKey, anchorPosition)
                    grid.post { grid.setSelectionFromTop(position, anchorTop) }
                } else if (locked != nextLocked) {
                    val changedKeys = (locked - nextLocked) + (nextLocked - locked)
                    for (index in 0 until grid.childCount) {
                        val position = grid.firstVisiblePosition + index
                        if (entries.getOrNull(position)?.key in changedKeys) {
                            adapter.getView(position, grid.getChildAt(index), grid)
                        }
                    }
                }
                locked = nextLocked
            }
        }
        grid.setOnItemClickListener { _, _, position, _ ->
            val key = entries[position].key
            if (launcher) {
                openApp(key)
            } else if (key != PHONE) {
                if (!selected.remove(key)) selected.add(key)
                adapter.notifyDataSetChanged()
            }
        }
        if (!launcher) {
            val footer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, ui.dp(12))
            }
            layout.addView(footer)
            ui.caption(footer, getString(R.string.protected_apps))
            ui.gap(footer, 10)
            ui.button(footer, getString(if (focus) R.string.start_session_action else R.string.selection_complete)) {
                if (focus) startSession(selected.toSet())
                else if (saveSettings(settings.copy(morningApps = selected.toSet()))) {
                    selection = null
                    go(Page.SETTINGS)
                }
            }
        }
    }

    private fun launcherLockedKeys(entries: List<LaunchableApp>, active: Protection?, allowed: Set<String>): Set<String> {
        if (active == null) return emptySet()
        val elapsed = SystemClock.elapsedRealtime()
        return entries.asSequence().map { it.key }.filter { key ->
            key !in allowed && visibleGrants[key]?.permits(active, elapsed) != true
        }.toSet()
    }

    private fun renderSettings(body: LinearLayout) {
        ui.title(body, getString(R.string.settings))
        ui.caption(body, getString(R.string.configure))
        ui.gap(body)
        val panel = ui.panel(body)
        val toggle = Switch(this).apply {
            text = getString(R.string.protection)
            setTextColor(ui.color(R.color.ink))
            textSize = 16f
            minHeight = ui.dp(48)
            isChecked = settings.schedule.enabled
        }
        panel.addView(toggle, LinearLayout.LayoutParams(-1, -2))
        ui.caption(panel, getString(R.string.automatic))
        toggle.setOnCheckedChangeListener { _, enabled ->
            if (settings.schedule.enabled != enabled &&
                !saveSettings(settings.copy(schedule = settings.schedule.copy(enabled = enabled)))) {
                toggle.isChecked = settings.schedule.enabled
            }
        }
        ui.gap(body)
        screens.setting(body, R.drawable.ic_clock, R.string.schedule_row, scheduleText()) {
            scheduleStart = settings.schedule.startMinute
            scheduleEnd = settings.schedule.endMinute
            scheduleDays = settings.schedule.days
            go(Page.SCHEDULE)
        }
        ui.button(body, getString(R.string.alarm), ButtonStyle.SECONDARY) {
            if (!device.openAlarms()) notify(R.string.alarms_unavailable)
        }
        ui.gap(body, 8)
        screens.setting(body, R.drawable.ic_shield, R.string.notification_setup_title,
            getString(R.string.notification_settings_summary)) {
            fun labels(focus: Boolean): ArrayList<String> {
                val selected = savedApps(focus)
                return ArrayList(apps.filter { it.key in selected }.map { "${it.label} (${it.key})" })
            }
            val modeName = when (mode()) {
                is MorningWindow -> NotificationSetupActivity.MODE_MORNING
                is Session -> NotificationSetupActivity.MODE_SESSION
                else -> null
            }
            startActivity(Intent(this, NotificationSetupActivity::class.java).apply {
                putExtra(NotificationSetupActivity.EXTRA_MODE, modeName)
                putStringArrayListExtra(NotificationSetupActivity.EXTRA_MORNING_APPS, labels(false))
                putStringArrayListExtra(NotificationSetupActivity.EXTRA_SESSION_APPS, labels(true))
            })
        }
        val morningApps = savedApps(false)
        screens.setting(body, R.drawable.ic_grid, R.string.essential_apps,
            getString(R.string.selected_count, orderedApps(false).count { it.key in morningApps })) {
            selection = savedApps(false).toMutableSet()
            go(Page.ESSENTIALS)
        }
        screens.setting(body, R.drawable.ic_lock, R.string.delay_row,
            getString(R.string.minutes, settings.delay)) {
            delayDraft = settings.delay
            go(Page.DELAY)
        }
        if (!device.isHome) {
            ui.button(body, getString(R.string.set_home), ButtonStyle.SECONDARY) {
                beforeOnboarding = false
                go(Page.PERMISSION)
            }
            ui.gap(body, 8)
        }
        ui.button(body, getString(R.string.home_settings), ButtonStyle.LINK) {
            if (!device.homeSettings()) notify(R.string.home_unavailable)
        }
        ui.flex(body)
        ui.text(body, getString(R.string.app_name), 16, bold = true, center = true)
        ui.text(body, getString(R.string.tagline), 15, center = true)
        ui.text(body, getString(R.string.privacy_footer), 13, center = true, colorRes = R.color.muted)
        ui.button(body, getString(R.string.privacy), ButtonStyle.LINK) { go(Page.PRIVACY) }
    }

    private fun renderSchedule(body: LinearLayout) {
        ui.title(body, getString(R.string.schedule_title))
        ui.caption(body, getString(R.string.schedule_copy))
        ui.gap(body)
        val panel = ui.panel(body)
        addTimePicker(panel, R.string.starts_at, scheduleStart) { scheduleStart = it }
        ui.gap(panel, 4)
        addTimePicker(panel, R.string.ends_at, scheduleEnd) { scheduleEnd = it }
        ui.gap(body)
        ui.text(body, getString(R.string.repeat_on), bold = true)
        ui.gap(body, 8)
        val perRow = if (resources.configuration.fontScale >= 1.3f ||
            resources.configuration.screenWidthDp < 390) 4 else 7
        DayOfWeek.values().toList().chunked(perRow).forEach { days ->
            val row = LinearLayout(this)
            body.addView(row, LinearLayout.LayoutParams(-1, -2))
            days.forEach { day ->
                val mask = 1 shl (day.value - 1)
                val name = day.getDisplayName(TextStyle.SHORT, locale)
                val chip = ui.newButton(name, ButtonStyle.LINK) {}
                updateDay(chip, day, scheduleDays and mask != 0)
                chip.setOnClickListener {
                    scheduleDays = scheduleDays xor mask
                    updateDay(chip, day, scheduleDays and mask != 0)
                }
                row.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginEnd = ui.dp(if (perRow == 7) 2 else 4)
                    bottomMargin = ui.dp(4)
                })
            }
        }
        ui.gap(body)
        val error = screens.error(body, "")
        ui.button(body, getString(R.string.save_schedule)) {
            if (!Schedule.valid(scheduleStart, scheduleEnd, scheduleDays)) {
                error.setText(R.string.schedule_invalid)
            } else {
                val schedule = Schedule(settings.schedule.enabled, scheduleStart, scheduleEnd, scheduleDays)
                if (saveSettings(settings.copy(schedule = schedule))) go(Page.SETTINGS)
                else error.setText(R.string.write_failed)
            }
        }
    }

    private fun updateDay(chip: Button, day: DayOfWeek, selected: Boolean) {
        chip.isSelected = selected
        chip.contentDescription = getString(
            R.string.date_and_time, day.getDisplayName(TextStyle.FULL, locale),
            getString(if (selected) R.string.selected else R.string.not_selected)
        )
        chip.setTextColor(if (selected) android.graphics.Color.WHITE else ui.color(R.color.ink))
        chip.background = ui.ripple(ui.color(if (selected) R.color.green else R.color.tile), 10)
    }

    private fun addTimePicker(body: LinearLayout, label: Int, initial: Int, update: (Int) -> Unit) {
        var minute = initial
        fun summary() = getString(R.string.time_field, getString(label), formatMinute(minute))
        val button = ui.newButton(summary(), ButtonStyle.SECONDARY) {}
        button.setOnClickListener {
            TimePickerDialog(this, { _, hour, min ->
                minute = hour * 60 + min
                update(minute)
                button.text = summary()
            }, minute / 60, minute % 60, DateFormat.is24HourFormat(this)).show()
        }
        body.addView(button, LinearLayout.LayoutParams(-1, -2))
    }

    private fun renderDelay(body: LinearLayout) {
        ui.title(body, getString(R.string.delay_title))
        ui.caption(body, getString(R.string.waiting_period))
        ui.gap(body)
        val options = listOf(5, 10, 20, 30)
        val group = android.widget.RadioGroup(this)
        body.addView(group)
        options.forEach { minutes ->
            val option = android.widget.RadioButton(this).apply {
                id = View.generateViewId()
                minHeight = ui.dp(48)
                text = getString(R.string.minutes, minutes)
                isChecked = (delayDraft ?: settings.delay) == minutes
                setOnClickListener { delayDraft = minutes }
            }
            group.addView(option)
            if (option.isChecked) group.check(option.id)
        }
        ui.gap(body)
        ui.button(body, getString(R.string.selection_complete)) {
            if (saveSettings(settings.copy(delay = delayDraft ?: settings.delay))) go(Page.SETTINGS)
        }
    }

    private fun saveSettings(next: OwnSettings): Boolean {
        return try {
            store.ensureBoot(bootToken)
            val resetAccess = next.schedule != settings.schedule
            store.saveSettings(next, resetAccess)
            if (resetAccess) localAccess.clear()
            settings = next
            storageReady = true
            scheduleRefresh()
            true
        } catch (_: SQLiteException) {
            notify(R.string.write_failed)
            false
        }
    }

    private fun startSession(selected: Set<String>) {
        if (!device.isHome || !storageReady) {
            notify(if (storageReady) R.string.home_required else R.string.storage_unavailable)
            return
        }
        val now = Instant.now()
        if (mode(now) != null) {
            notify(R.string.session_morning)
            go(momentPage())
            return
        }
        val minutes = if (timedSession) durationDraft.toLongOrNull() else null
        if (timedSession && (minutes == null || minutes !in 1..10080)) {
            notify(R.string.session_duration_invalid)
            go(Page.SESSION_SETUP)
            return
        }
        if (timedSession && !SessionTimer.canScheduleExact(this)) {
            AlertDialog.Builder(this)
                .setTitle(R.string.session_timer_access_title)
                .setMessage(R.string.session_timer_access_message)
                .setPositiveButton(R.string.session_timer_access_open) { _, _ ->
                    if (!SessionTimer.openExactAlarmSettings(this)) notify(R.string.session_timer_access_unavailable)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        val next = Session(now, SystemClock.elapsedRealtime(), minutes?.let { now.plusSeconds(it * 60) })
        try {
            store.startSession(next, selected + PHONE)
            if (!SessionTimer.schedule(this, next)) {
                store.endSession()
                notify(R.string.session_timer_schedule_failed)
                return
            }
            localAccess.clear()
            settings = settings.copy(sessionApps = selected + PHONE)
            session = next
            selection = null
            go(Page.SESSION)
        } catch (_: SQLiteException) {
            notify(R.string.write_failed)
        }
    }

    private fun sessionScreen(body: LinearLayout) {
        val stacked = resources.configuration.fontScale >= 1.4f || resources.configuration.screenWidthDp < 320
        val heading = LinearLayout(this).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (stacked) Gravity.END else Gravity.CENTER_VERTICAL
        }
        body.addView(heading, LinearLayout.LayoutParams(-1, -2))
        val titleHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(titleHolder, if (stacked) LinearLayout.LayoutParams(-1, -2)
            else LinearLayout.LayoutParams(0, -2, 1f))
        ui.text(titleHolder, getString(R.string.your_time), 25, bold = true, heading = true)
        val thoughtsButton = ui.newButton(getString(R.string.thoughts), ButtonStyle.LINK) { openThoughts() }
        thoughtsButton.background = ui.ripple(ui.color(R.color.sage), 14)
        thoughtsButton.textSize = 13f
        val icon = getDrawable(R.drawable.ic_thought)
        icon?.setBounds(0, 0, ui.dp(19), ui.dp(19))
        thoughtsButton.setCompoundDrawables(null, icon, null, null)
        heading.addView(thoughtsButton, LinearLayout.LayoutParams(-2, -2).apply {
            if (stacked) topMargin = ui.dp(8) else marginStart = ui.dp(8)
        })
        ui.gap(body, 16)
        val selectedApps = savedApps(true)
        val entries = orderedApps(true).filter { it.key in selectedApps }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(grid, LinearLayout.LayoutParams(-1, -2))
        if (entries.isEmpty()) return
        // Measure once after layout. Keep two columns for the usual selection,
        // adding columns only when more rows would make cells too small.
        grid.post {
            if (!grid.isAttachedToWindow) return@post
            val viewport = body.parent as? View ?: return@post
            val available = (viewport.height - body.paddingBottom - grid.top).coerceAtLeast(0)
            val textSp = if (entries.size > 8) 14f else 16f
            val lineHeight = TextView(this).apply { textSize = textSp }.lineHeight
            val minimumRow = maxOf(ui.dp(48), ui.dp(32 + 8 + 12) + lineHeight * 2)
            val sizing = sessionGridLayout(entries.size, available, body.width, minimumRow,
                ui.dp(72), ui.dp(32), ui.dp(72), lineHeight * 2 + ui.dp(20))
            val (columns, rowHeight, iconSize) = sizing
            entries.chunked(columns).forEach { rowEntries ->
                val row = LinearLayout(this)
                grid.addView(row, LinearLayout.LayoutParams(-1, -2))
                repeat(columns) { index ->
                    val entry = rowEntries.getOrNull(index)
                    val cell = TextView(this).apply {
                        gravity = Gravity.CENTER
                        minHeight = rowHeight
                        setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6))
                        textSize = textSp
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setTextColor(ui.color(R.color.ink))
                        if (entry != null) {
                            background = ui.ripple(android.graphics.Color.TRANSPARENT, 16)
                            text = entry.label
                            contentDescription = entry.label
                            val icon = device.icon(entry)?.mutate()
                            icon?.setBounds(0, 0, iconSize, iconSize)
                            setCompoundDrawablesRelative(null, icon, null, null)
                            compoundDrawablePadding = ui.dp(8)
                            setOnClickListener { openApp(entry.key) }
                        }
                    }
                    row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
                }
            }
        }
    }

    private fun sessionMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(getString(R.string.all_apps)).setOnMenuItemClickListener { go(Page.LAUNCHER); true }
            menu.add(getString(R.string.end_session)).setOnMenuItemClickListener { confirmEndSession(); true }
            show()
        }
    }

    private fun confirmEndSession() {
        val current = mode() as? Session ?: run { render(); return }
        confirmingSessionKey = current.key
        endSessionDialog = AlertDialog.Builder(this)
            .setTitle(R.string.end_session_confirm_title)
            .setMessage(R.string.end_session_confirm_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.end_session) { _, _ ->
                if (mode()?.key == current.key) endSession() else render()
            }
            .setOnDismissListener {
                endSessionDialog = null
                confirmingSessionKey = null
            }
            .show()
    }

    private fun endSession() {
            try {
                store.endSession()
                SessionTimer.cancel(this)
                localAccess.clear()
                session = null
                go(Page.DASHBOARD)
            } catch (_: SQLiteException) {
                notify(R.string.write_failed)
            }
    }

    private fun sessionSetup(body: LinearLayout) {
        ui.title(body, getString(R.string.start_session))
        ui.caption(body, getString(R.string.session_duration_prompt))
        ui.gap(body)
        val choices = RadioGroup(this)
        val noTimer = RadioButton(this).apply { text = getString(R.string.session_no_timer); id = View.generateViewId(); minHeight = ui.dp(48) }
        val withTimer = RadioButton(this).apply { text = getString(R.string.session_set_timer); id = View.generateViewId(); minHeight = ui.dp(48) }
        choices.addView(noTimer)
        choices.addView(withTimer)
        body.addView(choices)
        val duration = EditText(this).apply {
            hint = getString(R.string.session_minutes_hint)
            contentDescription = getString(R.string.session_minutes_hint)
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(5))
            setText(durationDraft)
            visibility = if (timedSession) View.VISIBLE else View.GONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { durationDraft = s?.toString().orEmpty() }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        body.addView(duration, LinearLayout.LayoutParams(-1, -2))
        choices.check(if (timedSession) withTimer.id else noTimer.id)
        choices.setOnCheckedChangeListener { _, checked ->
            timedSession = checked == withTimer.id
            duration.visibility = if (timedSession) View.VISIBLE else View.GONE
        }
        ui.gap(body)
        ui.button(body, getString(R.string.session_choose_apps)) {
            val minutes = durationDraft.toLongOrNull()
            if (timedSession && (minutes == null || minutes !in 1..10080)) notify(R.string.session_duration_invalid)
            else {
                getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(duration.windowToken, 0)
                go(Page.REVIEW)
            }
        }
    }

    private fun openThoughts() {
        focusThoughtOnRender = true
        go(Page.THOUGHTS)
    }

    private fun openCapture(origin: Page) {
        captureOrigin = origin
        go(Page.CAPTURE)
    }

    private fun thoughts(body: LinearLayout) {
        capture(body, includeHistory = true)
        ui.gap(body)
        ui.text(body, getString(R.string.saved_thoughts), 18, bold = true, heading = true)
        ui.gap(body, 8)
        val notes = try {
            store.thoughts()
        } catch (_: SQLiteException) {
            screens.error(body, getString(R.string.read_thoughts_failed))
            return
        }
        if (notes.isEmpty()) ui.caption(body, getString(R.string.no_thoughts))
        var previousDate: String? = null
        notes.forEach { note ->
            val day = formatDate(note.created)
            if (day != previousDate) {
                ui.caption(body, day)
                ui.gap(body, 8)
            }
            screens.thought(body, formatTime(note.created), note.body, onOpen = { origin ->
                showThoughtDetails(note.id, origin)
            })
            previousDate = day
        }
    }

    private fun showThoughtDetails(id: Long, origin: View) {
        val note = try { store.thought(id) } catch (_: SQLiteException) { null }
        if (note == null) {
            notify(R.string.read_thoughts_failed)
            return
        }
        dictation.cancelForModal()
        captureField?.let {
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0)
            it.clearFocus()
        }
        val root = findViewById<View>(R.id.root)
        val surface = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(20))
            background = ui.shape(ui.color(R.color.background), 24)
        }
        lateinit var dialog: AlertDialog
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        surface.addView(header, LinearLayout.LayoutParams(-1, -2))
        val title = TextView(this).apply {
            text = getString(R.string.thought_details)
            textSize = 26f
            setTextColor(ui.color(R.color.ink))
            typeface = android.graphics.Typeface.SERIF
            isAccessibilityHeading = true
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val trash = ImageButton(this).apply {
            background = ui.ripple(ui.color(R.color.sage), 24)
            setImageResource(R.drawable.ic_trash)
            contentDescription = getString(R.string.delete_thought_at, formatTime(note.created))
            setOnClickListener {
                dialog.dismiss()
                deleteId = note.id
                go(Page.DELETE)
            }
        }
        header.addView(trash, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        ui.gap(surface, 4)
        ui.caption(surface, getString(R.string.date_and_time, formatDate(note.created), formatTime(note.created)))
        ui.gap(surface, 16)
        surface.addView(View(this).apply { setBackgroundColor(ui.color(R.color.divider)) },
            LinearLayout.LayoutParams(-1, ui.dp(1)))
        val maxNoteHeight = maxOf(ui.dp(100), ((content.height.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels) * 0.50f).toInt())
        val scroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val mode = MeasureSpec.getMode(heightMeasureSpec)
                val size = MeasureSpec.getSize(heightMeasureSpec)
                val limit = if (mode == MeasureSpec.UNSPECIFIED) maxNoteHeight else minOf(size, maxNoteHeight)
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
            }
        }
        val noteText = TextView(this).apply {
            text = note.body
            textSize = 17f
            setTextColor(ui.color(R.color.ink))
            setLineSpacing(ui.dp(3).toFloat(), 1f)
            setPadding(0, ui.dp(18), 0, ui.dp(18))
        }
        scroll.addView(noteText, android.widget.FrameLayout.LayoutParams(-1, -2))
        surface.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        ui.gap(surface, 4)
        ui.button(surface, getString(R.string.close), ButtonStyle.SECONDARY) { dialog.dismiss() }
        dialog = AlertDialog.Builder(this)
            .setView(surface)
            .create()
        dialog.setOnDismissListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) root.setRenderEffect(null)
            thoughtDialog = null
            if (origin.isAttachedToWindow) origin.requestFocus()
        }
        thoughtDialog = dialog
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && root.isHardwareAccelerated) {
            val radius = ui.dp(8).toFloat()
            root.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        }
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.window?.setDimAmount(0.20f)
    }

    private fun capture(body: LinearLayout, includeHistory: Boolean = false) {
        ui.title(body, getString(if (includeHistory) R.string.notes_title else R.string.capture_title))
        ui.caption(body, getString(if (includeHistory) R.string.notes_copy else R.string.capture_copy))
        ui.gap(body)
        val now = Instant.now()
        ui.caption(body, getString(R.string.date_and_time, formatDate(now), formatTime(now)))
        ui.gap(body, 8)
        val field = EditText(this).apply {
            hint = getString(R.string.thought_hint)
            gravity = Gravity.TOP or Gravity.START
            minHeight = ui.dp(170)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(20_000))
            setTextColor(ui.color(R.color.ink))
            setHintTextColor(ui.color(R.color.muted))
            background = if (includeHistory) null else
                ui.shape(android.graphics.Color.WHITE, 12, ui.color(R.color.selection_border))
            setText(draft)
            if (draftSelectionStart >= 0 && draftSelectionEnd >= 0) {
                setSelection(draftSelectionStart.coerceAtMost(text.length), draftSelectionEnd.coerceAtMost(text.length))
            } else setSelection(text.length)
        }
        if (includeHistory) {
            val editor = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ui.shape(android.graphics.Color.WHITE, 12, ui.color(R.color.selection_border))
            }
            body.addView(editor, LinearLayout.LayoutParams(-1, -2))
            field.maxHeight = ui.dp(240)
            field.isVerticalScrollBarEnabled = true
            editor.addView(field, LinearLayout.LayoutParams(-1, -2))
            val microphoneRow = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, ui.dp(8))
            }
            editor.addView(microphoneRow, LinearLayout.LayoutParams(-1, -2))
            val microphone = ImageButton(this).apply {
                setImageResource(R.drawable.ic_mic)
                contentDescription = getString(R.string.voice_start_description)
                background = ui.ripple(android.graphics.Color.TRANSPARENT, 24)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            }
            microphoneRow.addView(microphone, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)).apply {
                gravity = Gravity.CENTER
            })
            val voiceStatus = ui.caption(body, "").apply { visibility = View.GONE }
            dictation.attach(field, microphone, voiceStatus)
        } else {
            body.addView(field, LinearLayout.LayoutParams(-1, -2))
        }
        captureField = field
        if (includeHistory && focusThoughtOnRender) {
            focusThoughtOnRender = false
            field.requestFocus()
            field.post {
                if (page == Page.THOUGHTS && captureField === field && resumed) {
                    getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
        ui.gap(body, 12)
        val error = screens.error(body, "")
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!s.isNullOrBlank() && error.text.toString() == getString(R.string.empty_thought)) {
                    error.text = ""
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        ui.button(body, getString(R.string.save_thought)) {
            val thought = field.text.toString().trim()
            if (thought.isEmpty()) {
                error.setText(R.string.empty_thought)
            } else {
                try {
                    store.saveThought(thought, Instant.now())
                    getSystemService(InputMethodManager::class.java)
                        ?.hideSoftInputFromWindow(field.windowToken, 0)
                    captureField = null
                    draft = ""
                    draftSelectionStart = -1
                    draftSelectionEnd = -1
                    go(if (includeHistory) Page.THOUGHTS else captureOrigin)
                } catch (_: SQLiteException) {
                    error.setText(R.string.write_failed)
                }
            }
        }
        ui.gap(body, 8)
        ui.caption(body, getString(R.string.auto_date))
    }

    private fun delete(body: LinearLayout) {
        val note = try {
            deleteId?.let { store.thought(it) }
        } catch (_: SQLiteException) {
            null
        }
        if (note == null) {
            screens.error(body, getString(R.string.read_thoughts_failed))
            return
        }
        screens.delete(
            body, getString(R.string.date_and_time, formatDate(note.created), formatTime(note.created)),
            note.body, onCancel = { go(Page.THOUGHTS) }, onDelete = {
                try {
                    store.deleteThought(note.id)
                    deleteId = null
                    go(Page.THOUGHTS)
                } catch (_: SQLiteException) {
                    notify(R.string.delete_failed)
                }
            }
        )
    }

    private fun timeFormatter() = DateTimeFormatter.ofPattern(
        if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a", locale
    )

    private fun formatMinute(minute: Int) =
        LocalTime.of(minute / 60, minute % 60).format(timeFormatter())

    private fun formatTime(instant: Instant) = instant.atZone(zone).format(timeFormatter())

    private fun formatDate(instant: Instant) = instant.atZone(zone)
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))

    private fun notify(textId: Int) = Toast.makeText(this, textId, Toast.LENGTH_SHORT).show()

    @Deprecated("The platform permission callback is used for microphone access")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == ThoughtDictation.REQUEST_MICROPHONE) {
            dictation.onPermissionResult(grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
    }

    companion object {
        private val dynamicPages = setOf(
            Page.DASHBOARD, Page.SESSION, Page.LAUNCHER, Page.RESTRICTED, Page.WAIT, Page.REVIEW
        )
    }
}
