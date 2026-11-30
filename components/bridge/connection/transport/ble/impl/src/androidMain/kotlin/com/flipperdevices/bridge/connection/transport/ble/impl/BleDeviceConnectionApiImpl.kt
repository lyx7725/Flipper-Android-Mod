package com.flipperdevices.bridge.connection.transport.ble.impl

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.flipperdevices.bridge.connection.transport.ble.api.BleDeviceConnectionApi
import com.flipperdevices.bridge.connection.transport.ble.api.FBleApi
import com.flipperdevices.bridge.connection.transport.ble.api.FBleDeviceConnectionConfig
import com.flipperdevices.bridge.connection.transport.ble.impl.api.FBleApiImpl
import com.flipperdevices.bridge.connection.transport.ble.impl.api.FBleApiWithSerialFactory
import com.flipperdevices.bridge.connection.transport.ble.impl.model.BLEConnectionPermissionException
import com.flipperdevices.bridge.connection.transport.ble.impl.model.FailedConnectToDeviceException
import com.flipperdevices.bridge.connection.transport.ble.impl.utils.BLEConnectionDeviceHelper
import com.flipperdevices.bridge.connection.transport.ble.impl.utils.BleConstants
import com.flipperdevices.bridge.connection.transport.common.api.FInternalTransportConnectionStatus
import com.flipperdevices.bridge.connection.transport.common.api.FTransportConnectionStatusListener
import com.flipperdevices.bridge.connection.transport.common.api.exception.FBluetoothDisabledException
import com.flipperdevices.core.ktx.android.isBluetoothEnabled
import com.flipperdevices.core.ktx.android.observeBluetoothEnabledFlow
import com.flipperdevices.core.log.info
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import no.nordicsemi.android.kotlin.ble.core.data.BleGattConnectionPriority
import no.nordicsemi.android.kotlin.ble.core.data.BondState

class BleDeviceConnectionApiImpl(
    private val context: Context,
    private val bleApiWithSerialFactory: FBleApiWithSerialFactory,
    private val connectionHelper: BLEConnectionDeviceHelper
) : BleDeviceConnectionApi {

    override suspend fun connect(
        scope: CoroutineScope,
        config: FBleDeviceConnectionConfig,
        listener: FTransportConnectionStatusListener
    ): Result<FBleApi> = runCatching {
        return@runCatching connectUnsafe(scope, config, listener)
    }

    private suspend fun connectUnsafe(
        scope: CoroutineScope,
        config: FBleDeviceConnectionConfig,
        listener: FTransportConnectionStatusListener
    ): FBleApi {
        val hasPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
        if (!hasPermission) {
            throw BLEConnectionPermissionException()
        }
        if (!context.isBluetoothEnabled()) {
            throw FBluetoothDisabledException()
        }
        listener.onStatusUpdate(FInternalTransportConnectionStatus.Connecting)
        info { "Establishing BLE link to ${config.macAddress}..." }
        // Keeps retrying until linked, cancelled, or Bluetooth is turned off.
        val device = coroutineScope {
            val btDisabledJob = async {
                context.observeBluetoothEnabledFlow().first { enabled -> !enabled }
            }
            val connectJob = async {
                connectionHelper.acceleratedBleConnect(
                    context = context,
                    macAddress = config.macAddress,
                    scope = scope
                )
            }
            select {
                connectJob.onAwait { gatt ->
                    btDisabledJob.cancel()
                    gatt
                }
                btDisabledJob.onAwait {
                    connectJob.cancel()
                    throw FBluetoothDisabledException()
                }
            }
        }
        info { "BLE link established" }
        try {
            if (!device.isConnected) {
                info { "Device failed to connect, so throw exception" }
                throw FailedConnectToDeviceException()
            }
            // Request low-interval BLE connection priority (7.5-15ms) upfront so bonding,
            // MTU negotiation, service discovery, and RPC run at peak speed.
            runCatching {
                device.requestConnectionPriority(BleGattConnectionPriority.HIGH)
            }

            // Skip Nordic's unconditional 2,000ms waitForBonding delay when already bonded.
            if (device.bondState.value != BondState.BONDED) {
                listener.onStatusUpdate(FInternalTransportConnectionStatus.Pairing)
                info { "Wait for bonding ${BleConstants.PAIR_TIME_MS}" }
                withTimeout(BleConstants.PAIR_TIME_MS) {
                    device.waitForBonding(200L)
                }
                info { "Bonding completed!" }
            }

            withTimeoutOrNull(BleConstants.MTU_TIMEOUT_MS) {
                runCatching { device.requestMtu(BleConstants.MAX_MTU) }
            }
            withTimeout(DISCOVER_SERVICES_TIMEOUT_MS) {
                device.discoverServices()
            }
        } catch (error: Throwable) {
            // Never leave a half-initialised GATT client behind: a leaked client keeps the
            // link (and a client slot) occupied and makes the next attempt fail or stall.
            runCatching { device.close() }
            throw error
        }

        val serialConfig = config.serialConfig
        return if (serialConfig == null) {
            FBleApiImpl(
                scope = scope,
                client = device,
                statusListener = listener,
                metaInfoGattMap = config.metaInfoGattMap
            )
        } else {
            bleApiWithSerialFactory.build(
                deviceScope = scope,
                scope = scope,
                serialConfig = serialConfig,
                metaInfoGattMap = config.metaInfoGattMap,
                client = device,
                statusListener = listener
            )
        }
    }

    private companion object {
        const val DISCOVER_SERVICES_TIMEOUT_MS = 10_000L
    }
}
