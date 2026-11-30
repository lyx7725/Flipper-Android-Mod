package com.flipperdevices.bridge.synchronization.impl.executor

import com.flipperdevices.bridge.dao.api.model.FlipperFilePath
import com.flipperdevices.bridge.dao.api.model.FlipperKeyContent
import com.flipperdevices.bridge.synchronization.impl.model.DiffSource
import com.flipperdevices.bridge.synchronization.impl.model.KeyAction
import com.flipperdevices.bridge.synchronization.impl.model.KeyDiff
import com.flipperdevices.bridge.synchronization.impl.model.KeyWithHash
import com.flipperdevices.bridge.synchronization.impl.utils.detailedProgressWrapperTrackerStub
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class DiffKeyExecutorTest {

    private class FakeStorage(
        private val delayMs: Long = 100L,
        private val failNames: Set<String> = emptySet()
    ) : AbstractKeyStorage {
        val activeCount = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val savedPaths: MutableList<FlipperFilePath> = java.util.Collections.synchronizedList(mutableListOf())

        override suspend fun loadFile(filePath: FlipperFilePath): FlipperKeyContent {
            val active = activeCount.incrementAndGet()
            maxConcurrent.updateAndGet { maxOf(it, active) }
            try {
                delay(delayMs)
                if (filePath.nameWithExtension in failNames) {
                    throw IllegalStateException("Simulated IO failure for ${filePath.nameWithExtension}")
                }
                return FlipperKeyContent.RawData(filePath.nameWithExtension.toByteArray())
            } finally {
                activeCount.decrementAndGet()
            }
        }

        override suspend fun saveFile(filePath: FlipperFilePath, keyContent: FlipperKeyContent) {
            savedPaths += filePath
        }

        override suspend fun modify(filePath: FlipperFilePath, newContent: FlipperKeyContent) {
            saveFile(filePath, newContent)
        }

        override suspend fun deleteFile(filePath: FlipperFilePath) = Unit
    }

    @Test
    fun `downloads run concurrently up to 4 at once and isolate individual failures`() = runTest {
        val source = FakeStorage(delayMs = 100L, failNames = setOf("bad.nfc"))
        val target = FakeStorage(delayMs = 0L)
        val executor = DiffKeyExecutorImpl()

        val diffs = listOf("a.nfc", "b.nfc", "bad.nfc", "d.nfc").map { name ->
            KeyDiff(
                newHash = KeyWithHash(FlipperFilePath("nfc", name), "hash-$name"),
                action = KeyAction.ADD,
                source = DiffSource.FLIPPER
            )
        }

        val start = currentTime
        val applied = executor.executeBatch(
            source = source,
            target = target,
            diffs = diffs,
            tracker = detailedProgressWrapperTrackerStub()
        )
        val elapsed = currentTime - start

        // 4 files with 100ms delay each run concurrently -> ~100ms total instead of 400ms.
        assertEquals(100L, elapsed)
        assertTrue(source.maxConcurrent.get() >= 2)
        assertEquals(3, applied.size)
        assertEquals(3, target.savedPaths.size)
    }
}
