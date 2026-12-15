package app.own.launcher

import android.app.Activity
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteException
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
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
import java.util.UUID

private enum class Page {
    WELCOME, ONBOARD_PRIVACY, PERMISSION, DASHBOARD, SETTINGS, SCHEDULE, ESSENTIALS,
    DELAY, ALARM, PRIVACY, LAUNCHER, RESTRICTED, WAIT, REVIEW, SESSION, THOUGHTS, CAPTURE, DELETE
}

class MainActivity : Activity() {
    private val device by lazy { LauncherDevice(this) }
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
    private var captureField: EditText? = null
    private var scheduleStart = 300
    private var scheduleEnd = 540
    private var scheduleDays = ALL_DAYS
    private var selection: MutableSet<String>? = null
    private var delayDraft: Int? = null
    private var beforeOnboarding = false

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
                root.setPadding(ui.dp(20) + bars.left, bars.top, ui.dp(20) + bars.right, bars.bottom)
                insets
            }
        }
        reloadStorage()
        restorePage(savedInstanceState)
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
        if (!rendered || page in dynamicPages || page == Page.SETTINGS) render() else scheduleRefresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && resumed && storageReady && roleHeld != device.isHome &&
            (page in dynamicPages || page == Page.SETTINGS)
        ) render()
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(timer)
        super.onPause()
    }

    override fun onStop() {
        unregisterReceiver(clockReceiver)
        super.onStop()
    }

    override fun onDestroy() {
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
        outState.putString("app", requestedApp)
        outState.putLong("delete", deleteId ?: -1)
        selection?.let { outState.putStringArrayList("selection", ArrayList(it)) }
        outState.putInt("scheduleStart", scheduleStart)
        outState.putInt("scheduleEnd", scheduleEnd)
        outState.putInt("scheduleDays", scheduleDays)
        outState.putInt("delay", delayDraft ?: -1)
        outState.putBoolean("onboard", beforeOnboarding)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Used with the Android Back button on API 29–32")
    override fun onBackPressed() {
        if (backTarget() == null) super.onBackPressed() else goBack()
    }

    private fun restorePage(state: Bundle?) {
        page = state?.getString("page")?.let(Page::valueOf)
            ?: if (settings.onboarded) Page.DASHBOARD else Page.WELCOME
        captureOrigin = state?.getString("origin")?.let(Page::valueOf) ?: Page.THOUGHTS
        draft = state?.getString("draft").orEmpty()
        requestedApp = state?.getString("app")
        deleteId = state?.getLong("delete", -1)?.takeIf { it >= 0 }
        selection = state?.getStringArrayList("selection")?.toMutableSet()
        delayDraft = state?.getInt("delay", -1)?.takeIf { it >= 0 }
        beforeOnboarding = state?.getBoolean("onboard") ?: false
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

    private fun mode(now: Instant = Instant.now()): Protection? {
        val hasRole = device.isHome
        if (!storageReady) return null
        val active = protectionAt(settings.schedule, session, hasRole, now, zone)
        try {
            if (session != null && active !is Session) {
                session = null
                store.endSession()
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
        captureField?.let {
            draft = it.text.toString()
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
        Page.SESSION -> Page.DASHBOARD
        else -> momentPage()
    }

    private fun render() {
        rendered = true
        waitPaint = null
        val current = mode()
        if (page == Page.SESSION && current !is Session) page = Page.DASHBOARD
        if (page == Page.REVIEW && current is MorningWindow) page = Page.DASHBOARD
        if (page in setOf(Page.WAIT, Page.RESTRICTED) && current == null) page = Page.LAUNCHER
        if (page == Page.WAIT && current != null &&
            requestedApp?.let { accessOf(it)?.waitingUntil(current) } == null
        ) page = Page.RESTRICTED
        lastModeKey = current?.key

        val back = findViewById<Button>(R.id.back)
        val gear = findViewById<ImageButton>(R.id.settings)
        val hasBack = page !in setOf(Page.WELCOME, Page.DASHBOARD)
        back.visibility = if (hasBack) View.VISIBLE else View.GONE
        back.background = ui.ripple(android.graphics.Color.TRANSPARENT, 14)
        back.setOnClickListener { goBack() }
        gear.visibility = if (page == Page.DASHBOARD || page == Page.SESSION) View.VISIBLE else View.GONE
        gear.setOnClickListener { go(Page.SETTINGS) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backRegistered != hasBack) {
            if (hasBack) {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback
                )
            } else {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
            }
            backRegistered = hasBack
        }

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
        scheduleRefresh()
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
        val next = minOf(boundaryDelay, waitDelay, grantDelay)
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
            Page.WELCOME -> screens.welcome(body) {
                beforeOnboarding = true
                go(Page.ONBOARD_PRIVACY)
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
            Page.ALARM -> screens.alarm(body) {
                if (!device.openAlarms()) notify(R.string.alarms_unavailable)
            }
            Page.PRIVACY -> screens.privacy(body)
            Page.SESSION -> sessionScreen(body)
            Page.RESTRICTED -> restricted(body, active)
            Page.WAIT -> waitScreen(body, active)
            Page.THOUGHTS -> thoughts(body)
            Page.CAPTURE -> capture(body)
            Page.DELETE -> delete(body)
            Page.LAUNCHER, Page.ESSENTIALS, Page.REVIEW -> error("Grid pages use their own layout")
        }
    }

    private fun finishOnboarding() {
        if (!settings.onboarded) saveSettings(settings.copy(onboarded = true))
        go(momentPage())
    }

    private fun dashboard(body: LinearLayout, active: Protection?) {
        val now = Instant.now().atZone(zone)
        val canStart = active == null && device.isHome && storageReady
        val date = now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", locale)).uppercase(locale)
        screens.dashboard(
            body, date, now.hour < 12, status(active), visibleShortcuts(false), active is Session, canStart,
            onThoughts = { go(Page.THOUGHTS) },
            onReview = {
                if (mode() is Session) go(Page.SESSION)
                else {
                    selection = savedApps(true).toMutableSet()
                    go(Page.REVIEW)
                }
            },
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
            body, app.label, getString(if (active is Session) R.string.focus_active else R.string.protection),
            onReturn = { go(momentPage()) }, onCapture = { openCapture(Page.RESTRICTED) },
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
        val entries = if (launcher) orderedApps(false).sortedWith(
            compareBy<LaunchableApp> { it.key != PHONE }.thenBy {
                it.label.lowercase(locale)
            }
        ) else orderedApps(focus)
        val selected = if (launcher) mutableSetOf<String>()
            else selection ?: savedApps(focus).toMutableSet().also { selection = it }
        val allowed = if (launcher && active != null) savedApps(active is Session) else emptySet()
        val elapsed = SystemClock.elapsedRealtime()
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
                val entry = getItem(position)
                val view = convertView as? TextView ?: layoutInflater.inflate(
                    R.layout.app_tile, parent, false
                ) as TextView
                val detail = when {
                    !launcher && entry.key == PHONE -> getString(R.string.always_available)
                    launcher && active != null && entry.key !in allowed &&
                        visibleGrants[entry.key]?.permits(active, elapsed) != true ->
                            getString(R.string.locked)
                    else -> null
                }
                ui.bindTile(view, appTile(entry, selected = if (launcher) null else entry.key in selected,
                    detail = detail))
                return view
            }

            override fun isEnabled(position: Int) = launcher || entries[position].key != PHONE
        }
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, position, _ ->
            val key = entries[position].key
            if (launcher) {
                openApp(key)
            } else if (key != PHONE) {
                if (!selected.remove(key)) selected.add(key)
                adapter.notifyDataSetChanged()
            }
        }
        if (launcher) {
            val footer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            layout.addView(footer)
            ui.button(footer, getString(R.string.alarms), ButtonStyle.LINK) {
                if (!device.openAlarms()) notify(R.string.alarms_unavailable)
            }
        } else {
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
        screens.setting(body, R.drawable.ic_clock, R.string.alarm, getString(R.string.alarms)) {
            go(Page.ALARM)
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
        val next = Session(now, SystemClock.elapsedRealtime())
        try {
            store.startSession(next, selected + PHONE)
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
        val tiles = visibleShortcuts(true) + Tile(
            getString(R.string.capture_short), { getDrawable(R.drawable.ic_thought) },
            click = { openCapture(Page.SESSION) }
        )
        screens.session(body, tiles, onHome = { go(Page.LAUNCHER) }, onEnd = {
            try {
                store.endSession()
                localAccess.clear()
                session = null
                go(Page.DASHBOARD)
            } catch (_: SQLiteException) {
                notify(R.string.write_failed)
            }
        })
    }

    private fun openCapture(origin: Page) {
        captureOrigin = origin
        go(Page.CAPTURE)
    }

    private fun thoughts(body: LinearLayout) {
        ui.title(body, getString(R.string.notes_title))
        ui.caption(body, getString(R.string.notes_copy))
        ui.gap(body)
        ui.button(body, getString(R.string.capture)) { openCapture(Page.THOUGHTS) }
        ui.gap(body)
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
            screens.thought(body, formatTime(note.created), note.body) {
                deleteId = note.id
                go(Page.DELETE)
            }
            previousDate = day
        }
    }

    private fun capture(body: LinearLayout) {
        ui.title(body, getString(R.string.capture_title))
        ui.caption(body, getString(R.string.capture_copy))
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
            background = ui.shape(android.graphics.Color.WHITE, 12, ui.color(R.color.selection_border))
            setText(draft)
            setSelection(text.length)
        }
        body.addView(field, LinearLayout.LayoutParams(-1, -2))
        captureField = field
        ui.gap(body, 12)
        val error = screens.error(body, "")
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
                    go(captureOrigin)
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

    companion object {
        private val dynamicPages = setOf(
            Page.DASHBOARD, Page.SESSION, Page.LAUNCHER, Page.RESTRICTED, Page.WAIT, Page.REVIEW
        )
    }
}
