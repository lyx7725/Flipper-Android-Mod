package com.flipperdevices.bridge.connection.service.impl

import com.flipperdevices.bridge.connection.config.api.FDevicePersistedStorage
import com.flipperdevices.bridge.connection.orchestrator.api.FDeviceOrchestrator
import com.flipperdevices.bridge.connection.orchestrator.api.model.DisconnectStatus
import com.flipperdevices.bridge.connection.orchestrator.api.model.FDeviceConnectStatus
import com.flipperdevices.bridge.connection.service.api.FConnectionService
import com.flipperdevices.core.di.AppGraph
import com.flipperdevices.core.ktx.jre.FlipperDispatchers
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.warn
import dev.zacsweers.metro.ContributesBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding

private data class ConnectionControl(
    val isForceDisconnected: Boolean = false,
    val reconnectRequest: Long = 0L
)

@SingleIn(AppGraph::class)
@ContributesBinding(AppGraph::class, binding<FConnectionService>())
class FConnectionServiceImpl @Inject constructor(
    private val orchestrator: FDeviceOrchestrator,
    private val fDevicePersistedStorage: FDevicePersistedStorage
) : FConnectionService, LogTagProvider {
    override val TAG: String = "FConnectionService"

    private val scope = CoroutineScope(SupervisorJob() + FlipperDispatchers.workStealingDispatcher)
    private val mutex = Mutex()
    private val connectionControl = MutableStateFlow(ConnectionControl())

    private fun getBrokenConnectionReconnectJob(scope: CoroutineScope): Job {
        return orchestrator.getState()
            .onEach { status ->
                if (status !is FDeviceConnectStatus.Disconnected) return@onEach
                when (status.reason) {
                    DisconnectStatus.NOT_INITIALIZED,
                    DisconnectStatus.BLUETOOTH_DISABLED -> return@onEach

                    DisconnectStatus.REPORTED_BY_TRANSPORT -> Unit
                    DisconnectStatus.ERROR_UNKNOWN -> Unit
                }
                if (connectionControl.first().isForceDisconnected) return@onEach
                val currentDevice = status.device ?: return@onEach
                // Brief settle delay avoids GATT 133 collisions and Android's 5-connects/30s throttle.
                delay(RECONNECT_SETTLE_DELAY_MS)
                if (connectionControl.first().isForceDisconnected) return@onEach
                if (orchestrator.getState().value !is FDeviceConnectStatus.Disconnected) return@onEach
                orchestrator.connect(currentDevice)
            }.launchIn(scope)
    }

    private fun getConnectionJob(scope: CoroutineScope): Job {
        return combine(
            flow = fDevicePersistedStorage.getCurrentDevice().distinctUntilChanged(),
            flow2 = connectionControl,
            transform = { currentDevice, control ->
                when {
                    control.isForceDisconnected -> orchestrator.disconnectCurrent()
                    currentDevice == null -> orchestrator.disconnectCurrent()
                    else -> orchestrator.connect(currentDevice)
                }
            }
        ).launchIn(scope)
    }

    override fun onApplicationInit() {
        scope.launch {
            if (mutex.isLocked) {
                warn { "#onApplicationInit tried to init connection service again" }
                return@launch
            }
            mutex.withLock {
                val brokenConnectionReconnectJob = getBrokenConnectionReconnectJob(this)
                val connectionJob = getConnectionJob(this)
                connectionJob.join()
                brokenConnectionReconnectJob.join()
            }
        }
    }

    override fun forceReconnect() {
        scope.launch {
            connectionControl.update {
                it.copy(
                    isForceDisconnected = false,
                    reconnectRequest = it.reconnectRequest + 1
                )
            }
        }
    }

    override fun disconnect(force: Boolean) {
        scope.launch {
            connectionControl.update {
                it.copy(
                    isForceDisconnected = force,
                    reconnectRequest = it.reconnectRequest + 1
                )
            }
        }
    }

    override fun forgetCurrentDevice() {
        scope.launch {
            fDevicePersistedStorage.getCurrentDevice()
                .first()
                ?.let { currentDevice ->
                    fDevicePersistedStorage.removeDevice(currentDevice.uniqueId)
                }
        }
    }

    override fun connectIfNotForceDisconnect() {
        scope.launch {
            if (connectionControl.first().isForceDisconnected) return@launch
            val currentStatus = orchestrator.getState().value
            if (currentStatus is FDeviceConnectStatus.Connected ||
                currentStatus is FDeviceConnectStatus.Connecting
            ) {
                return@launch
            }
            val currentDevice = fDevicePersistedStorage.getCurrentDevice()
                .first()
                ?: return@launch
            orchestrator.connect(currentDevice)
        }
    }

    private companion object {
        const val RECONNECT_SETTLE_DELAY_MS = 100L
    }
}
