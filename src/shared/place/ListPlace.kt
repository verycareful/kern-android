// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.place

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

/**
 * Scrolls to [part] of the way into [item], in [PlaceKeeper.PARTS]ths of its height, so the place
 * holds at another zoom or width. The reader's own scroll meanwhile wins, and this returns.
 */
suspend fun LazyListState.showPlace(item: Int, part: Int) {
    try {
        scrollToItem(item.coerceAtLeast(0))
        val laid = layoutInfo.visibleItemsInfo.firstOrNull { it.index == item } ?: return
        if (part > 0) scrollBy(laid.size * (part.toFloat() / PlaceKeeper.PARTS))
    } catch (_: CancellationException) {
        // Another scroll taking over cancels only this one; the caller's own end still ends it.
        currentCoroutineContext().ensureActive()
    }
}

/** Reports the item at the top and how far into it the screen starts, now and as the list scrolls. */
suspend fun LazyListState.followPlace(onPlace: (item: Int, part: Int) -> Unit) {
    snapshotFlow {
        val first = firstVisibleItemIndex
        val laid = layoutInfo.visibleItemsInfo.firstOrNull { it.index == first }
        if (laid == null || laid.size <= 0) null
        else first to (firstVisibleItemScrollOffset.toFloat() / laid.size * PlaceKeeper.PARTS).roundToInt().coerceIn(0, PlaceKeeper.PARTS)
    }.filterNotNull().distinctUntilChanged().collect { (item, part) -> onPlace(item, part) }
}
