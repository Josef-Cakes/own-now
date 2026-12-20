package app.own.launcher

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.ActivityNotFoundException
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** A small, non-modal reminder. Android may hide or remove application overlays. */
// The window is intentionally held only while visible, using an application context.
@SuppressLint("StaticFieldLeak")
object ExpiryOverlay {
    private data class Notice(val app: String, val period: String, val deadline: Long, val minutes: Int?)
    private val queue = ArrayDeque<Notice>()
    private val handler = Handler(Looper.getMainLooper())
    private var current: Notice? = null
    private var view: View? = null
    private var monitor: Runnable? = null

    fun show(context: Context, app: String, period: String, deadline: Long, minutes: Int?) {
        val notice = Notice(app, period, deadline, minutes)
        if (current == notice || queue.contains(notice)) return
        queue.addLast(notice)
        showNext(context.applicationContext)
    }

    fun dismiss(context: Context, app: String, period: String, deadline: Long) {
        queue.removeAll { it.app == app && it.period == period && it.deadline == deadline }
        if (current?.let { it.app == app && it.period == period && it.deadline == deadline } == true) {
            removeCurrent(context.applicationContext)
            showNext(context.applicationContext)
        }
    }

    fun dismissApp(context: Context, app: String, period: String) {
        queue.removeAll { it.app == app && it.period == period }
        if (current?.let { it.app == app && it.period == period } == true) {
            removeCurrent(context.applicationContext)
            showNext(context.applicationContext)
        }
    }

    fun dismissAll(context: Context) {
        queue.clear()
        removeCurrent(context.applicationContext)
    }

    private fun removeCurrent(context: Context) {
        monitor?.let(handler::removeCallbacks)
        monitor = null
        view?.let {
            try { context.getSystemService(WindowManager::class.java).removeView(it) }
            catch (_: IllegalArgumentException) { }
        }
        view = null
        current = null
    }

    private fun showNext(context: Context) {
        if (current != null) return
        if (!canShow(context)) { queue.clear(); return }
        val notice = queue.removeFirstOrNull() ?: return
        if (AccessExpiry.expiredGrant(context, notice.app, notice.period, notice.deadline) == null) {
            showNext(context)
            return
        }
        val themed = ContextThemeWrapper(context, R.style.Theme_Own)
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density + 0.5f).toInt()
        fun shape(color: Int, stroke: Int? = null) = GradientDrawable().apply {
            setColor(color); cornerRadius = dp(18).toFloat()
            stroke?.let { setStroke(dp(1), it) }
        }
        val ink = context.getColor(R.color.ink)
        val panel = LinearLayout(themed).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(20))
            background = shape(context.getColor(R.color.background), context.getColor(R.color.divider))
            elevation = dp(12).toFloat()
        }
        fun text(label: String, size: Float, bold: Boolean = false) = TextView(themed).apply {
            this.text = label; textSize = size; setTextColor(ink)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            panel.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        fun button(label: String, filled: Boolean, action: () -> Unit) = Button(themed).apply {
            this.text = label
            isAllCaps = false
            minHeight = dp(48)
            setTextColor(if (filled) Color.WHITE else ink)
            backgroundTintList = null
            background = shape(if (filled) ink else Color.TRANSPARENT, if (filled) null else ink)
            setOnClickListener { action() }
            panel.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        text(context.getString(R.string.access_expired_title), 22f, true)
        text(context.getString(if (notice.minutes?.let { it in 1..60 } == true) R.string.access_overlay_body
            else R.string.access_legacy_overlay_body), 15f)
        notice.minutes?.takeIf { it in 1..60 }?.let { minutes ->
            button(context.getString(R.string.access_extend, minutes), true) {
                val extended = AccessExpiry.extend(context, notice.app, notice.period, notice.deadline)
                if (!extended) Toast.makeText(context, R.string.access_extend_failed, Toast.LENGTH_LONG).show()
                dismiss(context, notice.app, notice.period, notice.deadline)
            }
        }
        button(context.getString(R.string.access_return_session), notice.minutes == null) {
            if (AccessExpiry.expiredGrant(context, notice.app, notice.period, notice.deadline) != null) {
                try {
                    context.startActivity(AccessExpiry.homeIntent(context))
                    context.getSystemService(android.app.NotificationManager::class.java).cancel(notice.app.hashCode())
                    dismissAll(context)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.access_return_failed, Toast.LENGTH_LONG).show()
                } catch (_: SecurityException) {
                    Toast.makeText(context, R.string.access_return_failed, Toast.LENGTH_LONG).show()
                }
            } else dismiss(context, notice.app, notice.period, notice.deadline)
        }
        val width = minOf(context.resources.displayMetrics.widthPixels - dp(32), dp(440))
        val params = WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(64) }
        try {
            context.getSystemService(WindowManager::class.java).addView(panel, params)
            current = notice
            view = panel
            val check = object : Runnable {
                override fun run() {
                    if (!canShow(context) || AccessExpiry.expiredGrant(context, notice.app, notice.period, notice.deadline) == null) {
                        dismiss(context, notice.app, notice.period, notice.deadline)
                    } else handler.postDelayed(this, 2_000)
                }
            }
            monitor = check
            handler.postDelayed(check, 2_000)
        } catch (_: SecurityException) {
            showNext(context)
        } catch (_: WindowManager.BadTokenException) {
            showNext(context)
        }
    }

    private fun canShow(context: Context) = Settings.canDrawOverlays(context) &&
        context.getSystemService(PowerManager::class.java).isInteractive &&
        !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
}
