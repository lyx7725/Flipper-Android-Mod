package com.flipperdevices.bridge.synchronization.impl.repository.flipper

import com.flipperdevices.bridge.connection.feature.storage.api.fm.FFileStorageMD5Api
import com.flipperdevices.bridge.connection.feature.storage.api.fm.FListingStorageApi
import com.flipperdevices.bridge.connection.feature.storage.api.model.FileType
import com.flipperdevices.bridge.connection.feature.storage.api.model.ListingItem
import com.flipperdevices.bridge.connection.feature.storage.api.model.ListingItemWithHash
import com.flipperdevices.bridge.dao.api.model.FlipperKeyType
import com.flipperdevices.core.progress.DetailedProgressWrapperTracker
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FlipperHashRepositoryTest {
    private val tracker = mockk<DetailedProgressWrapperTracker>(relaxed = true)

    @Test
    fun `fallback to listing and per-file md5 when md5 listing hangs`() = runTest {
        val listingApi = object : FListingStorageApi {
            override suspend fun ls(pathOnFlipper: String) = Result.success(
                listOf(ListingItem(fileName = "test.sub", fileType = FileType.FILE, size = 10))
            )

            override suspend fun lsWithMd5(pathOnFlipper: String): Result<List<ListingItemWithHash>> {
                awaitCancellation()
            }

            override suspend fun lsFlow(pathOnFlipper: String): Flow<Result<List<ListingItem>>> =
                flowOf(ls(pathOnFlipper))

            override suspend fun lsWithMd5Flow(
                pathOnFlipper: String
            ): Flow<Result<List<ListingItemWithHash>>> = flowOf(lsWithMd5(pathOnFlipper))
        }
        val md5Api = object : FFileStorageMD5Api {
            override suspend fun md5(path: String) = Result.success("fallback-hash")
        }

        val hashes = FlipperHashRepositoryImpl(listingApi, md5Api)
            .getHashesForType(FlipperKeyType.SUB_GHZ, tracker)

        assertEquals(1, hashes.size)
        assertEquals("test.sub", hashes.single().keyPath.nameWithExtension)
        assertEquals("fallback-hash", hashes.single().hash)
    }
}
