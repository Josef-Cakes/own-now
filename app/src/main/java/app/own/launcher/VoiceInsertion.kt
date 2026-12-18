package app.own.launcher

internal data class VoiceInsertion(val start: Int, val end: Int, val text: String)

/** Keep the surrounding draft and insert at the selection, with spaces only where words meet. */
internal fun voiceInsertion(draft: CharSequence, selectionStart: Int, selectionEnd: Int, words: String): VoiceInsertion {
    require(words.isNotEmpty())
    val first = if (selectionStart < 0) draft.length else selectionStart.coerceAtMost(draft.length)
    val last = if (selectionEnd < 0) draft.length else selectionEnd.coerceAtMost(draft.length)
    val start = minOf(first, last)
    val end = maxOf(first, last)
    val before = if (start > 0 && draft[start - 1].isLetterOrDigit() && words.first().isLetterOrDigit()) " " else ""
    val after = if (end < draft.length && draft[end].isLetterOrDigit() && words.last().isLetterOrDigit()) " " else ""
    return VoiceInsertion(start, end, before + words + after)
}
