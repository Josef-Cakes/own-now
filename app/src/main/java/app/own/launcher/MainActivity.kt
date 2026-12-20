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
import android.view.MotionEvent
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
import android.widget.NumberPicker
import android.widget.PopupWindow
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.HorizontalScrollView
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
    DELAY, MORNING_DELAY, ALARM, PRIVACY, LAUNCHER, RESTRICTED, WAIT, ACCESS, SESSION_SETUP, REVIEW, SESSION, THOUGHTS, CAPTURE, DELETE
}

class MainActivity : Activity() {
    private val device by lazy { LauncherDevice(this) }
    private val dictation by lazy {
        ThoughtDictation(this) { field -> page == Page.THOUGHTS && captureField === field }
    }
    private val store by lazy { OwnStore(this) }
    private val ui by lazy { OwnViews(this) }
    private val gridIcons = lazy { GridIconLoader(this) }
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
    private var accessMinutesDraft = ""
    private var awaitingAccessPermission = false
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
    private var mountedPicker: GridView? = null
    private var mountedPickerPage: Page? = null
    private var mountedPickerSignature: List<Triple<String, String, String?>>? = null
    private var refreshMountedLauncher: ((Protection?) -> Unit)? = null
    private val launcherDebug by lazy { applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 }
    private var launcherAnchorKey: String? = null
    private var launcherAnchorPosition = 0
    private var launcherAnchorTop = 0
    private var offeredRetiredAlarm = false
    private var endSessionDialog: AlertDialog? = null
    private var confirmingSessionKey: String? = null
    private var sessionOptionsDialog: android.app.Dialog? = null
    private var sessionOptionsKey: String? = null
    private var thoughtDialog: AlertDialog? = null
    private var sessionPage = 0
    private var sessionPageKey: String? = null
    private var sessionClock: TextView? = null
    private var undoKey: String? = null
    private var undoApp: String? = null
    private var undoDeadline = 0L
    private var delayReturn = Page.SETTINGS
    private var accessMinutesEdited = false
    private var settingsScrollY = 0
    private var setupAnchor: PickerAnchor? = null
    private var startingSession = false
    private var shortcutMenu: PopupWindow? = null
    private var shortcutMenuKey: String? = null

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
        ExpiryOverlay.dismissAll(this)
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
        shortcutMenu?.dismiss()
        if (page == Page.SETTINGS) settingsScrollY = (content.getChildAt(0) as? ScrollView)?.scrollY ?: 0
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
        sessionOptionsDialog?.dismiss()
        dictation.detach()
        if (gridIcons.isInitialized()) gridIcons.value.close()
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
        outState.putString("accessMinutes", accessMinutesDraft)
        outState.putBoolean("awaitingAccessPermission", awaitingAccessPermission)
        outState.putBoolean("timedSession", timedSession)
        outState.putString("durationDraft", durationDraft)
        outState.putBoolean("onboard", beforeOnboarding)
        outState.putBoolean("welcomeMotionShown", welcomeMotionShown)
        outState.putInt("sessionPage", sessionPage)
        outState.putString("sessionPageKey", sessionPageKey)
        outState.putString("undoKey", undoKey)
        outState.putString("undoApp", undoApp)
        outState.putLong("undoDeadline", undoDeadline)
        outState.putString("delayReturn", delayReturn.name)
        outState.putBoolean("accessMinutesEdited", accessMinutesEdited)
        outState.putInt("settingsScrollY", settingsScrollY)
        if (page == Page.SESSION_SETUP) mountedPicker?.let { grid ->
            val position = grid.firstVisiblePosition.coerceAtLeast(0)
            outState.putString("setupAnchorKey", (grid.adapter?.getItem(position) as? LaunchableApp)?.key)
            outState.putInt("setupAnchorPosition", position)
            outState.putInt("setupAnchorTop", grid.getChildAt(0)?.top ?: 0)
        }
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
        page = restoredPageName(state?.getString("page"))?.let { saved ->
            Page.entries.firstOrNull { it.name == saved }
        }
            ?: if (settings.onboarded) Page.DASHBOARD else Page.WELCOME
        captureOrigin = state?.getString("origin")?.let(Page::valueOf) ?: Page.THOUGHTS
        draft = state?.getString("draft").orEmpty()
        draftSelectionStart = state?.getInt("draftSelectionStart", -1) ?: -1
        draftSelectionEnd = state?.getInt("draftSelectionEnd", -1) ?: -1
        requestedApp = state?.getString("app")
        deleteId = state?.getLong("delete", -1)?.takeIf { it >= 0 }
        selection = state?.getStringArrayList("selection")?.toMutableSet()
        delayDraft = state?.getInt("delay", -1)?.takeIf { it >= 0 }
        accessMinutesDraft = state?.getString("accessMinutes").orEmpty()
        awaitingAccessPermission = state?.getBoolean("awaitingAccessPermission") ?: false
        timedSession = state?.getBoolean("timedSession") ?: false
        durationDraft = state?.getString("durationDraft").orEmpty()
        beforeOnboarding = state?.getBoolean("onboard") ?: false
        welcomeMotionShown = state?.getBoolean("welcomeMotionShown") ?: false
        if (page == Page.REVIEW) page = Page.SESSION_SETUP
        sessionPage = state?.getInt("sessionPage") ?: 0
        sessionPageKey = state?.getString("sessionPageKey")
        undoKey = state?.getString("undoKey")
        undoApp = state?.getString("undoApp")
        undoDeadline = state?.getLong("undoDeadline") ?: 0L
        delayReturn = state?.getString("delayReturn")?.let { name -> Page.entries.firstOrNull { it.name == name } } ?: Page.SETTINGS
        accessMinutesEdited = state?.getBoolean("accessMinutesEdited") ?: false
        settingsScrollY = state?.getInt("settingsScrollY") ?: 0
        if (state?.containsKey("setupAnchorPosition") == true) setupAnchor = PickerAnchor(
            state.getString("setupAnchorKey"), state.getInt("setupAnchorPosition"), state.getInt("setupAnchorTop"))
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
        } catch (error: SQLiteException) {
            android.util.Log.w("OWNStorage", "Opening storage failed: ${error.javaClass.simpleName}")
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
        } catch (error: SQLiteException) {
            android.util.Log.w("OWNStorage", "Initializing app selections failed: ${error.javaClass.simpleName}")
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
                val expired = session!!
                val reminderApps = store.grants(expired.key).keys.toList()
                if (store.endSession(expired.key)) {
                    session = null
                    SessionTimer.cancel(this)
                    AccessExpiry.clearReminders(this, reminderApps)
                } else session = store.session()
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
        if (page == Page.SETTINGS) settingsScrollY = (content.getChildAt(0) as? ScrollView)?.scrollY ?: 0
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
        Page.SCHEDULE, Page.ESSENTIALS, Page.MORNING_DELAY, Page.ALARM, Page.PRIVACY -> Page.SETTINGS
        Page.DELAY -> if (delayReturn == Page.ACCESS && mode() is Session) Page.ACCESS else Page.SETTINGS
        Page.RESTRICTED -> Page.LAUNCHER
        Page.WAIT -> Page.RESTRICTED
        Page.ACCESS -> Page.RESTRICTED
        Page.CAPTURE -> captureOrigin
        Page.DELETE -> Page.THOUGHTS
        Page.SESSION -> null
        Page.REVIEW -> Page.DASHBOARD
        else -> momentPage()
    }

    private fun render() {
        rendered = true
        waitPaint = null
        sessionClock = null
        val current = mode()
        if (endSessionDialog != null && current?.key != confirmingSessionKey) {
            endSessionDialog?.dismiss()
        }
        if (sessionOptionsDialog != null && current?.key != sessionOptionsKey) sessionOptionsDialog?.dismiss()
        if (shortcutMenu != null && current?.key != shortcutMenuKey) shortcutMenu?.dismiss()
        if (current !is Session && lastModeKey?.startsWith("session:") == true &&
            page in setOf(Page.SESSION, Page.LAUNCHER, Page.RESTRICTED, Page.ACCESS, Page.THOUGHTS, Page.CAPTURE, Page.DELETE)) {
            captureField?.let {
                draft = it.text.toString()
                draftSelectionStart = it.selectionStart
                draftSelectionEnd = it.selectionEnd
                getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0)
            }
            captureField = null
            dictation.detach()
            undoApp = null
            sessionPageKey = null
            page = Page.DASHBOARD
        }
        if (current !is Session && (page == Page.SESSION ||
            (lastModeKey?.startsWith("session:") == true && page == Page.LAUNCHER))) page = Page.DASHBOARD
        if (page in setOf(Page.SESSION_SETUP, Page.REVIEW) && current is MorningWindow) page = Page.DASHBOARD
        if (page in setOf(Page.WAIT, Page.RESTRICTED, Page.ACCESS) && current == null) page = Page.LAUNCHER
        if (page == Page.ACCESS && current !is Session) page = Page.RESTRICTED
        if (page == Page.WAIT && current != null &&
            requestedApp?.let { accessOf(it)?.waitingUntil(current) } == null
        ) page = Page.RESTRICTED
        lastModeKey = current?.key

        val back = findViewById<Button>(R.id.back)
        val gear = findViewById<ImageButton>(R.id.settings)
        val hasBack = page !in setOf(Page.WELCOME, Page.DASHBOARD, Page.SESSION)
        back.visibility = if (hasBack && page !in setOf(Page.RESTRICTED, Page.ACCESS)) View.VISIBLE else View.GONE
        back.background = ui.ripple(android.graphics.Color.TRANSPARENT, 14)
        back.setOnClickListener { goBack() }
        gear.visibility = if (page == Page.DASHBOARD || page == Page.SESSION) View.VISIBLE else View.GONE
        val isWelcome = page == Page.WELCOME
        findViewById<View>(R.id.root).setBackgroundColor(
            getColor(if (isWelcome) R.color.welcome_background else R.color.background)
        )
        val brand = findViewById<TextView>(R.id.brand)
        val homeWordmark = page in setOf(Page.SESSION, Page.DASHBOARD)
        val brandIcon = getDrawable(R.drawable.own_logo)?.apply {
            val size = ui.dp(if (homeWordmark) 42 else if (isWelcome) 32 else 34)
            setBounds(0, 0, size, size)
        }
        // The sunrise mark stands in for O; the adjacent letters complete OWN.
        brand.text = getString(R.string.home_wordmark_suffix)
        brand.contentDescription = getString(R.string.app_name)
        brand.setCompoundDrawablesRelative(brandIcon, null, null, null)
        brand.compoundDrawablePadding = ui.dp(5)
        brand.letterSpacing = 0.04f
        brand.textSize = when {
            homeWordmark -> 30f
            isWelcome -> 22f
            else -> 24f
        }
        gear.setOnClickListener {
            if (page == Page.SESSION) sessionMenu(gear) else go(Page.SETTINGS)
        }
        gear.contentDescription = getString(if (page == Page.SESSION) R.string.session_options else R.string.settings_action)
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
        val picker = mountedPicker?.takeIf {
            page in setOf(Page.ESSENTIALS, Page.REVIEW, Page.SESSION_SETUP) && page == mountedPickerPage && it.isAttachedToWindow
        }
        val pickerSignature = apps.map { Triple(it.key, it.label, it.info?.activityInfo?.name) }
        if (picker != null && pickerSignature == mountedPickerSignature) {
            renderDashboardAction(current)
            scheduleRefresh()
            return
        }
        val pickerAnchor = picker?.let { grid ->
            val position = grid.firstVisiblePosition.coerceAtLeast(0)
            PickerAnchor((grid.adapter?.getItem(position) as? LaunchableApp)?.key,
                position, grid.getChildAt(0)?.top ?: 0)
        }
        mountedPicker = null
        mountedPickerPage = null
        mountedPickerSignature = null
        mountedLauncher = null
        refreshMountedLauncher = null
        content.removeAllViews()
        if (page in setOf(Page.LAUNCHER, Page.ESSENTIALS, Page.REVIEW, Page.SESSION_SETUP)) {
            renderGrid(current, pickerAnchor ?: if (page == Page.SESSION_SETUP) setupAnchor else null)
            setupAnchor = null
        } else if (page == Page.SESSION) {
            val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(8)) }
            content.addView(body, FrameLayout.LayoutParams(-1, -1))
            sessionScreen(body)
        } else {
            val screen = layoutInflater.inflate(R.layout.screen_body, content, false)
            content.addView(screen)
            val body = screen.findViewById<LinearLayout>(R.id.body)
            body.isFocusableInTouchMode = true
            body.requestFocus()
            renderPage(body, current)
            if (page == Page.SETTINGS) (screen as? ScrollView)?.post { screen.scrollTo(0, settingsScrollY) }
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
        if (page == Page.SESSION && sameMode && current is Session && sessionClock != null) {
            paintSessionClock(current)
            scheduleRefresh()
        } else if (page == Page.WAIT && sameMode && waitPaint != null) {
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
        val minuteDelay = if (page == Page.SESSION && current is Session) {
            val remaining = current.expiresAt?.toEpochMilli()?.minus(now.toEpochMilli())
            if (remaining != null) ((remaining - 1).coerceAtLeast(0L) % MINUTE_MS) + 1L
            else MINUTE_MS - ((elapsed - current.elapsedStart).coerceAtLeast(0L) % MINUTE_MS)
        } else Long.MAX_VALUE
        val next = minOf(boundaryDelay, waitDelay, grantDelay, sessionDelay, minuteDelay)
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
                    if (finishOnboarding() && !device.isHome && !device.requestHome() && !device.homeSettings()) {
                        notify(R.string.home_unavailable)
                    }
                },
                onSkip = { finishOnboarding() }
            )
            Page.DASHBOARD -> dashboard(body, active)
            Page.SETTINGS -> renderSettings(body)
            Page.SCHEDULE -> renderSchedule(body)
            Page.DELAY -> renderDelay(body)
            Page.MORNING_DELAY -> renderMorningDelay(body)
            Page.ALARM -> ui.button(body, getString(R.string.alarm), ButtonStyle.SECONDARY) {
                if (!device.openAlarms()) notify(R.string.alarms_unavailable)
            }
            Page.PRIVACY -> screens.privacy(body)
            Page.SESSION -> sessionScreen(body)
            Page.SESSION_SETUP -> sessionSetup(body)
            Page.RESTRICTED -> restricted(body, active)
            Page.WAIT -> waitScreen(body, active)
            Page.ACCESS -> accessScreen(body)
            Page.THOUGHTS -> thoughts(body)
            Page.CAPTURE -> capture(body)
            Page.DELETE -> delete(body)
            Page.LAUNCHER, Page.ESSENTIALS, Page.REVIEW -> error("Grid pages use their own layout")
        }
    }

    private fun finishOnboarding(): Boolean {
        if (!settings.onboarded) {
            val next = initializeMissingAppSelections(
                settings, device.defaultApps(apps, false), device.defaultApps(apps, true)
            ).copy(onboarded = true)
            if (!saveSettings(next, R.string.setup_save_failed)) return false
        }
        go(momentPage())
        return true
    }

    private fun dashboard(body: LinearLayout, active: Protection?) {
        val now = Instant.now().atZone(zone)
        val date = now.format(DateTimeFormatter.ofPattern("d MMMM uuuu", locale))
        val greeting = getString(when (now.hour) {
            in 5..11 -> R.string.good_morning
            in 12..17 -> R.string.good_afternoon
            else -> R.string.good_evening
        })
        screens.dashboard(
            body, date, greeting, visibleShortcuts(false), thoughtsControl(), onHome = { go(Page.LAUNCHER) }
        )
        if (!device.isHome) ui.button(body, getString(R.string.set_home), ButtonStyle.LINK) {
            beforeOnboarding = false
            go(Page.PERMISSION)
        }
    }

    private fun thoughtsControl(): Button = ui.newButton(getString(R.string.thoughts), ButtonStyle.LINK) {
        openThoughts()
    }.apply {
        // A single accessible control with an icon above its visible label.
        minHeight = ui.dp(66)
        minWidth = ui.dp(60)
        textSize = 12f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        background = ui.ripple(ui.color(R.color.selected_tile), 12, ui.color(R.color.selection_border))
        val icon = getDrawable(R.drawable.ic_thought)?.mutate()
        icon?.setBounds(0, 0, ui.dp(24), ui.dp(24))
        setCompoundDrawablesRelative(null, icon, null, null)
        compoundDrawablePadding = ui.dp(3)
        setPaddingRelative(ui.dp(7), ui.dp(5), ui.dp(7), ui.dp(5))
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

    private fun allowedApps(active: Protection): Set<String> = when (active) {
        is Session -> active.directApps
        is MorningWindow -> savedApps(false)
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
            key in allowedApps(active) ||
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
        if (active is Session) {
            accessMinutesDraft = settings.delay.toString()
            accessMinutesEdited = false
            go(Page.ACCESS)
            return
        }
        if (access?.waitingUntil(active) == null) {
            writeAccess(key, AppAccess(active.key, readyAt = elapsed + settings.morningDelay * MINUTE_MS))
        }
        go(Page.WAIT)
    }

    private fun accessScreen(body: LinearLayout) {
        val app = requestedApp?.let(::lookup)
        if (app == null) { screens.error(body, getString(R.string.app_unavailable)); return }
        ui.title(body, getString(R.string.access_duration_title))
        ui.caption(body, getString(R.string.access_duration_explanation, app.label))
        ui.gap(body)
        val panel = ui.panel(body)
        ui.text(panel, getString(R.string.access_picker_label), 13, bold = true, center = true,
            colorRes = R.color.muted)
        val picker = minuteWheel(60, accessMinutesDraft.toIntOrNull() ?: settings.delay, R.string.access_minutes_hint) { minutes ->
            accessMinutesDraft = minutes.toString()
            accessMinutesEdited = true
        }
        panel.addView(picker, LinearLayout.LayoutParams(ui.dp(200), ui.dp(180)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        ui.text(panel, getString(R.string.access_picker_hint), 13, center = true,
            colorRes = R.color.muted)
        ui.button(body, getString(R.string.change_default), ButtonStyle.LINK) {
            delayDraft = settings.delay
            delayReturn = Page.ACCESS
            go(Page.DELAY)
        }
        ui.gap(body)
        ui.caption(body, getString(R.string.access_notification_explanation))
        if (!Settings.canDrawOverlays(this)) {
            ui.button(body, getString(R.string.access_overlay_settings), ButtonStyle.LINK) {
                openOverlaySettings()
            }
        }
        if (!AccessExpiry.notificationsEnabled(this)) {
            ui.button(body, getString(R.string.access_notification_settings), ButtonStyle.LINK) {
                try {
                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    })
                } catch (_: android.content.ActivityNotFoundException) {
                    notify(R.string.access_notification_disabled)
                }
            }
        }
        if (!SessionTimer.canScheduleExact(this)) {
            ui.button(body, getString(R.string.access_exact_settings), ButtonStyle.LINK) {
                if (!SessionTimer.openExactAlarmSettings(this)) notify(R.string.access_notification_delayed)
            }
        }
        ui.gap(body)
        ui.button(body, getString(R.string.allow_access)) {
            val minutes = picker.value
            accessMinutesDraft = minutes.toString()
            if (!Settings.canDrawOverlays(this)) {
                AlertDialog.Builder(this)
                    .setTitle(R.string.access_overlay_permission_title)
                    .setMessage(R.string.access_overlay_permission_explanation)
                    .setPositiveButton(R.string.access_overlay_settings) { _, _ -> openOverlaySettings() }
                    .setNegativeButton(R.string.access_continue_notification) { _, _ -> requestAccessNotification(minutes) }
                    .setNeutralButton(android.R.string.cancel, null)
                    .show()
            } else requestAccessNotification(minutes)
        }
        ui.gap(body, 8)
        ui.button(body, getString(R.string.return_moment), ButtonStyle.SECONDARY) { go(momentPage()) }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:$packageName")))
        } catch (_: android.content.ActivityNotFoundException) {
            notify(R.string.access_overlay_settings_unavailable)
        } catch (_: SecurityException) {
            notify(R.string.access_overlay_settings_unavailable)
        }
    }

    private fun requestAccessNotification(minutes: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                !awaitingAccessPermission) {
            awaitingAccessPermission = true
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQUEST_ACCESS_NOTIFICATIONS)
        } else grantSessionAccess(minutes)
    }

    private fun grantSessionAccess(minutes: Int) {
        val key = requestedApp ?: return
        val app = lookup(key) ?: run { notify(R.string.app_unavailable); go(Page.LAUNCHER); return }
        val now = Instant.now()
        val active = mode(now) as? Session ?: run { go(momentPage()); return }
        val deadline = grantDeadline(active, now, SystemClock.elapsedRealtime(), minutes)
        try {
            store.saveAccess(key, AppAccess(active.key, grantUntil = deadline, durationMinutes = minutes))
            localAccess.remove(key)
            when (AccessExpiry.schedule(this, key, active.key, deadline)) {
                AccessExpiry.ScheduleResult.FAILED -> {
                    store.removeAccess(key, active.key, deadline)
                    notify(R.string.access_schedule_failed)
                    return
                }
                AccessExpiry.ScheduleResult.INEXACT -> notify(R.string.access_notification_delayed)
                AccessExpiry.ScheduleResult.EXACT -> Unit
            }
        } catch (_: SQLiteException) {
            notify(R.string.write_failed)
            return
        }
        if (!AccessExpiry.notificationsEnabled(this)) notify(if (Settings.canDrawOverlays(this))
            R.string.access_overlay_without_notifications else R.string.access_notification_disabled)
        go(Page.LAUNCHER)
        launch(app)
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

    private data class PickerAnchor(val key: String?, val position: Int, val top: Int)

    private fun renderGrid(active: Protection?, pickerAnchor: PickerAnchor? = null) {
        val layout = layoutInflater.inflate(R.layout.launcher_grid, content, false) as LinearLayout
        content.addView(layout)
        val launcher = page == Page.LAUNCHER
        val focus = page == Page.REVIEW || page == Page.SESSION_SETUP
        layout.findViewById<TextView>(R.id.grid_title).setText(
            when {
                launcher -> R.string.home_screen
                focus -> R.string.choose_your_apps
                else -> R.string.essentials_title
            }
        )
        if (!launcher) {
            layout.findViewById<TextView>(R.id.grid_subtitle).apply {
                setText(if (focus) R.string.usual_choices else R.string.essential_pick)
                visibility = View.VISIBLE
            }
        }
        val grid = layout.findViewById<GridView>(R.id.apps)
        grid.numColumns = ui.columns
        val baseEntries = if (launcher) orderedApps(false).sortedWith(
            compareBy<LaunchableApp> { it.key != PHONE }.thenBy {
                it.label.lowercase(locale)
            }
        ) else orderedApps(focus)
        val selected = if (launcher) mutableSetOf<String>()
            else selection ?: savedApps(focus).toMutableSet().also { selection = it }
        val byKey = baseEntries.associateBy { it.key }
        val baseKeys = baseEntries.map { it.key }
        val stableIds = baseKeys.withIndex().associate { it.value to it.index.toLong() }
        val entries = (if (launcher) baseEntries else
            selectionOrder(baseKeys, selected).mapNotNull(byKey::get)).toMutableList()
        var activeState = active
        var allowed = if (launcher && active != null) allowedApps(active) else emptySet()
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
            override fun getItemId(position: Int) = if (launcher) position.toLong()
                else stableIds.getValue(entries[position].key)
            override fun hasStableIds() = !launcher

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
                    detail = detail), loadIcon = false)
                gridIcons.value.bind(view, entry, ui.dp(30))
                if (launcher && launcherDebug) {
                    val elapsed = SystemClock.uptimeMillis() - bindStart
                    if (elapsed >= 8) android.util.Log.d("OWNGrid", "slow bind ms=$elapsed key=${entry.key}")
                }
                return view
            }

            override fun isEnabled(position: Int) = launcher || entries[position].key != PHONE
        }
        grid.adapter = adapter
        if (!launcher) {
            mountedPicker = grid
            mountedPickerPage = page
            mountedPickerSignature = apps.map { Triple(it.key, it.label, it.info?.activityInfo?.name) }
            if (pickerAnchor != null) {
                val position = restoreLauncherAnchor(entries.map { it.key }, pickerAnchor.key, pickerAnchor.position)
                grid.post { grid.setSelectionFromTop(position, pickerAnchor.top) }
            }
        }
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
                allowed = if (newActive != null) allowedApps(newActive) else emptySet()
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
                val first = grid.firstVisiblePosition.coerceAtLeast(0)
                val anchorChild = (0 until grid.childCount).firstOrNull { index ->
                    entries.getOrNull(first + index)?.key?.let { it != key } == true
                } ?: 0
                val anchorPosition = first + anchorChild
                val anchorKey = entries.getOrNull(anchorPosition)?.key
                val anchorTop = grid.getChildAt(anchorChild)?.top ?: 0
                if (!selected.remove(key)) selected.add(key)
                entries.clear()
                entries.addAll(selectionOrder(baseKeys, selected).mapNotNull(byKey::get))
                adapter.notifyDataSetChanged()
                val positionAfter = restoreLauncherAnchor(entries.map { it.key }, anchorKey, anchorPosition)
                grid.setSelectionFromTop(positionAfter, anchorTop)
            }
        }
        if (launcher) grid.setOnItemLongClickListener { _, view, position, _ ->
            val key = entries[position].key
            val current = mode() as? Session
            if (current == null || key == PHONE || key in current.shortcutApps) false else {
                showShortcutMenu(view, entries[position], current.key, add = true)
                true
            }
        }
        if (!launcher) {
            val footer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, ui.dp(12))
            }
            layout.addView(footer)
            if (focus) {
                val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val controlsScroll = ScrollView(this).apply {
                    isFillViewport = false
                    addView(controls)
                }
                footer.addView(controlsScroll, LinearLayout.LayoutParams(-1, ui.dp(150)))
                addSessionLength(controls)
                layout.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
                    val height = ((bottom - top) / 3).coerceIn(ui.dp(60), ui.dp(180))
                    val params = controlsScroll.layoutParams
                    if (params.height != height) { params.height = height; controlsScroll.layoutParams = params }
                }
            } else {
                ui.caption(footer, getString(R.string.protected_apps))
                ui.gap(footer, 10)
            }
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
        ui.gap(body)
        fun section(title: Int): LinearLayout {
            ui.text(body, getString(title), 15, bold = true)
            ui.gap(body, 6)
            return ui.panel(body, R.color.tile).apply { setPadding(ui.dp(16), 0, ui.dp(16), 0) }
        }
        fun row(panel: LinearLayout, label: Int, value: String, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = ui.dp(58)
                gravity = Gravity.CENTER_VERTICAL
                background = ui.ripple(android.graphics.Color.TRANSPARENT, 8)
                contentDescription = "${getString(label)}, $value"
                isFocusable = true
                setOnClickListener { action() }
            }
            panel.addView(item)
            ui.text(item, getString(label), 16, bold = true).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            ui.caption(item, value).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            panel.addView(View(this).apply { setBackgroundColor(ui.color(R.color.divider)) }, LinearLayout.LayoutParams(-1, ui.dp(1)))
        }
        val morning = section(R.string.protection)
        val toggle = Switch(this).apply {
            text = getString(R.string.protection) + "\n" + getString(R.string.runs_on_schedule)
            setTextColor(ui.color(R.color.ink)); textSize = 16f; minHeight = ui.dp(64)
            isChecked = settings.schedule.enabled
        }
        morning.addView(toggle, LinearLayout.LayoutParams(-1, -2))
        toggle.setOnCheckedChangeListener { _, enabled ->
            if (settings.schedule.enabled != enabled &&
                !saveSettings(settings.copy(schedule = settings.schedule.copy(enabled = enabled))))
                toggle.isChecked = settings.schedule.enabled
        }
        row(morning, R.string.schedule_row, scheduleText()) {
            scheduleStart = settings.schedule.startMinute; scheduleEnd = settings.schedule.endMinute
            scheduleDays = settings.schedule.days; go(Page.SCHEDULE)
        }
        val selected = savedApps(false)
        val labels = orderedApps(false).filter { it.key in selected }.map { it.label }
        val summary = labels.take(2).joinToString(", ") + if (labels.size > 2) " +${labels.size - 2}" else ""
        row(morning, R.string.allowed_apps, summary) {
            selection = selected.toMutableSet(); go(Page.ESSENTIALS)
        }
        row(morning, R.string.morning_delay, minuteLabel(settings.morningDelay)) {
            delayDraft = settings.morningDelay; go(Page.MORNING_DELAY)
        }
        ui.gap(body)
        val tools = section(R.string.tools_section)
        row(tools, R.string.notification_setup_title, getString(R.string.setup_value)) {
            fun labels(focus: Boolean): ArrayList<String> {
                val current = mode()
                val chosen = if (focus && current is Session) current.directApps else savedApps(focus)
                return ArrayList(apps.filter { it.key in chosen }.map { "${it.label} (${it.key})" })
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
        row(tools, R.string.alarm, getString(R.string.opens_clock)) {
            if (!device.openAlarms()) notify(R.string.alarms_unavailable)
        }
        ui.gap(body)
        val devicePanel = section(R.string.device_privacy)
        row(devicePanel, R.string.default_home_app,
            if (device.isHome) getString(R.string.own_home_active)
            else device.activeHomeLabel() ?: getString(R.string.other_home_active)) {
            if (!device.homeSettings()) notify(R.string.home_unavailable)
        }
        row(devicePanel, R.string.privacy, getString(R.string.on_device)) { go(Page.PRIVACY) }
    }

    private fun renderMorningDelay(body: LinearLayout) {
        ui.title(body, getString(R.string.morning_delay))
        val group = RadioGroup(this)
        body.addView(group)
        (listOf(5, 10, 20, 30, 60) + settings.morningDelay).distinct().sorted().forEach { minutes ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId(); minHeight = ui.dp(48); text = minuteLabel(minutes)
                isChecked = (delayDraft ?: settings.morningDelay) == minutes
                setOnClickListener { delayDraft = minutes }
            })
        }
        ui.button(body, getString(R.string.selection_complete)) {
            if (saveSettings(settings.copy(morningDelay = delayDraft ?: settings.morningDelay))) go(Page.SETTINGS)
        }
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
        val daysGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(daysGrid, LinearLayout.LayoutParams(-1, -2))
        var lastWidth = -1
        daysGrid.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val width = right - left
            if (width > 0 && width != lastWidth) {
                lastWidth = width
                daysGrid.removeAllViews()
                val days = DayOfWeek.values().toList()
                val probe = ui.newButton("", ButtonStyle.LINK) {}
                val longest = days.maxOf { day ->
                    probe.paint.measureText(day.getDisplayName(TextStyle.SHORT, locale))
                }
                val gap = ui.dp(4)
                val cellWidth = maxOf(ui.dp(48), kotlin.math.ceil(longest).toInt() + ui.dp(8))
                val columns = weekdayColumns(width, cellWidth, gap)
                days.chunked(columns).forEach { rowDays ->
                    val row = LinearLayout(this)
                    daysGrid.addView(row, LinearLayout.LayoutParams(-1, -2))
                    repeat(columns) { column ->
                        val day = rowDays.getOrNull(column)
                        val cell = if (day == null) android.widget.Space(this) else {
                            val mask = 1 shl (day.value - 1)
                            ui.newButton(day.getDisplayName(TextStyle.SHORT, locale), ButtonStyle.LINK) {}.apply {
                                setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
                                setSingleLine(true)
                                updateDay(this, day, scheduleDays and mask != 0)
                                setOnClickListener {
                                    scheduleDays = scheduleDays xor mask
                                    updateDay(this, day, scheduleDays and mask != 0)
                                }
                            }
                        }
                        row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply {
                            if (column < columns - 1) marginEnd = gap
                            bottomMargin = gap
                        })
                    }
                }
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
        ui.caption(body, getString(R.string.access_default_explanation))
        ui.gap(body)
        val options = listOf(1, 5, 10, 20, 30, 60)
        val group = android.widget.RadioGroup(this)
        body.addView(group)
        options.forEach { minutes ->
            val option = android.widget.RadioButton(this).apply {
                id = View.generateViewId()
                minHeight = ui.dp(48)
                text = minuteLabel(minutes)
                isChecked = (delayDraft ?: settings.delay) == minutes
                setOnClickListener { delayDraft = minutes }
            }
            group.addView(option)
            if (option.isChecked) group.check(option.id)
        }
        ui.gap(body)
        ui.button(body, getString(R.string.selection_complete)) {
            if (saveSettings(settings.copy(delay = delayDraft ?: settings.delay))) {
                if (!accessMinutesEdited) accessMinutesDraft = settings.delay.toString()
                if (delayReturn == Page.ACCESS && mode() is Session) go(Page.ACCESS) else go(Page.SETTINGS)
            }
        }
    }

    private fun saveSettings(next: OwnSettings, failureMessage: Int = R.string.write_failed): Boolean {
        var stage = "boot"
        val resetAccess = next.schedule != settings.schedule
        try {
            store.ensureBoot(bootToken)
            stage = "write"
            store.saveSettings(next, resetAccess)
        } catch (error: SQLiteException) {
            android.util.Log.w("OWNStorage", "Settings $stage failed: ${error.javaClass.simpleName}")
            notify(failureMessage)
            return false
        }
        if (resetAccess) localAccess.clear()
        settings = next
        storageReady = true
        scheduleRefresh()
        return true
    }

    private fun startSession(selected: Set<String>) {
        if (startingSession) return
        startingSession = true
        try { startSessionOnce(selected) } finally { startingSession = false }
    }

    private fun startSessionOnce(selected: Set<String>) {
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
        reloadApps()
        val effective = selected.intersect(apps.map { it.key }.toSet()) + PHONE
        val next = Session(now, SystemClock.elapsedRealtime(), minutes?.let { now.plusSeconds(it * 60) }, effective, effective)
        if (!SessionTimer.schedule(this, next)) {
            notify(R.string.session_timer_schedule_failed)
            return
        }
        try {
            store.startSession(next, effective)
            localAccess.clear()
            settings = settings.copy(sessionApps = effective)
            session = next
            sessionPage = 0
            sessionPageKey = next.key
            selection = null
            go(Page.SESSION)
            playSessionIntro(next.key)
        } catch (_: SQLiteException) {
            SessionTimer.cancel(this)
            notify(R.string.write_failed)
        }
    }

    private fun playSessionIntro(expectedKey: String) {
        val accessibility = getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || accessibility.isTouchExplorationEnabled ||
            mode()?.key != expectedKey || page != Page.SESSION) return
        val overlay = SessionStartView(this) {
            if (page == Page.SESSION && mode()?.key == expectedKey) {
                content.removeView(content.findViewWithTag<View>("session_intro"))
            } else render()
        }.apply { tag = "session_intro" }
        content.addView(overlay, FrameLayout.LayoutParams(-1, -1))
    }

    private fun sessionScreen(body: LinearLayout) {
        val active = mode() as? Session ?: return
        if (sessionPageKey != active.key) { sessionPage = 0; sessionPageKey = active.key; undoApp = null }
        ui.text(body, getString(R.string.session_home_heading), 30, bold = true, center = true, heading = true)
            .setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD)
        val clock = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            includeFontPadding = false
            setTextColor(ui.color(R.color.ink))
        }
        sessionClock = clock
        paintSessionClock(active)
        val thoughts = thoughtsControl().apply {
            minWidth = ui.dp(76)
            minimumWidth = ui.dp(76)
        }
        // Reserve equal space on both sides, so the timer stays centered while
        // the Thoughts control is aligned with its top at the right edge.
        val cfg = resources.configuration
        if (cfg.screenWidthDp < 300 || cfg.fontScale >= 1.8f) {
            body.addView(clock, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
            body.addView(thoughts, LinearLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.END
                topMargin = ui.dp(6)
            })
        } else {
            thoughts.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val reserve = thoughts.measuredWidth + ui.dp(8)
            val tools = FrameLayout(this)
            body.addView(tools, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
            tools.addView(clock, FrameLayout.LayoutParams(-1, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                marginStart = reserve
                marginEnd = reserve
            })
            tools.addView(thoughts, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        }
        ui.gap(body, 8)
        val entries = orderedApps(true).filter { it.key in active.shortcutApps }
        val pages = sessionAppPages(entries)
        sessionPage = sessionPage.coerceIn(0, pages.lastIndex)
        val pager = SessionAppPager(this, pages.size, sessionPage) { index ->
            sessionPage = index
        }
        body.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))
        pager.bindPage = { index ->
            val vertical = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val scroll = ScrollView(this).apply { isFillViewport = true; addView(vertical) }
            val items = pages[index]
            val minimumRow = ui.dp(80) + 2 * TextView(this).apply { textSize = 16f }.lineHeight
            repeat(3) { rowIndex ->
                val row = LinearLayout(this)
                row.minimumHeight = minimumRow
                vertical.addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = ui.dp(12) })
                repeat(2) { col ->
                    val entry = items.getOrNull(rowIndex * 2 + col)
                    val cell = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        minimumHeight = minimumRow
                        setPadding(ui.dp(8), ui.dp(12), ui.dp(8), ui.dp(12))
                        if (entry != null) {
                            val restricted = entry.key !in active.directApps &&
                                accessOf(entry.key)?.permits(active, SystemClock.elapsedRealtime()) != true
                            background = ui.ripple(android.graphics.Color.TRANSPARENT, 20)
                            isFocusable = true
                            contentDescription = if (restricted) "${entry.label}, ${getString(R.string.locked)}" else entry.label
                            addView(android.widget.ImageView(this@MainActivity).apply {
                                setImageDrawable(device.icon(entry))
                                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            }, LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)))
                            addView(TextView(this@MainActivity).apply {
                                text = if (restricted) "${entry.label}\n${getString(R.string.locked)}" else entry.label
                                textSize = 16f
                                gravity = Gravity.CENTER
                                maxLines = 2
                                ellipsize = android.text.TextUtils.TruncateAt.END
                                setTextColor(ui.color(R.color.ink))
                                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
                            setOnClickListener { openApp(entry.key) }
                            if (entry.key != PHONE) setOnLongClickListener { anchor ->
                                showShortcutMenu(anchor, entry, active.key, add = false)
                                true
                            }
                        } else importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                    row.addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply {
                        if (col > 0) marginStart = ui.dp(12)
                    })
                }
            }
            scroll
        }
        pager.initialize()
        if (undoKey == active.key && undoApp != null && SystemClock.elapsedRealtime() < undoDeadline) {
            val undoRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            body.addView(undoRow)
            val label = TextView(this).apply { setText(R.string.app_removed); setTextColor(ui.color(R.color.ink)) }
            undoRow.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            undoRow.addView(ui.newButton(getString(R.string.undo), ButtonStyle.LINK) {
                val app = undoApp
                if (app != null && SystemClock.elapsedRealtime() < undoDeadline) changeShortcut(active.key, app, true)
            })
            val key = undoKey
            val deadline = undoDeadline
            handler.postDelayed({ if (page == Page.SESSION && undoKey == key && undoDeadline == deadline) {
                undoApp = null; render()
            } }, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        }
    }

    private fun paintSessionClock(current: Session) {
        val remaining = remainingSessionMinutes(current, Instant.now())
        val value = remaining ?: elapsedSessionMinutes(current, SystemClock.elapsedRealtime())
        sessionClock?.text = getString(if (remaining == null) R.string.session_minutes_elapsed else R.string.session_minutes_left, value)
    }

    private fun showShortcutMenu(anchor: View, app: LaunchableApp, expectedKey: String, add: Boolean) {
        if ((mode() as? Session)?.key != expectedKey || lookup(app.key) == null) return
        shortcutMenu?.dismiss()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
        }
        val identity = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        panel.addView(identity, LinearLayout.LayoutParams(-1, -2))
        identity.addView(android.widget.ImageView(this).apply {
            setImageDrawable(device.icon(app))
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        identity.addView(TextView(this).apply {
            text = app.label
            textSize = 16f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(ui.color(R.color.ink))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(12) })
        ui.gap(panel, 8)
        val popup = PopupWindow(panel, minOf(ui.dp(300), resources.displayMetrics.widthPixels - ui.dp(40)), -2, true).apply {
            setBackgroundDrawable(ui.shape(ui.color(R.color.end_session_surface), 18))
            elevation = ui.dp(8).toFloat()
            isOutsideTouchable = true
            isClippingEnabled = true
        }
        val action = ui.newButton(getString(if (add) R.string.add_for_session else R.string.remove_for_session),
            ButtonStyle.LINK) {
            popup.dismiss()
            changeShortcut(expectedKey, app.key, add)
        }.apply {
            background = ui.ripple(ui.color(if (add) R.color.sage else R.color.end_session_exit), 12)
            if (!add) setTextColor(ui.color(R.color.danger))
            minHeight = ui.dp(48)
        }
        panel.addView(action, LinearLayout.LayoutParams(-1, -2))
        shortcutMenu = popup
        shortcutMenuKey = expectedKey
        popup.setOnDismissListener {
            if (shortcutMenu === popup) { shortcutMenu = null; shortcutMenuKey = null }
            if (anchor.isAttachedToWindow) anchor.requestFocus()
        }
        popup.showAsDropDown(anchor, 0, 0, Gravity.END)
    }

    private fun changeShortcut(expectedKey: String, app: String, add: Boolean) {
        val current = mode() as? Session ?: return
        if (current.key != expectedKey || !device.isHome || lookup(app) == null || app == PHONE) return
        try {
            val updated = store.updateShortcuts(expectedKey, app, add) ?: return
            session = updated
            localAccess.remove(app)
            AccessExpiry.clearReminder(this, app, expectedKey)
            undoKey = expectedKey
            undoApp = if (add) null else app
            val accessibility = getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            undoDeadline = SystemClock.elapsedRealtime() + accessibility.getRecommendedTimeoutMillis(6000,
                android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT or
                    android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS)
            if (page == Page.SESSION) render() else refreshMountedLauncher?.invoke(updated)
        } catch (_: SQLiteException) { notify(R.string.write_failed) }
    }

    private fun sessionMenu(anchor: View) {
        val current = mode() as? Session ?: return
        val dialog = android.app.Dialog(this)
        sessionOptionsDialog = dialog
        sessionOptionsKey = current.key
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(24))
            background = ui.shape(ui.color(R.color.background), 20)
        }
        ui.text(sheet, getString(R.string.session_options), 24, heading = true).typeface = android.graphics.Typeface.SERIF
        ui.gap(sheet, 12)
        ui.button(sheet, getString(R.string.all_apps), ButtonStyle.SECONDARY) {
            dialog.dismiss(); if (mode()?.key == current.key) go(Page.LAUNCHER) else render()
        }
        ui.gap(sheet, 8)
        ui.button(sheet, getString(R.string.end_session), ButtonStyle.DANGER) {
            dialog.dismiss(); if (mode()?.key == current.key) confirmEndSession() else render()
        }
        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        dialog.setOnDismissListener {
            sessionOptionsDialog = null
            sessionOptionsKey = null
            anchor.requestFocus()
        }
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun confirmEndSession() {
        val current = mode() as? Session ?: run { render(); return }
        val root = findViewById<View>(R.id.root)
        val width = root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val dialogWidth = minOf(ui.dp(440), width - ui.dp(44))
        val stacked = dialogWidth < ui.dp(320) || resources.configuration.fontScale >= 1.3f
        val title = getString(R.string.end_session_confirm_title)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(22), ui.dp(22), ui.dp(22), ui.dp(20))
        }
        val scroll = ScrollView(this).apply {
            accessibilityPaneTitle = title
            background = ui.shape(ui.color(R.color.end_session_surface), 24)
            clipToOutline = true
            addView(panel)
        }
        ui.text(panel, title, 27, bold = true, heading = true)
            .setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD)
        ui.gap(panel, 12)
        val elapsed = elapsedSessionMinutes(current, SystemClock.elapsedRealtime())
        ui.text(panel, getString(R.string.session_end_elapsed, elapsed), 15, colorRes = R.color.muted)
        ui.gap(panel, 16)
        panel.addView(View(this).apply {
            setBackgroundColor(ui.color(R.color.divider))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-1, ui.dp(1)))
        ui.gap(panel, 16)

        val dialog = AlertDialog.Builder(this).setView(scroll).create()
        val actions = LinearLayout(this).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        panel.addView(actions, LinearLayout.LayoutParams(-1, -2))
        val keepGoing = ui.newButton(getString(R.string.keep_going), ButtonStyle.LINK) { dialog.dismiss() }.apply {
            background = ui.ripple(ui.color(R.color.end_session_continue), 14)
        }
        val end = ui.newButton(getString(R.string.end_session), ButtonStyle.LINK) {
            dialog.dismiss()
            if (mode()?.key == current.key) endSession(current.key) else render()
        }.apply {
            background = ui.ripple(ui.color(R.color.end_session_exit), 14)
            setTextColor(ui.color(R.color.danger))
        }
        actions.addView(keepGoing, if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(end, if (stacked) LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) }
            else LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(10) })

        endSessionDialog = dialog
        confirmingSessionKey = current.key
        dialog.setOnDismissListener {
            endSessionDialog = null
            confirmingSessionKey = null
        }
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.38f)
        }
    }

    private fun endSession(expectedKey: String) {
        try {
            val reminderApps = store.grants(expectedKey).keys.toList()
            if (!store.endSession(expectedKey)) { reloadStorage(); render(); return }
            SessionTimer.cancel(this)
            AccessExpiry.clearReminders(this, reminderApps)
            localAccess.clear()
            session = null
            undoApp = null
            sessionPageKey = null
            go(momentPage())
        } catch (_: SQLiteException) {
            notify(R.string.write_failed)
        }
    }

    private fun sessionSetup(body: LinearLayout) = Unit

    // The native wheel handles clicks. Keep its vertical scroll separate from the surrounding page.
    @SuppressLint("ClickableViewAccessibility")
    private fun minuteWheel(maxMinutes: Int, initial: Int, label: Int, onChange: (Int) -> Unit) = NumberPicker(this).apply {
        minValue = 1
        maxValue = maxMinutes
        wrapSelectorWheel = false
        value = initial.coerceIn(1, maxMinutes)
        textColor = ui.color(R.color.ink)
        textSize = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP, 28f, resources.displayMetrics
        )
        selectionDividerHeight = ui.dp(1)
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        contentDescription = getString(label)
        setOnValueChangedListener { _, _, selected -> onChange(selected) }
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.parent.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.parent.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
    }

    private fun addSessionLength(footer: LinearLayout) {
        ui.text(footer, getString(R.string.session_length), 16, bold = true)
        val choices = RadioGroup(this).apply {
            orientation = if (resources.configuration.fontScale >= 1.25f ||
                resources.configuration.screenWidthDp < 390) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        val noTimer = RadioButton(this).apply { text = getString(R.string.session_no_timer); id = View.generateViewId(); minHeight = ui.dp(48) }
        val withTimer = RadioButton(this).apply { text = getString(R.string.session_set_timer); id = View.generateViewId(); minHeight = ui.dp(48) }
        choices.addView(noTimer)
        choices.addView(withTimer)
        footer.addView(choices)
        val initialMinutes = durationDraft.toIntOrNull()?.takeIf { it in 1..10080 } ?: 20
        val duration = minuteWheel(10080, initialMinutes, R.string.session_minutes_hint) { minutes ->
            durationDraft = minutes.toString()
        }
        duration.visibility = if (timedSession) View.VISIBLE else View.GONE
        if (timedSession) durationDraft = initialMinutes.toString()
        val wheelHeight = if (resources.configuration.fontScale >= 1.3f) 150 else 120
        footer.addView(duration, LinearLayout.LayoutParams(ui.dp(180), ui.dp(wheelHeight)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        choices.check(if (timedSession) withTimer.id else noTimer.id)
        fun revealWheel() {
            duration.post {
                if (duration.isShown) duration.requestRectangleOnScreen(
                    android.graphics.Rect(0, 0, duration.width, duration.height), true
                )
            }
        }
        choices.setOnCheckedChangeListener { _, checked ->
            timedSession = checked == withTimer.id
            duration.visibility = if (timedSession) View.VISIBLE else View.GONE
            if (timedSession) {
                durationDraft = duration.value.toString()
                revealWheel()
            }
        }
        if (timedSession) revealWheel()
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
        val availableHeight = content.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        // Reserve space for a wrapping heading, timestamp and the fixed actions at large fonts.
        val chromeReserve = ui.dp((180 * resources.configuration.fontScale + 80).toInt())
        val maxNoteHeight = minOf((availableHeight * 0.50f).toInt(),
            (availableHeight - chromeReserve).coerceAtLeast(ui.dp(48)))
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

    private fun minuteLabel(minutes: Int) = if (minutes == 1) getString(R.string.one_minute)
        else getString(R.string.minutes, minutes)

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
        if (requestCode == REQUEST_ACCESS_NOTIFICATIONS && awaitingAccessPermission) {
            awaitingAccessPermission = false
            accessMinutesDraft.toIntOrNull()?.takeIf { it in 1..60 }?.let(::grantSessionAccess)
        }
    }

    companion object {
        private const val REQUEST_ACCESS_NOTIFICATIONS = 920
        private val dynamicPages = setOf(
            Page.DASHBOARD, Page.SESSION, Page.SESSION_SETUP, Page.LAUNCHER, Page.RESTRICTED, Page.WAIT, Page.ACCESS, Page.ESSENTIALS, Page.REVIEW
        )
    }
}
