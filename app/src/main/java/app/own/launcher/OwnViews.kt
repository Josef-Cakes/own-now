package app.own.launcher

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import kotlin.math.roundToInt

enum class ButtonStyle { PRIMARY, SECONDARY, LINK, DANGER }

data class Tile(
    val label: String,
    val icon: () -> Drawable? = { null },
    val selected: Boolean? = null,
    val detail: String? = null,
    val click: (() -> Unit)? = null
)

class OwnViews(private val activity: Activity) {
    fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).roundToInt()
    fun color(resource: Int) = activity.getColor(resource)
    val columns get() = if (activity.resources.configuration.fontScale >= 1.4f) 2 else 3

    fun text(
        parent: LinearLayout,
        value: CharSequence,
        size: Int = 16,
        bold: Boolean = false,
        center: Boolean = false,
        colorRes: Int = R.color.ink,
        heading: Boolean = false
    ): TextView = TextView(activity).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color(colorRes))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        if (center) gravity = Gravity.CENTER
        isAccessibilityHeading = heading
        parent.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun title(parent: LinearLayout, label: String) =
        text(parent, label, 32, bold = true, heading = true)

    fun caption(parent: LinearLayout, label: String) =
        text(parent, label, 13, colorRes = R.color.muted)

    fun gap(parent: LinearLayout, height: Int = 16) {
        parent.addView(Space(activity), LinearLayout.LayoutParams(1, dp(height)))
    }

    fun flex(parent: LinearLayout) {
        parent.addView(Space(activity), LinearLayout.LayoutParams(1, 0, 1f))
    }

    fun panel(parent: LinearLayout, fill: Int = R.color.sage): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            background = shape(color(fill), 20)
            parent.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

    fun button(
        parent: LinearLayout,
        title: String,
        style: ButtonStyle = ButtonStyle.PRIMARY,
        action: () -> Unit
    ): Button = newButton(title, style, action).also {
        parent.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun newButton(title: String, style: ButtonStyle, action: () -> Unit): Button =
        (activity.layoutInflater.inflate(R.layout.own_button, null) as Button).apply {
            text = title
            setOnClickListener { action() }
            backgroundTintList = null
            val ink = color(R.color.ink)
            val danger = color(R.color.danger)
            val fill = if (style == ButtonStyle.PRIMARY) ink else Color.TRANSPARENT
            val label = when (style) {
                ButtonStyle.PRIMARY -> Color.WHITE
                ButtonStyle.DANGER -> danger
                else -> ink
            }
            val border = when (style) {
                ButtonStyle.SECONDARY -> ink
                ButtonStyle.DANGER -> danger
                else -> null
            }
            background = ripple(fill, 14, border)
            setTextColor(label)
        }

    // Large fonts and narrow screens stack the action below the heading, never over it.
    fun headingWithAction(parent: LinearLayout, action: View, content: (LinearLayout) -> Unit) {
        val configuration = activity.resources.configuration
        val stack = configuration.screenWidthDp < 360 || configuration.fontScale >= 1.4f
        val row = LinearLayout(activity).apply {
            orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (stack) Gravity.START else Gravity.CENTER_VERTICAL
        }
        parent.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val heading = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        row.addView(heading, if (stack) {
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        } else {
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        content(heading)
        row.addView(action, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            if (stack) {
                gravity = Gravity.END
                topMargin = dp(6)
            } else {
                marginStart = dp(10)
            }
        })
    }

    fun iconImage(parent: LinearLayout, drawable: Int, height: Int, fullWidth: Boolean = true) {
        val image = ImageView(activity).apply {
            setImageResource(drawable)
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        parent.addView(image, LinearLayout.LayoutParams(
            if (fullWidth) MATCH_PARENT else dp(height), dp(height)
        ).apply { gravity = Gravity.CENTER })
    }

    fun leadingIcon(view: TextView, drawable: Int) {
        val icon = activity.getDrawable(drawable)
        icon?.setBounds(0, 0, dp(22), dp(22))
        view.setCompoundDrawablesRelative(icon, null, null, null)
        view.compoundDrawablePadding = dp(10)
    }

    fun tileView(parent: LinearLayout): TextView =
        activity.layoutInflater.inflate(R.layout.app_tile, parent, false) as TextView

    fun bindTile(view: TextView, tile: Tile, loadIcon: Boolean = true) {
        val isSelected = tile.selected == true
        if (loadIcon) {
            val icon = tile.icon()?.mutate()
            icon?.setBounds(0, 0, dp(30), dp(30))
            view.setCompoundDrawablesRelative(null, icon, null, null)
        }
        val mark = if (isSelected && tile.detail == null) "✓" else tile.detail
        view.text = if (mark == null) tile.label else "${tile.label}\n$mark"
        val spoken = tile.detail ?: tile.selected?.let {
            activity.getString(if (it) R.string.selected else R.string.not_selected)
        }
        view.contentDescription = spoken?.let { "${tile.label}, $it" } ?: tile.label
        // A recycled cell needs a new background only if its selection state changes.
        if (view.background == null || view.isSelected != isSelected) {
            view.background = ripple(
                color(if (isSelected) R.color.selected_tile else R.color.tile), 16,
                if (isSelected) color(R.color.selection_border) else null
            )
        }
        view.isSelected = isSelected
        view.setOnClickListener(tile.click?.let { click -> View.OnClickListener { click() } })
        view.isClickable = tile.click != null
        view.isFocusable = tile.click != null
    }

    fun tiles(parent: LinearLayout, entries: List<Tile>) {
        entries.chunked(columns).forEach { rowEntries ->
            val row = LinearLayout(activity)
            parent.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            })
            repeat(columns) { index ->
                val cell = rowEntries.getOrNull(index)?.let { entry ->
                    tileView(row).also { bindTile(it, entry) }
                } ?: Space(activity)
                row.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = dp(10)
                })
            }
        }
    }

    fun shape(fill: Int, radius: Int, border: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (border != null) setStroke(dp(1), border)
    }

    fun ripple(fill: Int, radius: Int, border: Int? = null) = RippleDrawable(
        ColorStateList.valueOf(0x226E8E71),
        shape(fill, radius, border),
        shape(Color.WHITE, radius)
    )
}
