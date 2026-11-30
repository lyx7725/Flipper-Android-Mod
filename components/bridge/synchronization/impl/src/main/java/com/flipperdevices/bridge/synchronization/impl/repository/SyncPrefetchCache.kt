package com.flipperdevices.bridge.synchronization.impl.repository

import com.flipperdevices.bridge.dao.api.model.FlipperKey
import com.flipperdevices.bridge.dao.api.model.FlipperKeyType
import com.flipperdevices.bridge.synchronization.impl.di.TaskGraph
import com.flipperdevices.bridge.synchronization.impl.model.KeyWithHash
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.util.concurrent.ConcurrentHashMap

/**
 * Task-scoped cache shared between [KeysSynchronizationImpl] and [FolderKeySynchronizationImpl]
 * so Android Room queries, Android file MD5 calculations, and concurrently-prefetched Flipper
 * MD5 listings are never computed twice during a single synchronization pass.
 */
@SingleIn(TaskGraph::class)
class SyncPrefetchCache @Inject constructor() {
    data class FolderSnapshot(
        val androidKeys: List<FlipperKey>,
        val androidHashes: List<KeyWithHash>,
        val flipperHashes: List<KeyWithHash>? = null
    )

    private val folders = ConcurrentHashMap<FlipperKeyType, FolderSnapshot>()

    fun putAndroid(
        type: FlipperKeyType,
        keys: List<FlipperKey>,
        hashes: List<KeyWithHash>
    ) {
        folders[type] = FolderSnapshot(androidKeys = keys, androidHashes = hashes)
    }

    fun putFlipperHashes(type: FlipperKeyType, hashes: List<KeyWithHash>) {
        folders.computeIfPresent(type) { _, existing ->
            existing.copy(flipperHashes = hashes)
        }
    }

    fun consume(type: FlipperKeyType): FolderSnapshot? = folders.remove(type)
}
