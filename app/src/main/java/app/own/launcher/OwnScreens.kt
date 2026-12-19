package app.own.launcher

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class OwnScreens(private val activity: Activity, private val ui: OwnViews) {
    private fun text(id: Int) = activity.getString(id)

    fun welcome(body: LinearLayout, playMotion: Boolean, onContinue: () -> Unit) {
        val configuration = activity.resources.configuration
        val sidePadding = ui.dp(4 + (configuration.screenWidthDp - 520).coerceAtLeast(0) / 2)
        body.setPaddingRelative(sidePadding, body.paddingTop, sidePadding, body.paddingBottom)
        val heroHeight = (configuration.screenHeightDp * 0.55f).toInt().coerceIn(230, 411)
        body.addView(DawnHeroView(activity, playMotion), LinearLayout.LayoutParams(-1, ui.dp(heroHeight)))

        ui.gap(body, 25)
        ui.text(body, text(R.string.tagline), 40, heading = true).apply {
            typeface = Typeface.SERIF
            includeFontPadding = false
        }
        ui.gap(body, 8)
        ui.text(body, text(R.string.welcome_description), 15, colorRes = R.color.welcome_caption).apply {
            maxWidth = ui.dp(292)
            layoutParams.width = -2
        }

        ui.gap(body, 24)
        ui.flex(body)
        ui.button(body, text(R.string.continue_action), action = onContinue).apply {
            minHeight = ui.dp(56)
            background = ui.ripple(ui.color(R.color.ink), 16)
            setPaddingRelative(ui.dp(18), paddingTop, ui.dp(18), paddingBottom)
            val arrowSize = ui.dp(20)
            val spacer = ColorDrawable(Color.TRANSPARENT).apply { setBounds(0, 0, arrowSize, arrowSize) }
            val arrow = activity.getDrawable(R.drawable.ic_welcome_forward)?.apply {
                setBounds(0, 0, arrowSize, arrowSize)
            }
            setCompoundDrawablesRelative(spacer, null, arrow, null)
        }
    }

    fun onboardPrivacy(body: LinearLayout, onContinue: () -> Unit) =
        intro(body, R.string.privacy_title, text(R.string.privacy_summary), onContinue)

    private fun intro(
        body: LinearLayout, title: Int, copy: String, onContinue: () -> Unit
    ) {
        ui.flex(body)
        val panel = ui.panel(body)
        ui.iconImage(panel, R.drawable.sunrise, 115)
        ui.gap(panel, 12)
        ui.text(panel, text(title), 28, bold = true, center = true, heading = true)
        ui.text(panel, copy, 16, center = true, colorRes = R.color.muted)
        ui.gap(body)
        ui.button(body, text(R.string.continue_action), action = onContinue)
        ui.flex(body)
    }

    fun permission(
        body: LinearLayout, roleAvailable: Boolean, onRequest: () -> Unit, onSkip: () -> Unit
    ) {
        ui.flex(body)
        val panel = ui.panel(body)
        ui.iconImage(panel, R.drawable.sunrise, 115)
        ui.gap(panel, 12)
        ui.text(panel, text(R.string.setup), 28, bold = true, center = true, heading = true)
        ui.text(panel, text(if (roleAvailable) R.string.setup_role else R.string.home_no_role))
        ui.gap(panel, 8)
        ui.caption(panel, text(R.string.launcher_scope))
        ui.gap(body)
        if (roleAvailable) {
            ui.button(body, text(R.string.set_home), action = onRequest)
            ui.button(body, text(R.string.continue_without), ButtonStyle.LINK, onSkip)
        } else {
            ui.button(body, text(R.string.continue_without), action = onSkip)
        }
        ui.flex(body)
    }

    fun dashboard(
        body: LinearLayout,
        date: String,
        morning: Boolean,
        status: String,
        shortcuts: List<Tile>,
        onThoughts: () -> Unit,
        onHome: () -> Unit
    ) {
        val banner = ui.panel(body)
        ui.caption(banner, date)
        ui.gap(banner, 6)
        val stacked = activity.resources.configuration.fontScale >= 1.4f
        val greeting = LinearLayout(activity).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        banner.addView(greeting, LinearLayout.LayoutParams(-1, -2))
        val heading = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        greeting.addView(heading, if (stacked) LinearLayout.LayoutParams(-1, -2)
            else LinearLayout.LayoutParams(0, -2, 1f))
        ui.text(heading, text(if (morning) R.string.good_morning else R.string.your_time),
            25, bold = true, heading = true)
        ui.caption(heading, text(R.string.tagline))
        val thoughts = ui.newButton(text(R.string.thoughts), ButtonStyle.LINK, onThoughts)
        thoughts.background = ui.ripple(ui.color(R.color.background), 14)
        thoughts.textSize = 13f
        val icon = activity.getDrawable(R.drawable.ic_thought)
        icon?.setBounds(0, 0, ui.dp(19), ui.dp(19))
        thoughts.setCompoundDrawables(null, icon, null, null)
        greeting.addView(thoughts, LinearLayout.LayoutParams(-2, -2).apply {
            if (stacked) topMargin = ui.dp(8) else marginStart = ui.dp(8)
        })
        ui.gap(body)
        val protection = ui.text(body, text(R.string.protection), 16, bold = true)
        ui.leadingIcon(protection, R.drawable.ic_shield)
        ui.caption(body, status)
        ui.gap(body)
        val appsHeader = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        body.addView(appsHeader, LinearLayout.LayoutParams(-1, -2))
        TextView(activity).apply {
            text = this@OwnScreens.text(R.string.essentials_label)
            textSize = 13f
            setTextColor(ui.color(R.color.muted))
            appsHeader.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
        }
        appsHeader.addView(ui.newButton(text(R.string.all_apps), ButtonStyle.LINK, onHome),
            LinearLayout.LayoutParams(-2, -2))
        ui.tiles(body, shortcuts)
    }

    fun setting(
        body: LinearLayout, icon: Int, name: Int, summary: String, action: () -> Unit
    ) {
        val row = ui.panel(body, R.color.tile)
        row.background = ui.ripple(ui.color(R.color.tile), 16)
        row.contentDescription = "${text(name)}, $summary"
        row.isFocusable = true
        row.setOnClickListener { action() }
        val title = ui.text(row, text(name), 16, bold = true)
        ui.leadingIcon(title, icon)
        title.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        ui.caption(row, summary).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        ui.gap(body, 8)
    }

    fun privacy(body: LinearLayout) {
        ui.title(body, text(R.string.privacy_title))
        ui.gap(body)
        ui.text(body, text(R.string.privacy_summary))
        ui.gap(body)
        ui.text(body, text(R.string.privacy_details))
        ui.gap(body)
        ui.text(body, text(R.string.launcher_scope))
    }

    fun restricted(
        body: LinearLayout, app: String, rule: String?,
        onReturn: () -> Unit, onAccess: () -> Unit
    ) {
        ui.flex(body)
        ui.iconImage(body, R.drawable.ic_sun, 36)
        ui.gap(body, 8)
        if (rule != null) {
            ui.text(body, rule.uppercase(activity.resources.configuration.locales[0]), 12, center = true)
            ui.gap(body, 8)
        }
        ui.text(body, text(R.string.blocked_title), 32, bold = true, center = true, heading = true)
        ui.text(body, text(R.string.blocked_copy), center = true, colorRes = R.color.muted)
        ui.gap(body)
        val panel = ui.panel(body)
        ui.text(panel, activity.getString(R.string.blocked_label, app), center = true)
        ui.gap(body)
        ui.button(body, text(R.string.return_moment), action = onReturn)
        ui.gap(body, 10)
        ui.button(body, text(R.string.need_access), ButtonStyle.SECONDARY, onAccess)
        ui.flex(body)
    }

    fun waitScreen(
        body: LinearLayout, onAllow: () -> Unit, onReturn: () -> Unit, onUrgent: () -> Unit
    ): (Long, Boolean) -> Unit {
        ui.flex(body)
        ui.title(body, text(R.string.take_a_moment))
        ui.gap(body)
        val ring = TextView(activity).apply {
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(ui.color(R.color.ink))
            background = ui.shape(android.graphics.Color.TRANSPARENT, 100, ui.color(R.color.selection_border))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        body.addView(ring, LinearLayout.LayoutParams(ui.dp(148), ui.dp(148)).apply {
            gravity = Gravity.CENTER
        })
        ui.gap(body)
        ui.text(body, text(R.string.need_now), center = true, colorRes = R.color.muted)
        val readyStatus = ui.text(body, "", 13, center = true)
        readyStatus.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        readyStatus.visibility = View.GONE
        ui.gap(body, 8)
        val allow = ui.button(body, text(R.string.allow_temporary), action = onAllow)
        ui.gap(body, 10)
        ui.button(body, text(R.string.return_moment), ButtonStyle.SECONDARY, onReturn)
        ui.button(body, text(R.string.urgent_access), ButtonStyle.LINK, onUrgent)
        ui.flex(body)
        return { millis, ready ->
            val seconds = (millis + 999L) / 1000L
            val value = String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
            if (ring.text.toString() != value) ring.text = value
            if (allow.isEnabled != ready) {
                allow.isEnabled = ready
                allow.alpha = if (ready) 1f else 0.55f
            }
            if (ready && readyStatus.visibility != View.VISIBLE) {
                readyStatus.visibility = View.VISIBLE
                readyStatus.setText(R.string.access_ready)
            } else if (!ready) {
                readyStatus.visibility = View.GONE
            }
        }
    }

    fun thought(body: LinearLayout, time: String, note: String, onOpen: (View) -> Unit) {
        val card = ui.panel(body)
        card.background = ui.ripple(ui.color(R.color.sage), 20)
        card.contentDescription = activity.getString(R.string.open_thought_at, time)
        card.isFocusable = true
        card.setOnClickListener { onOpen(card) }
        val clock = TextView(activity).apply {
            text = time
            textSize = 13f
            setTextColor(ui.color(R.color.muted))
        }
        card.addView(clock, LinearLayout.LayoutParams(-1, -2))
        ui.gap(card, 8)
        ui.text(card, note).apply {
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        ui.gap(body, 10)
    }

    fun delete(
        body: LinearLayout, time: String, note: String, onCancel: () -> Unit, onDelete: () -> Unit
    ) {
        ui.flex(body)
        val panel = ui.panel(body)
        ui.text(panel, text(R.string.delete_title), 22, bold = true, heading = true)
        ui.gap(panel, 8)
        ui.text(panel, text(R.string.delete_copy))
        ui.gap(panel, 10)
        ui.caption(panel, time)
        ui.text(panel, if (note.length > 180) note.take(180) + "…" else note)
        ui.gap(panel, 12)
        ui.button(panel, text(R.string.cancel), action = onCancel)
        ui.gap(panel, 8)
        ui.button(panel, text(R.string.delete_action), ButtonStyle.DANGER, onDelete)
        ui.flex(body)
    }

    fun error(body: LinearLayout, copy: String): TextView =
        ui.text(body, copy, 14, colorRes = R.color.danger).also {
            it.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
}
