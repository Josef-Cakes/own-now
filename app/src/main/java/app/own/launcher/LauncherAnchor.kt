package app.own.launcher

/** Preserve the top app if possible, or use the nearest remaining position. */
internal fun restoreLauncherAnchor(keys: List<String>, key: String?, previousPosition: Int): Int {
    if (keys.isEmpty()) return 0
    val found = key?.let(keys::indexOf) ?: -1
    return if (found >= 0) found else previousPosition.coerceIn(0, keys.lastIndex)
}
