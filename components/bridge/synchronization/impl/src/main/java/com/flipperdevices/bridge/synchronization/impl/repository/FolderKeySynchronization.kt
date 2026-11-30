package com.flipperdevices.bridge.synchronization.impl.repository

import com.flipperdevices.bridge.dao.api.delegates.key.SimpleKeyApi
import com.flipperdevices.bridge.dao.api.model.FlipperKeyType
import com.flipperdevices.bridge.synchronization.impl.di.TaskGraph
import com.flipperdevices.bridge.synchronization.impl.model.DiffSource
import com.flipperdevices.bridge.synchronization.impl.repository.android.AndroidHashRepository
import com.flipperdevices.bridge.synchronization.impl.repository.android.SynchronizationStateRepository
import com.flipperdevices.bridge.synchronization.impl.repository.flipper.FlipperHashRepository
import com.flipperdevices.bridge.synchronization.impl.repository.manifest.ManifestChangeExecutor
import com.flipperdevices.bridge.synchronization.impl.repository.manifest.ManifestRepository
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.info
import com.flipperdevices.core.progress.DetailedProgressWrapperTracker
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding

interface FolderKeySynchronization {
    suspend fun syncFolder(
        flipperKeyType: FlipperKeyType,
        tracker: DetailedProgressWrapperTracker
    ): Int
}

@ContributesBinding(TaskGraph::class, binding<FolderKeySynchronization>())
class FolderKeySynchronizationImpl @Inject constructor(
    private val androidHashRepository: AndroidHashRepository,
    private val flipperHashRepository: FlipperHashRepository,
    private val manifestRepository: ManifestRepository,
    private val synchronizationRepository: SynchronizationStateRepository,
    private val simpleKeyApi: SimpleKeyApi,
    private val keyDiffApplier: KeyDiffApplier,
    private val prefetchCache: SyncPrefetchCache
) : FolderKeySynchronization, LogTagProvider {

    constructor(
        androidHashRepository: AndroidHashRepository,
        flipperHashRepository: FlipperHashRepository,
        manifestRepository: ManifestRepository,
        synchronizationRepository: SynchronizationStateRepository,
        simpleKeyApi: SimpleKeyApi,
        keyDiffApplier: KeyDiffApplier
    ) : this(
        androidHashRepository = androidHashRepository,
        flipperHashRepository = flipperHashRepository,
        manifestRepository = manifestRepository,
        synchronizationRepository = synchronizationRepository,
        simpleKeyApi = simpleKeyApi,
        keyDiffApplier = keyDiffApplier,
        prefetchCache = SyncPrefetchCache()
    )

    override val TAG = "FolderKeySynchronization"

    override suspend fun syncFolder(
        flipperKeyType: FlipperKeyType,
        tracker: DetailedProgressWrapperTracker
    ): Int {
        info { "Start synchronize $flipperKeyType" }
        val cached = prefetchCache.consume(flipperKeyType)
        val androidKeys = cached?.androidKeys ?: simpleKeyApi.getExistKeys(flipperKeyType)
        val androidHashes = cached?.androidHashes ?: androidHashRepository.getHashes(androidKeys)
        info { "Finish receive hashes from Android for $flipperKeyType: ${androidHashes.size} keys" }
        val flipperHashes = cached?.flipperHashes ?: flipperHashRepository.getHashesForType(
            flipperKeyType,
            DetailedProgressWrapperTracker(
                min = 0f,
                max = 0.5f,
                progressListener = tracker
            )
        )
        info { "Finish receive hashes from Flipper for $flipperKeyType: ${flipperHashes.size} keys" }

        val diffWithAndroid = manifestRepository.compareFolderKeysWithManifest(
            folder = flipperKeyType.flipperDir,
            keys = androidHashes,
            diffSource = DiffSource.ANDROID
        )
        info { "Diff with manifest for android $flipperKeyType: $diffWithAndroid" }
        val diffWithFlipper = manifestRepository.compareFolderKeysWithManifest(
            folder = flipperKeyType.flipperDir,
            keys = flipperHashes,
            diffSource = DiffSource.FLIPPER
        )
        info { "Diff with manifest for flipper $flipperKeyType: $diffWithFlipper" }

        keyDiffApplier.applyDiffs(
            diffWithFlipper = diffWithFlipper,
            diffWithAndroid = diffWithAndroid,
            tracker = DetailedProgressWrapperTracker(
                min = 0.5f,
                max = 1f,
                progressListener = tracker
            )
        )

        manifestRepository.updateManifest(
            folder = flipperKeyType.flipperDir,
            keys = ManifestChangeExecutor.applyChanges(
                source = androidHashes,
                diffs = diffWithFlipper
            )
        )

        synchronizationRepository.markAsSynchronized(androidKeys)
        return diffWithAndroid.size + diffWithFlipper.size
    }
}
