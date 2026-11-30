package com.flipperdevices.bridge.synchronization.impl.repository

import com.flipperdevices.bridge.dao.api.delegates.key.SimpleKeyApi
import com.flipperdevices.bridge.dao.api.model.FlipperKeyType
import com.flipperdevices.bridge.synchronization.impl.di.TaskGraph
import com.flipperdevices.bridge.synchronization.impl.model.DiffSource
import com.flipperdevices.bridge.synchronization.impl.model.KeyWithHash
import com.flipperdevices.bridge.synchronization.impl.repository.android.AndroidHashRepository
import com.flipperdevices.bridge.synchronization.impl.repository.flipper.FlipperHashRepository
import com.flipperdevices.bridge.synchronization.impl.repository.flipper.TimestampSynchronizationChecker
import com.flipperdevices.bridge.synchronization.impl.repository.manifest.ManifestRepository
import com.flipperdevices.bridge.synchronization.impl.repository.manifest.ManifestTimestampRepository
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.info
import com.flipperdevices.core.progress.DetailedProgressWrapperTracker
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

interface KeysSynchronization {
    /**
     * @return keys changed
     */
    suspend fun syncKeys(
        progressTracker: DetailedProgressWrapperTracker
    ): Int
}

private const val PERCENT_FETCH_TIMESTAMP = 0.1f
private const val PERCENT_PREFETCH_HASHES = 0.25f
private const val SYNC_FOLDER_TIMEOUT_MS = 30_000L
private const val PREFETCH_HASHES_TIMEOUT_MS = 20_000L

@ContributesBinding(TaskGraph::class, binding<KeysSynchronization>())
class KeysSynchronizationImpl(
    private val folderKeySynchronization: FolderKeySynchronization,
    private val timestampSynchronizationChecker: TimestampSynchronizationChecker,
    private val manifestTimestampRepository: ManifestTimestampRepository,
    private val manifestRepository: ManifestRepository,
    private val androidHashRepository: AndroidHashRepository,
    private val simpleKeyApi: SimpleKeyApi
) : KeysSynchronization, LogTagProvider {

    private var flipperHashRepository: FlipperHashRepository? = null
    private var prefetchCache: SyncPrefetchCache? = null

    @Inject
    constructor(
        folderKeySynchronization: FolderKeySynchronization,
        timestampSynchronizationChecker: TimestampSynchronizationChecker,
        manifestTimestampRepository: ManifestTimestampRepository,
        manifestRepository: ManifestRepository,
        androidHashRepository: AndroidHashRepository,
        simpleKeyApi: SimpleKeyApi,
        flipperHashRepository: FlipperHashRepository,
        prefetchCache: SyncPrefetchCache
    ) : this(
        folderKeySynchronization = folderKeySynchronization,
        timestampSynchronizationChecker = timestampSynchronizationChecker,
        manifestTimestampRepository = manifestTimestampRepository,
        manifestRepository = manifestRepository,
        androidHashRepository = androidHashRepository,
        simpleKeyApi = simpleKeyApi
    ) {
        this.flipperHashRepository = flipperHashRepository
        this.prefetchCache = prefetchCache
    }

    override val TAG = "KeysSynchronization"

    override suspend fun syncKeys(
        progressTracker: DetailedProgressWrapperTracker
    ): Int = coroutineScope {
        val types = FlipperKeyType.entries.toTypedArray()

        val typesUpdateTimestamps = timestampSynchronizationChecker.fetchFoldersTimestamp(
            types,
            DetailedProgressWrapperTracker(
                min = 0f,
                max = PERCENT_FETCH_TIMESTAMP,
                progressListener = progressTracker
            )
        )

        val typesToUpdates = typesUpdateTimestamps.entries.map { (type, timestamp) ->
            async {
                val keys = simpleKeyApi.getExistKeys(type)
                val hashes = androidHashRepository.getHashes(keys)
                prefetchCache?.putAndroid(type, keys, hashes)
                if (isNeedUpdate(type, timestamp, hashes)) type to timestamp else null
            }
        }.awaitAll().filterNotNull().toMap()
        if (typesToUpdates.isEmpty()) {
            return@coroutineScope -1
        }

        val flipperHashesRepo = flipperHashRepository
        val cache = prefetchCache
        val canPrefetchFlipperHashes = flipperHashesRepo != null && cache != null
        if (canPrefetchFlipperHashes) {
            val hashTracker = DetailedProgressWrapperTracker(
                min = PERCENT_FETCH_TIMESTAMP,
                max = PERCENT_PREFETCH_HASHES,
                progressListener = progressTracker
            )
            typesToUpdates.keys.map { type ->
                async {
                    val hashes = withTimeoutOrNull(PREFETCH_HASHES_TIMEOUT_MS) {
                        flipperHashesRepo.getHashesForType(type, hashTracker)
                    }
                    if (hashes != null) {
                        cache.putFlipperHashes(type, hashes)
                    }
                }
            }.awaitAll()
        }

        val startPercent = if (canPrefetchFlipperHashes) {
            PERCENT_PREFETCH_HASHES
        } else {
            PERCENT_FETCH_TIMESTAMP
        }
        val percentForOneType = (1.0f - startPercent) / typesToUpdates.size
        var currentMinPercent = startPercent
        var keysChanged = 0

        typesToUpdates.forEach { (type, timestamp) ->
            val typeChanged = withTimeoutOrNull(SYNC_FOLDER_TIMEOUT_MS) {
                folderKeySynchronization.syncFolder(
                    type,
                    DetailedProgressWrapperTracker(
                        min = currentMinPercent,
                        max = currentMinPercent + percentForOneType,
                        progressListener = progressTracker
                    )
                )
            }
            if (typeChanged == null) {
                info { "Synchronization of $type timed out, skip it without advancing timestamp" }
            } else {
                keysChanged += typeChanged
                if (timestamp != null) {
                    manifestTimestampRepository.setTimestampForType(type, timestamp)
                }
            }
            currentMinPercent += percentForOneType
        }
        keysChanged
    }

    private suspend fun isNeedUpdate(
        type: FlipperKeyType,
        lastFolderUpdate: Long?,
        hashes: List<KeyWithHash>
    ): Boolean {
        val changedKeysOnAndroid = manifestRepository.compareFolderKeysWithManifest(
            folder = type.flipperDir,
            keys = hashes,
            diffSource = DiffSource.ANDROID
        )

        if (changedKeysOnAndroid.isNotEmpty()) {
            return true
        }

        if (lastFolderUpdate == null) {
            return true
        }

        if (manifestTimestampRepository.isUpdateRequired(type, lastFolderUpdate)) {
            return true
        }

        return false
    }
}
