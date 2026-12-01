package com.flipperdevices.info.impl.viewmodel

import com.flipperdevices.bridge.connection.feature.protocolversion.api.FVersionFeatureApi
import com.flipperdevices.bridge.connection.feature.protocolversion.model.FlipperSupportedState
import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureProvider
import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureStatus
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FirmwareUpdateViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `null version supported state does not flash deprecated flipper`(): Unit = runBlocking {
        val supportedStateFlow = MutableStateFlow<FlipperSupportedState?>(null)
        val versionApi = mockk<FVersionFeatureApi>()
        every { versionApi.getSupportedStateFlow() } returns supportedStateFlow

        val featureProvider = mockk<FFeatureProvider>()
        every {
            featureProvider.get(FVersionFeatureApi::class)
        } returns MutableStateFlow<FFeatureStatus<FVersionFeatureApi>>(
            FFeatureStatus.Supported(versionApi)
        )

        val viewModel = FirmwareUpdateViewModel(featureProvider)
        val stateFlow = viewModel.getState()

        delay(50)
        assertEquals(FlipperSupportedState.READY, stateFlow.value)

        supportedStateFlow.value = FlipperSupportedState.DEPRECATED_FLIPPER
        withTimeout(2_000L) {
            stateFlow.first { it == FlipperSupportedState.DEPRECATED_FLIPPER }
        }

        supportedStateFlow.value = FlipperSupportedState.READY
        withTimeout(2_000L) {
            stateFlow.first { it == FlipperSupportedState.READY }
        }
    }
}
