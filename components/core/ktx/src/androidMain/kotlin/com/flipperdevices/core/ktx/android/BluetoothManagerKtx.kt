package com.flipperdevices.core.ktx.android

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

// https://developer.android.com/reference/android/bluetooth/BluetoothAdapter#getDefaultAdapter()
fun BluetoothManager?.getBluetoothAdapter(): BluetoothAdapter {
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            @Suppress("DEPRECATION")
            this?.adapter ?: BluetoothAdapter.getDefaultAdapter()
        else ->
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()
    }
}

fun Context.isBluetoothEnabled(): Boolean {
    val manager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    return runCatching { manager.getBluetoothAdapter().isEnabled }.getOrDefault(false)
}

fun Context.observeBluetoothEnabledFlow(): Flow<Boolean> = callbackFlow {
    trySend(isBluetoothEnabled())
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            when (state) {
                BluetoothAdapter.STATE_ON -> trySend(true)
                BluetoothAdapter.STATE_OFF,
                BluetoothAdapter.STATE_TURNING_OFF -> trySend(false)
            }
        }
    }
    val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
    ContextCompat.registerReceiver(this@observeBluetoothEnabledFlow, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    awaitClose {
        runCatching { unregisterReceiver(receiver) }
    }
}.distinctUntilChanged()
