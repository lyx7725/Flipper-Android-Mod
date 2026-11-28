package com.flipperdevices.bridge.connection.transport.ble.impl.utils

import java.util.concurrent.TimeUnit

object BleConstants {
    private const val CONNECT_TIME_SEC = 30L
    private const val FAST_SCAN_TIME_MS_RAW = 1_500L
    private const val FAST_CONNECT_WINDOW_MS_RAW = 3_000L
    private const val MTU_TIMEOUT_MS_RAW = 1_000L
    private const val PAIR_TIME_SEC = 60L
    val CONNECT_TIME_MS = TimeUnit.MILLISECONDS.convert(CONNECT_TIME_SEC, TimeUnit.SECONDS)
    val FAST_CONNECT_TIME_MS = FAST_SCAN_TIME_MS_RAW
    val FAST_CONNECT_WINDOW_MS = FAST_CONNECT_WINDOW_MS_RAW
    val MTU_TIMEOUT_MS = MTU_TIMEOUT_MS_RAW
    val PAIR_TIME_MS = TimeUnit.MILLISECONDS.convert(PAIR_TIME_SEC, TimeUnit.SECONDS)
    const val MAX_MTU = 512
}
