package com.flipperdevices.bridge.connection.transport.ble.impl.utils

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import com.flipperdevices.bridge.connection.transport.common.api.exception.FBluetoothDisabledException
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.info
import com.flipperdevices.core.log.warn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import no.nordicsemi.android.kotlin.ble.client.main.callback.ClientBleGatt
import no.nordicsemi.android.kotlin.ble.core.data.BleGattConnectOptions
import no.nordicsemi.android.kotlin.ble.core.scanner.BleScanFilter
import no.nordicsemi.android.kotlin.ble.core.scanner.BleScanMode
import no.nordicsemi.android.kotlin.ble.core.scanner.BleScannerSettings
import no.nordicsemi.android.kotlin.ble.scanner.BleScanner
import kotlin.coroutines.resume

/**
 * Real Android implementation of [BleLinkOps].
 *
 * The radio link is first brought up with a bare [BluetoothGatt] probe that we fully control
 * (so a timeout/cancel really cancels the pending LE connection and frees the GATT client slot),
 * and only then is the Nordic [ClientBleGatt] attached on top. Because the link already exists
 * the attach completes immediately, and the probe is released afterwards.
 */
@SuppressLint("MissingPermission")
internal class AndroidBleLinkOps(
    private val context: Context,
    private val scanner: BleScanner,
    private val clientScope: CoroutineScope
) : BleLinkOps<BluetoothGatt, ClientBleGatt>, LogTagProvider {
    override val TAG = "AndroidBleLinkOps"

    override suspend fun openLink(mac: String, autoConnect: Boolean, timeoutMs: Long): BluetoothGatt? {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            warn { "[$mac] bluetooth adapter is unavailable or disabled" }
            throw FBluetoothDisabledException()
        }
        val device = runCatching {
            adapter.bondedDevices?.firstOrNull { it.address.equals(mac, ignoreCase = true) }
                ?: adapter.getRemoteDevice(mac)
        }.getOrNull() ?: return null

        // If the OS already holds an active GATT link to this Flipper, reuse it immediately.
        if (!autoConnect && isAlreadyConnectedInGatt(manager, mac)) {
            info { "[$mac] already connected at OS GATT layer, fast-attaching" }
        }

        var gatt: BluetoothGatt? = null
        try {
            val connected = withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { continuation ->
                    val callback = object : BluetoothGattCallback() {
                        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                            info { "[$mac] probe autoConnect=$autoConnect status=$status state=$newState" }
                            if (!continuation.isActive) return
                            if (newState == BluetoothProfile.STATE_CONNECTED &&
                                status == BluetoothGatt.GATT_SUCCESS
                            ) {
                                continuation.resume(true)
                            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                                continuation.resume(false)
                            }
                        }
                    }
                    gatt = device.connectGatt(
                        context,
                        autoConnect,
                        callback,
                        BluetoothDevice.TRANSPORT_LE
                    )
                    if (gatt == null) {
                        continuation.resume(false)
                    }
                }
            }
            if (connected == true) {
                return gatt
            }
            releaseGatt(gatt, disconnect = true)
            return null
        } catch (cancelled: CancellationException) {
            releaseGatt(gatt, disconnect = true)
            throw cancelled
        }
    }

    override suspend fun waitForAdvertisement(mac: String, timeoutMs: Long): Boolean {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            throw FBluetoothDisabledException()
        }
        return try {
            withTimeoutOrNull(timeoutMs) {
                scanner.scan(
                    filters = listOf(BleScanFilter(deviceAddress = mac)),
                    settings = BleScannerSettings(
                        scanMode = BleScanMode.SCAN_MODE_LOW_LATENCY,
                        includeStoredBondedDevices = false
                    )
                ).filter { it.device.address.equals(mac, ignoreCase = true) }
                    .first()
                true
            } ?: false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (disabled: FBluetoothDisabledException) {
            throw disabled
        } catch (error: Throwable) {
            warn { "[$mac] advertisement scan failed: $error" }
            false
        }
    }

    override suspend fun attach(mac: String, link: BluetoothGatt): ClientBleGatt? {
        // Must run to completion once started: the platform connectGatt it performs can't
        // be unwound by cancelling this coroutine, so a cancelled parent closes the result.
        return withContext(NonCancellable) {
            try {
                withTimeoutOrNull(ATTACH_TIMEOUT_MS) {
                    ClientBleGatt.connect(
                        context = context,
                        macAddress = mac,
                        scope = clientScope,
                        options = BleGattConnectOptions(
                            autoConnect = false,
                            closeOnDisconnect = false
                        )
                    )
                }?.takeIf { it.isConnected }
            } catch (error: Throwable) {
                warn { "[$mac] attach failed: $error" }
                null
            }
        }
    }

    override fun closeLink(link: BluetoothGatt) {
        // close() only unregisters this client; the radio link stays up while another
        // client (the attached Nordic one) still holds it.
        releaseGatt(link, disconnect = false)
    }

    private fun releaseGatt(gatt: BluetoothGatt?, disconnect: Boolean) {
        if (gatt == null) return
        runCatching { if (disconnect) gatt.disconnect() }
        runCatching { gatt.close() }
    }

    private fun isAlreadyConnectedInGatt(manager: BluetoothManager, mac: String): Boolean {
        return runCatching {
            manager.getConnectedDevices(BluetoothProfile.GATT)
                .any { it.address.equals(mac, ignoreCase = true) }
        }.getOrDefault(false)
    }

    private companion object {
        const val ATTACH_TIMEOUT_MS = 3_500L
    }
}
