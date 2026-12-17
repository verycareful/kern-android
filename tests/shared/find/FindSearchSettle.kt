package dev.kern.shared.find

import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import org.robolectric.Shadows.shadowOf

/**
 * Waits until this search has answered the current query and text, running the main
 * looper meanwhile. Snapshot changes are announced here because no frame clock does it in
 * a unit test.
 */
fun FindSearch<*, *>.settle(timeoutMs: Long = SETTLE_TIMEOUT_MS) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (true) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        if (isUpToDate()) return
        check(System.currentTimeMillis() < deadline) { "the find search did not settle" }
        Thread.sleep(SETTLE_POLL_MS)
    }
}

private const val SETTLE_TIMEOUT_MS = 10_000L
private const val SETTLE_POLL_MS = 5L
