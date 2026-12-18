package app.own.launcher

internal const val WELCOME_MOTION_DURATION_MS = 1_390L

internal enum class WelcomeGlyph(
    val label: String,
    val own: Int,
    val won: Int,
    val now: Int,
    val firstArc: Int,
    val secondArc: Int
) {
    O("O", -1, 0, 0, -1, 0),
    W("W", 0, -1, 1, 0, 1),
    N("N", 1, 1, -1, 0, -1)
}

internal class WelcomeWordmarkFrame(private val secondExchange: Boolean, private val blend: Float) {
    fun horizontalSlot(glyph: WelcomeGlyph): Float {
        val start = if (secondExchange) glyph.won else glyph.own
        val end = if (secondExchange) glyph.now else glyph.won
        return start + (end - start) * blend
    }

    fun verticalArc(glyph: WelcomeGlyph): Float {
        val direction = if (secondExchange) glyph.secondArc else glyph.firstArc
        return direction * 4f * blend * (1f - blend)
    }
}

internal fun welcomeWordmarkAt(elapsedMillis: Float): WelcomeWordmarkFrame {
    val secondExchange = elapsedMillis >= 700f
    val start = if (secondExchange) 700f else 150f
    val end = if (secondExchange) 1_110f else 550f
    val progress = ((elapsedMillis - start) / (end - start)).coerceIn(0f, 1f)
    val blend = progress * progress * (3f - 2f * progress)
    return WelcomeWordmarkFrame(secondExchange, blend)
}
