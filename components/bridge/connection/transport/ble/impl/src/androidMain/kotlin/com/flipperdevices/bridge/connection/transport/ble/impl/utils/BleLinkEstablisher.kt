package com.flipperdevices.bridge.connection.transport.ble.impl.utils

import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.info
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Low-level BLE operations used by [BleLinkEstablisher].
 *
 * [L] is a "link probe": a bare platform GATT handle that only exists to bring up
 * (and keep alive) the radio link. [A] is the final high-level client attached on top
 * of an already-live link.
 *
 * Every implementation MUST guarantee:
 *  - [openLink] never leaks a platform handle: on timeout, failure or cancellation the
 *    pending connection is cancelled and closed before returning/throwing;
 *  - [closeLink] only releases the probe (the radio link stays up while some
 *    other client, e.g. the one produced by [attach], still holds it).
 */
internal interface BleLinkOps<L : Any, A : Any> {
    /** Bring up the radio link; null when it did not come up within [timeoutMs]. */
    suspend fun openLink(mac: String, autoConnect: Boolean, timeoutMs: Long): L?

    /** True as soon as a live advertisement from [mac] is seen, false on timeout/scan failure. */
    suspend fun waitForAdvertisement(mac: String, timeoutMs: Long): Boolean

    /** Attach the high-level client on top of the live [link]. Null if that failed. */
    suspend fun attach(mac: String, link: L): A?

    /** Release the probe without tearing down the radio link held by the attached client. */
    fun closeLink(link: L)
}

/**
 * Brings up a BLE link to a bonded Flipper as fast as possible and never gives up
 * (until cancelled), without the leaked half-open connections and restart storms that
 * made the previous "connect → timeout → connect again" approach slow and flaky.
 *
 * Strategy, repeated forever:
 *  1. DIRECT: open the link right away with autoConnect=false. The controller starts
 *     initiating at full duty so the connection is made the moment the Flipper
 *     advertises (typically well under 1-2 s). No scan is needed first.
 *     Done up to [Config.directAttemptsPerCycle] times with a short backoff.
 *  2. WAIT WINDOW: if the Flipper is not reachable (sleeping, connected elsewhere, still
 *     tearing down a stale link) hold a cheap autoConnect=true request AND watch for a
 *     live advertisement. Whichever fires first wins: a link means we attach, an
 *     advertisement means we immediately retry DIRECT. One scan per window keeps us far
 *     below Android's "5 scans / 30 s" throttle.
 */
internal class BleLinkEstablisher<L : Any, A : Any>(
    private val ops: BleLinkOps<L, A>,
    private val closeAttached: (A) -> Unit,
    private val config: Config = Config()
) : LogTagProvider {
    override val TAG = "BleLinkEstablisher"

    data class Config(
        val directTimeoutMs: Long = DIRECT_TIMEOUT_MS,
        val directAttemptsPerCycle: Int = DIRECT_ATTEMPTS_PER_CYCLE,
        val backoffMs: List<Long> = BACKOFF_MS,
        val waitWindowMs: Long = WAIT_WINDOW_MS
    )

    private sealed interface WaitResult<out L> {
        data class Linked<L>(val link: L) : WaitResult<L>
        data object Advertised : WaitResult<Nothing>
    }

    suspend fun establish(mac: String): A {
        var cycle = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            info { "[$mac] cycle=$cycle direct attempts" }
            repeat(config.directAttemptsPerCycle) { attempt ->
                tryDirect(mac)?.let { return it }
                if (attempt + 1 < config.directAttemptsPerCycle) {
                    delay(config.backoffMs[attempt.coerceAtMost(config.backoffMs.lastIndex)])
                }
            }
            info { "[$mac] cycle=$cycle entering wait window" }
            waitWindow(mac)?.let { return it }
            cycle++
        }
    }

    private suspend fun tryDirect(mac: String): A? {
        val link = ops.openLink(mac, autoConnect = false, timeoutMs = config.directTimeoutMs)
        if (link == null) {
            info { "[$mac] direct link did not come up" }
            return null
        }
        info { "[$mac] direct link is up, attaching" }
        return attachOrRelease(mac, link)
    }

    private suspend fun waitWindow(mac: String): A? {
        val winner = CompletableDeferred<WaitResult<L>>()
        val outcome = coroutineScope {
            val autoJob = launch {
                val link = ops.openLink(mac, autoConnect = true, timeoutMs = config.waitWindowMs)
                if (link != null && !winner.complete(WaitResult.Linked(link))) {
                    // Lost the race to an advertisement; the direct retry will reconnect.
                    ops.closeLink(link)
                }
            }
            val advJob = launch {
                if (ops.waitForAdvertisement(mac, config.waitWindowMs)) {
                    winner.complete(WaitResult.Advertised)
                }
            }
            val result = withTimeoutOrNull(config.waitWindowMs + WINDOW_GRACE_MS) { winner.await() }
            advJob.cancelAndJoin()
            // Cancelling an in-flight openLink closes its pending connection (no leaks).
            autoJob.cancelAndJoin()
            result
        }
        return when (outcome) {
            is WaitResult.Linked<L> -> {
                info { "[$mac] auto-connect link is up, attaching" }
                attachOrRelease(mac, outcome.link)
            }

            WaitResult.Advertised -> {
                info { "[$mac] live advertisement seen, direct connect now" }
                tryDirect(mac)
            }

            null -> null
        }
    }

    private suspend fun attachOrRelease(mac: String, link: L): A? {
        var attached: A? = null
        try {
            attached = ops.attach(mac, link)
            currentCoroutineContext().ensureActive()
            if (attached != null) {
                info { "[$mac] attached" }
            } else {
                info { "[$mac] attach failed, retrying cycle" }
            }
            return attached
        } catch (cancelled: CancellationException) {
            attached?.let(closeAttached)
            throw cancelled
        } finally {
            withContext(NonCancellable) { ops.closeLink(link) }
        }
    }

    companion object {
        const val DIRECT_TIMEOUT_MS = 2_500L
        const val DIRECT_ATTEMPTS_PER_CYCLE = 1
        const val WAIT_WINDOW_MS = 25_000L
        private const val WINDOW_GRACE_MS = 1_000L
        private val BACKOFF_MS = listOf(100L, 300L, 800L)
    }
}
