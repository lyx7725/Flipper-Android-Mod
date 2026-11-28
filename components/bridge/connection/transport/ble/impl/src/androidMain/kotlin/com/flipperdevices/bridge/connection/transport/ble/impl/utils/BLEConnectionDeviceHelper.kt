package com.flipperdevices.bridge.connection.transport.ble.impl.utils

import android.annotation.SuppressLint
import android.content.Context
import com.flipperdevices.core.log.LogTagProvider
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import no.nordicsemi.android.kotlin.ble.client.main.callback.ClientBleGatt
import no.nordicsemi.android.kotlin.ble.scanner.BleScanner

/**
 * Entry point that brings up the BLE link to a bonded Flipper and returns the attached
 * Nordic client. All strategy lives in [BleLinkEstablisher]; the platform specifics live in
 * [AndroidBleLinkOps].
 */
@SuppressLint("MissingPermission")
class BLEConnectionDeviceHelper @Inject constructor(
    private val scanner: BleScanner
) : LogTagProvider {
    override val TAG = "BLEConnectionDeviceHelper"

    /** Suspends until connected; only returns by success or throws on cancellation. */
    suspend fun acceleratedBleConnect(
        context: Context,
        macAddress: String,
        scope: CoroutineScope
    ): ClientBleGatt {
        val ops = AndroidBleLinkOps(
            context = context,
            scanner = scanner,
            clientScope = scope
        )
        return BleLinkEstablisher(
            ops = ops,
            closeAttached = { client -> runCatching { client.close() } }
        ).establish(macAddress)
    }
}
