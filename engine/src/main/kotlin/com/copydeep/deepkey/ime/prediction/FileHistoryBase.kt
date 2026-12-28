package com.copydeep.deepkey.ime.prediction

/**
 * Inserts [candidate] into a bounded descending list of at most [limit] items
 * using [isBetter] (`true` when the first argument ranks strictly ahead of the
 * second), avoiding full-collection sorts on small candidate windows.
 */
internal inline fun <T> MutableList<T>.insertTopK(
    limit: Int,
    candidate: T,
    crossinline isBetter: (T, T) -> Boolean,
) {
    if (limit <= 0) return
    if (size == limit && !isBetter(candidate, this[limit - 1])) return
    var pos = size
    while (pos > 0 && isBetter(candidate, this[pos - 1])) {
        pos--
    }
    if (size < limit) {
        add(pos, candidate)
    } else {
        removeAt(limit - 1)
        add(pos, candidate)
    }
}
