package com.flipperdevices.bridge.synchronization.impl.repository.flipper

import com.flipperdevices.bridge.connection.feature.storage.api.fm.FFileStorageMD5Api
import com.flipperdevices.bridge.connection.feature.storage.api.fm.FListingStorageApi
import com.flipperdevices.bridge.connection.feature.storage.api.model.FileType
import com.flipperdevices.bridge.connection.feature.storage.api.model.ListingItemWithHash
import com.flipperdevices.bridge.dao.api.model.FlipperFilePath
import com.flipperdevices.bridge.dao.api.model.FlipperFileType
import com.flipperdevices.bridge.dao.api.model.FlipperKeyType
import com.flipperdevices.bridge.synchronization.impl.di.TaskGraph
import com.flipperdevices.bridge.synchronization.impl.model.KeyWithHash
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.debug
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.io.path.Path

const val SIZE_BYTES_LIMIT = 10 * 1024 * 1024 // 10MiB
private const val LS_WITH_MD5_TIMEOUT_MS = 12_000L
private const val PER_FILE_MD5_TIMEOUT_MS = 4_000L
private const val FALLBACK_MD5_CONCURRENCY = 4

interface FlipperHashRepository {
    data class HashesProgressDetail(
        val keyType: FlipperKeyType
    ) : DetailedProgressListener.Detail

    suspend fun getHashesForType(
        keyType: FlipperKeyType,
        tracker: DetailedProgressWrapperTracker
    ): List<KeyWithHash>
}

@ContributesBinding(TaskGraph::class, binding<FlipperHashRepository>())
class FlipperHashRepositoryImpl @Inject constructor(
    private val flipperStorageApi: FListingStorageApi,
    private val md5Api: FFileStorageMD5Api
) : FlipperHashRepository, LogTagProvider {
    override val TAG = "HashRepository"

    override suspend fun getHashesForType(
        keyType: FlipperKeyType,
        tracker: DetailedProgressWrapperTracker
    ): List<KeyWithHash> {
        tracker.onProgress(
            current = 0f,
            detail = FlipperHashRepository.HashesProgressDetail(keyType)
        )

        val fileTypePath = Path("/ext/").resolve(keyType.flipperDir).toString()
        val md5Result = withTimeoutOrNull(LS_WITH_MD5_TIMEOUT_MS) {
            flipperStorageApi.lsWithMd5(fileTypePath)
                .onFailure { error(it) { "#getHashesForType could not get directories" } }
        }
        val files = when {
            md5Result == null -> getHashesFallback(fileTypePath, keyType)
            else -> md5Result.getOrNull().orEmpty()
        }
        info { "Receive ${files.size} files" }
        tracker.onProgress(
            current = 1f,
            detail = FlipperHashRepository.HashesProgressDetail(keyType)
        )
        return files.filter { isValidFile(it, keyType) }.map {
            KeyWithHash(keyPath = FlipperFilePath(keyType.flipperDir, it.fileName), hash = it.md5)
        }
    }

    private suspend fun getHashesFallback(
        fileTypePath: String,
        keyType: FlipperKeyType
    ): List<ListingItemWithHash> = coroutineScope {
        info { "MD5 listing timeout, fallback to concurrent listing + per-file md5 for $fileTypePath" }
        val candidates = flipperStorageApi.ls(fileTypePath).getOrThrow().mapNotNull { item ->
            val file = ListingItemWithHash(
                fileName = item.fileName,
                md5 = "",
                size = item.size,
                fileType = item.fileType
            )
            if (isValidFile(file, keyType)) file else null
        }
        val semaphore = Semaphore(FALLBACK_MD5_CONCURRENCY)
        candidates.map { file ->
            async {
                semaphore.withPermit {
                    val md5 = withTimeoutOrNull(PER_FILE_MD5_TIMEOUT_MS) {
                        md5Api.md5("$fileTypePath/${file.fileName}").getOrNull()
                    }
                    if (md5.isNullOrBlank()) null else file.copy(md5 = md5)
                }
            }
        }.awaitAll().filterNotNull()
    }

    private fun isValidFile(nameWithHash: ListingItemWithHash, requestedType: FlipperKeyType): Boolean {
        if (nameWithHash.fileType != FileType.FILE) {
            debug {
                "File ${nameWithHash.fileName} is not file. This is folder. Ignore it"
            }
            return false
        }
        if (nameWithHash.size > SIZE_BYTES_LIMIT) {
            debug {
                "File ${nameWithHash.fileName} skip," +
                    " because current size limit is $SIZE_BYTES_LIMIT, " +
                    "but file size is ${nameWithHash.size}"
            }
            return false
        }
        if (nameWithHash.fileName.startsWith(".")) {
            debug {
                "File ${nameWithHash.fileName} skip, because it starts with dot"
            }
            return false
        }
        val extension = nameWithHash.fileName.substringAfterLast(".")

        if (FlipperFileType.getByExtension(extension) == FlipperFileType.SHADOW_NFC &&
            requestedType == FlipperKeyType.NFC
        ) {
            return true
        }
        if (FlipperFileType.getByExtension(extension) == FlipperFileType.UI_INFRARED &&
            requestedType == FlipperKeyType.INFRARED
        ) {
            return true
        }
        val fileTypeByExtension = FlipperKeyType.getByExtension(extension)
        if (fileTypeByExtension == null) {
            debug {
                "File ${nameWithHash.fileName} skip, because we don't support this file extension ($extension)"
            }
            return false
        }
        if (fileTypeByExtension != requestedType) {
            debug {
                "File ${nameWithHash.fileName} skip, because folder type ($requestedType) " +
                    "and extension type ($fileTypeByExtension) is not equals"
            }
            return false
        }
        return true
    }
}
