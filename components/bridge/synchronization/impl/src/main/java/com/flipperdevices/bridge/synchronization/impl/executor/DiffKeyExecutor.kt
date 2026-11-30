package com.flipperdevices.bridge.synchronization.impl.executor

import com.flipperdevices.bridge.dao.api.model.FlipperFilePath
import com.flipperdevices.bridge.dao.api.model.FlipperFileType
import com.flipperdevices.bridge.dao.api.model.FlipperKeyType
import com.flipperdevices.bridge.synchronization.impl.di.TaskGraph
import com.flipperdevices.bridge.synchronization.impl.model.KeyAction
import com.flipperdevices.bridge.synchronization.impl.model.KeyDiff
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.error
import com.flipperdevices.core.log.info
import com.flipperdevices.core.progress.DetailedProgressListener
import com.flipperdevices.core.progress.DetailedProgressWrapperTracker
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

private const val MAX_CONCURRENT_DOWNLOADS = 4
private const val MAX_CONCURRENT_UPLOADS = 2

interface DiffKeyExecutor {
    data class DiffProgressDetail(
        val fileName: String
    ) : DetailedProgressListener.Detail

    suspend fun executeBatch(
        source: AbstractKeyStorage,
        target: AbstractKeyStorage,
        diffs: List<KeyDiff>,
        tracker: DetailedProgressWrapperTracker
    ): List<KeyDiff>
}

/**
 * Pipelines key transfers using bounded concurrency so BLE RPC commands overlap cleanly
 * without waiting a full round-trip gap between consecutive files.
 */
@ContributesBinding(TaskGraph::class, binding<DiffKeyExecutor>())
class DiffKeyExecutorImpl @Inject constructor() : DiffKeyExecutor, LogTagProvider {
    override val TAG = "DiffKeyExecutor"

    override suspend fun executeBatch(
        source: AbstractKeyStorage,
        target: AbstractKeyStorage,
        diffs: List<KeyDiff>,
        tracker: DetailedProgressWrapperTracker
    ): List<KeyDiff> = coroutineScope {
        if (diffs.isEmpty()) return@coroutineScope emptyList()

        val sortedDiffs = diffs.sortedWith(
            compareBy(
                { it.newHash.keyPath.fileType },
                { it.action }
            )
        )
        val concurrency = if (target is FlipperKeyStorage) {
            MAX_CONCURRENT_UPLOADS
        } else {
            MAX_CONCURRENT_DOWNLOADS
        }
        val semaphore = Semaphore(concurrency)
        val completed = AtomicInteger(0)
        val total = sortedDiffs.size.toLong()

        sortedDiffs.map { diff ->
            async {
                semaphore.withPermit {
                    try {
                        info { "Execute $diff for $source to $target" }
                        execute(source, target, diff)
                        tracker.report(
                            completed.incrementAndGet().toLong(),
                            total,
                            DiffKeyExecutor.DiffProgressDetail(diff.newHash.keyPath.nameWithExtension)
                        )
                        diff
                    } catch (executeError: Exception) {
                        error(executeError) { "While apply diff $diff we have error" }
                        completed.incrementAndGet()
                        null
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun execute(
        source: AbstractKeyStorage,
        target: AbstractKeyStorage,
        diff: KeyDiff
    ) {
        val path = diff.newHash.keyPath
        val folder = when (path.fileType) {
            FlipperFileType.KEY -> {
                @Suppress("UnsafeCallOnNullableType")
                path.keyType!!.flipperDir
            }

            FlipperFileType.SHADOW_NFC -> FlipperKeyType.NFC.flipperDir
            FlipperFileType.UI_INFRARED -> FlipperKeyType.INFRARED.flipperDir
            FlipperFileType.OTHER -> error("Don't support file with this type")
        }
        val targetPath = FlipperFilePath(
            folder,
            path.nameWithExtension
        )

        when (diff.action) {
            KeyAction.ADD -> {
                val content = source.loadFile(path)
                target.saveFile(targetPath, content)
            }

            KeyAction.MODIFIED -> {
                val content = source.loadFile(path)
                target.modify(targetPath, content)
            }

            KeyAction.DELETED -> target.deleteFile(targetPath)
        }
    }
}
