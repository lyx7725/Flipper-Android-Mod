package com.flipperdevices.info.impl.viewmodel

import android.content.Context
import androidx.datastore.core.DataStore
import com.flipperdevices.bridge.connection.orchestrator.api.FDeviceOrchestrator
import com.flipperdevices.bridge.connection.orchestrator.api.model.FDeviceConnectStatus
import com.flipperdevices.bridge.connection.service.api.FConnectionService
import com.flipperdevices.bridge.synchronization.api.SynchronizationApi
import com.flipperdevices.core.ktx.android.isBluetoothEnabled
import com.flipperdevices.core.ktx.android.observeBluetoothEnabledFlow
import com.flipperdevices.core.preference.pb.PairSettings
import com.flipperdevices.core.ui.lifecycle.DecomposeViewModel
import com.flipperdevices.info.impl.model.ConnectRequestState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import dev.zacsweers.metro.Inject

private const val CONNECT_WAIT_TIMEOUT_MS = 45_000L

class ConnectViewModel @Inject constructor(
    private val context: Context,
    private val synchronizationApi: SynchronizationApi,
    private val dataStoreFirstPair: DataStore<PairSettings>,
    private val fConnectionService: FConnectionService,
    private val orchestrator: FDeviceOrchestrator
) : DecomposeViewModel() {
    private val connectRequestState = MutableStateFlow(
        ConnectRequestState.NOT_REQUESTED
    )
    private val alreadyRequestConnect = AtomicBoolean(false)

    private val isConnectingState = combine(
        orchestrator.getState(),
        connectRequestState,
        context.observeBluetoothEnabledFlow()
    ) { status, request, btEnabled ->
        btEnabled && (
            status is FDeviceConnectStatus.Connecting ||
                status is FDeviceConnectStatus.Disconnecting ||
                request == ConnectRequestState.CONNECTING_AND_SYNCHRONIZING
            )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun getConnectRequestState(): StateFlow<ConnectRequestState> = connectRequestState

    fun isConnecting(): StateFlow<Boolean> = isConnectingState

    fun connectAndSynchronize() {
        if (!context.isBluetoothEnabled()) {
            return
        }
        if (!alreadyRequestConnect.compareAndSet(false, true)) {
            return
        }
        connectRequestState.update { ConnectRequestState.CONNECTING_AND_SYNCHRONIZING }
        viewModelScope.launch {
            try {
                fConnectionService.forceReconnect()
                val connected = withTimeoutOrNull(CONNECT_WAIT_TIMEOUT_MS) {
                    orchestrator.getState().first { it is FDeviceConnectStatus.Connected }
                }
                if (connected != null && !synchronizationApi.isSynchronizationRunning()) {
                    synchronizationApi.startSynchronization(force = true)
                }
            } finally {
                connectRequestState.update { ConnectRequestState.NOT_REQUESTED }
                alreadyRequestConnect.compareAndSet(true, false)
            }
        }
    }

    fun onDisconnect() {
        viewModelScope.launch {
            fConnectionService.disconnect(true)
        }
    }

    fun requestSynchronize() {
        synchronizationApi.startSynchronization(force = true)
    }

    fun forgetFlipper() {
        viewModelScope.launch {
            fConnectionService.forgetCurrentDevice()
            dataStoreFirstPair.updateData {
                it.copy(
                    device_name = "",
                    device_id = ""
                )
            }
        }
    }
}
