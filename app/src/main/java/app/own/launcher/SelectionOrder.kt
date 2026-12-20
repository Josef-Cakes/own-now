package app.own.launcher

/** Keep the original app order within each group, with Phone pinned first. */
internal fun selectionOrder(keys: List<String>, selected: Set<String>): List<String> =
    keys.distinct().sortedBy { key ->
        when {
            key == PHONE -> 0
            key in selected -> 1
            else -> 2
        }
    }

/** Restore the former review page into the unified session setup. */
internal fun restoredPageName(name: String?): String? =
    if (name == "REVIEW") "SESSION_SETUP" else name

/** Largest layout whose labels, spacing, and touch targets fit the measured width. */
internal fun weekdayColumns(width: Int, minimumCell: Int, gap: Int): Int =
    listOf(7, 4, 3, 2, 1).firstOrNull { columns ->
        columns * minimumCell + (columns - 1) * gap <= width
    } ?: 1
