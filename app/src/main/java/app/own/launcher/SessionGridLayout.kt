package app.own.launcher

/** Pixel measurements for a session grid; oversized selections may scroll. */
data class SessionGridLayout(val columns: Int, val rowHeight: Int, val iconSize: Int)

fun sessionGridLayout(
    count: Int, availableHeight: Int, availableWidth: Int, minimumRow: Int,
    minimumCellWidth: Int, minimumIcon: Int, maximumIcon: Int, textAndPadding: Int
): SessionGridLayout {
    require(count > 0 && minimumRow > 0 && minimumCellWidth > 0)
    require(minimumIcon > 0 && maximumIcon >= minimumIcon)
    val height = availableHeight.coerceAtLeast(0)
    var columns = 2
    fun rowsFor(n: Int) = maxOf(4, (count + n - 1) / n)
    while (rowsFor(columns).toLong() * minimumRow > height && columns < 4 &&
        availableWidth / (columns + 1) >= minimumCellWidth) columns++
    val rowHeight = maxOf(minimumRow, height / rowsFor(columns))
    val iconSize = (rowHeight - textAndPadding).coerceIn(minimumIcon, maximumIcon)
    return SessionGridLayout(columns, rowHeight, iconSize)
}
