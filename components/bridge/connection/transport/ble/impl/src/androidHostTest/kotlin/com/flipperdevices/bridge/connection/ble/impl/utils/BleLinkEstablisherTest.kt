package com.flipperdevices.bridge.connection.ble.impl.utils

import com.flipperdevices.bridge.connection.transport.ble.impl.utils.BleLinkEstablisher
import com.flipperdevices.bridge.connection.transport.ble.impl.utils.BleLinkOps
import com.flipperdevices.bridge.connection.transport.common.api.exception.FBluetoothDisabledException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BleLinkEstablisherTest {

    private class FakeLink(val id: Int, val autoConnect: Boolean)
    private class FakeAttached(val id: Int)

    private class FakeOps(
        private val onOpen: suspend (mac: String, autoConnect: Boolean, timeoutMs: Long, attempt: Int) -> Boolean,
        private val onWaitAdv: suspend (mac: String, timeoutMs: Long) -> Boolean = { _, _ -> false },
        private val onAttach: suspend (mac: String, link: FakeLink) -> FakeAttached? = { _, link ->
            FakeAttached(link.id)
        }
    ) : BleLinkOps<FakeLink, FakeAttached> {
        private var nextId = 1
        var openCalls = 0
        var directCalls = 0
        var autoCalls = 0
        var advCalls = 0
        val openLinks = mutableSetOf<Int>()
        val closedLinks = mutableListOf<Int>()

        override suspend fun openLink(mac: String, autoConnect: Boolean, timeoutMs: Long): FakeLink? {
            val attempt = ++openCalls
            if (autoConnect) autoCalls++ else directCalls++
            val id = nextId++
            openLinks += id
            return try {
                val ok = onOpen(mac, autoConnect, timeoutMs, attempt)
                if (ok) {
                    FakeLink(id, autoConnect)
                } else {
                    openLinks -= id
                    closedLinks += id
                    null
                }
            } catch (t: Throwable) {
                openLinks -= id
                closedLinks += id
                throw t
            }
        }

        override suspend fun waitForAdvertisement(mac: String, timeoutMs: Long): Boolean {
            advCalls++
            return onWaitAdv(mac, timeoutMs)
        }

        override suspend fun attach(mac: String, link: FakeLink): FakeAttached? {
            return onAttach(mac, link)
        }

        override fun closeLink(link: FakeLink) {
            openLinks -= link.id
            closedLinks += link.id
        }
    }

    @Test
    fun `succeeds immediately on first direct attempt with zero scans and zero leaks`() = runTest {
        val ops = FakeOps(onOpen = { _, auto, _, _ -> !auto })
        val closedAttached = mutableListOf<Int>()
        val establisher = BleLinkEstablisher(ops, closeAttached = { closedAttached += it.id })

        val result = establisher.establish("AA:BB:CC:DD:EE:FF")

        assertEquals(1, result.id)
        assertEquals(1, ops.directCalls)
        assertEquals(0, ops.autoCalls)
        assertEquals(0, ops.advCalls)
        assertTrue("Probe link must be released after attach", ops.openLinks.isEmpty())
        assertTrue(closedAttached.isEmpty())
    }

    @Test
    fun `retries direct attempt after transient failure and succeeds on second try`() = runTest {
        val ops = FakeOps(onOpen = { _, auto, _, attempt -> !auto && attempt == 2 })
        val establisher = BleLinkEstablisher(
            ops = ops,
            closeAttached = {},
            config = BleLinkEstablisher.Config(directAttemptsPerCycle = 2)
        )

        val result = establisher.establish("AA:BB:CC:DD:EE:FF")

        assertEquals(2, result.id)
        assertEquals(2, ops.directCalls)
        assertEquals(0, ops.advCalls)
        assertTrue(ops.openLinks.isEmpty())
    }

    @Test
    fun `advertisement during wait window cancels auto-connect cleanly and connects directly`() = runTest {
        val ops = FakeOps(
            onOpen = { _, auto, _, attempt ->
                if (auto) {
                    delay(20_000L) // Would time out later, should be cancelled by adv.
                    false
                } else {
                    // Fail first direct attempt, succeed on the direct retry triggered by advertisement.
                    attempt >= 3
                }
            },
            onWaitAdv = { _, _ ->
                delay(500L)
                true
            }
        )
        val establisher = BleLinkEstablisher(ops, closeAttached = {})

        val result = establisher.establish("AA:BB:CC:DD:EE:FF")

        assertEquals(3, result.id)
        assertEquals(2, ops.directCalls)
        assertEquals(1, ops.autoCalls)
        assertEquals(1, ops.advCalls)
        assertTrue("All probes (including cancelled autoConnect) must be closed", ops.openLinks.isEmpty())
    }

    @Test
    fun `auto-connect winning wait window attaches immediately and releases probe`() = runTest {
        val ops = FakeOps(
            onOpen = { _, auto, _, _ ->
                if (auto) {
                    delay(1_000L)
                    true
                } else {
                    false
                }
            },
            onWaitAdv = { _, _ ->
                delay(20_000L)
                false
            }
        )
        val establisher = BleLinkEstablisher(ops, closeAttached = {})

        val result = establisher.establish("AA:BB:CC:DD:EE:FF")

        assertEquals(2, result.id)
        assertEquals(1, ops.directCalls)
        assertEquals(1, ops.autoCalls)
        assertTrue(ops.openLinks.isEmpty())
    }

    @Test
    fun `cancelling establish mid-wait leaves zero leaked probes`() = runTest {
        val ops = FakeOps(
            onOpen = { _, auto, _, _ ->
                if (auto) {
                    delay(25_000L)
                    false
                } else {
                    false
                }
            },
            onWaitAdv = { _, _ ->
                delay(25_000L)
                false
            }
        )
        val closedAttached = mutableListOf<Int>()
        val establisher = BleLinkEstablisher(ops, closeAttached = { closedAttached += it.id })

        val job = async { establisher.establish("AA:BB:CC:DD:EE:FF") }
        advanceTimeBy(1_000L)
        runCurrent()
        job.cancel()
        runCurrent()

        assertTrue("Cancelled wait must not leak probes", ops.openLinks.isEmpty())
        assertTrue(closedAttached.isEmpty())
    }

    @Test
    fun `enters wait window immediately with zero backoff after single direct failure`() = runTest {
        var waitEnteredAtMs = -1L
        val ops = FakeOps(
            onOpen = { _, auto, _, _ -> auto },
            onWaitAdv = { _, _ ->
                waitEnteredAtMs = testScheduler.currentTime
                delay(500L)
                false
            }
        )
        val establisher = BleLinkEstablisher(ops, closeAttached = {})

        val result = establisher.establish("AA:BB:CC:DD:EE:FF")

        assertEquals(2, result.id)
        assertEquals(0L, waitEnteredAtMs)
    }

    @Test
    fun `propagates FBluetoothDisabledException immediately without retrying`() = runTest {
        val ops = FakeOps(
            onOpen = { _, _, _, _ -> throw FBluetoothDisabledException() }
        )
        val establisher = BleLinkEstablisher(ops, closeAttached = {})

        val error = runCatching { establisher.establish("AA:BB:CC:DD:EE:FF") }.exceptionOrNull()

        assertTrue(error is FBluetoothDisabledException)
        assertEquals(1, ops.directCalls)
        assertEquals(0, ops.autoCalls)
        assertTrue(ops.openLinks.isEmpty())
    }
}
