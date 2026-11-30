package com.flipperdevices.info.impl.compose.screens

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.flipperdevices.bridge.connection.feature.protocolversion.model.FlipperSupportedState
import com.flipperdevices.core.preference.pb.HardwareColor
import com.flipperdevices.core.ui.ktx.elements.ComposableFlipperButton
import com.flipperdevices.core.ui.theme.LocalPallet
import com.flipperdevices.core.ui.theme.LocalTypography
import com.flipperdevices.info.impl.R
import com.flipperdevices.info.impl.compose.bar.ComposableDeviceBar
import com.flipperdevices.info.impl.compose.elements.ComposableConnectedDeviceActionCard
import com.flipperdevices.info.impl.compose.elements.ComposableFirmwareUpdate
import com.flipperdevices.info.impl.compose.elements.ComposableOptionsCard
import com.flipperdevices.info.impl.compose.elements.ComposablePairDeviceActionCard
import com.flipperdevices.info.impl.compose.elements.ComposableScreenStreamingCard
import com.flipperdevices.info.impl.compose.info.ComposableInfoCard
import com.flipperdevices.info.impl.model.DeviceStatus
import com.flipperdevices.info.impl.model.FlipperBasicInfo
import com.flipperdevices.info.impl.viewmodel.ConnectViewModel
import com.flipperdevices.info.shared.InfoElementCard
import com.flipperdevices.updater.model.FlipperUpdateState
import com.flipperdevices.core.ui.res.R as DesignSystem

@Composable
@Suppress("NonSkippableComposable", "LongMethod")
fun ComposableDeviceInfoScreen(
    deviceStatus: DeviceStatus,
    scrollState: ScrollState,
    connectViewModel: ConnectViewModel,
    hardwareColor: HardwareColor,
    supportedState: FlipperSupportedState,
    updateState: FlipperUpdateState,
    deviceInfo: FlipperBasicInfo,
    onOpenFullDeviceInfo: () -> Unit,
    onOpenOptions: () -> Unit,
    hasAlarm: Boolean,
    alarmOnFlipper: () -> Unit,
    onOpenRemoteControl: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {}
    val onRequestEnableBluetooth: () -> Unit = {
        runCatching {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LocalPallet.current.accent)
            .statusBarsPadding()
            .background(LocalPallet.current.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
        ) {
            ComposableDeviceBar(deviceStatus, hardwareColor)
            if ((deviceStatus as? DeviceStatus.NoDeviceInformation)?.bluetoothDisabled == true) {
                ComposableBluetoothDisabledCard(
                    modifier = Modifier.padding(top = 14.dp),
                    onRequestEnableBluetooth = onRequestEnableBluetooth
                )
            }
            ComposableFirmwareUpdate(
                modifier = Modifier.padding(top = 14.dp),
                supportedState = supportedState
            )
            ComposableInfoCard(
                modifier = Modifier.padding(top = 14.dp),
                onOpenFullDeviceInfo = onOpenFullDeviceInfo,
                deviceStatus = deviceStatus,
                updateState = updateState,
                firmwareUpdateState = supportedState,
                deviceInfo = deviceInfo
            )
            if (deviceStatus is DeviceStatus.Connected) {
                ComposableScreenStreamingCard(
                    modifier = Modifier
                        .padding(top = 14.dp),
                    onOpen = onOpenRemoteControl
                )
            }
            ComposableOptionsCard(
                modifier = Modifier
                    .padding(top = 14.dp),
                onOpenOptions = onOpenOptions
            )
            ComposableConnectedDeviceActionCard(
                modifier = Modifier.padding(top = 14.dp),
                deviceStatus = deviceStatus,
                supportedState = supportedState,
                requestSynchronize = connectViewModel::requestSynchronize,
                alarmOnFlipper = alarmOnFlipper,
                hasAlarm = hasAlarm
            )
            ComposablePairDeviceActionCard(
                modifier = Modifier.padding(top = 14.dp, bottom = 14.dp),
                deviceStatus = deviceStatus,
                connectViewModel = connectViewModel,
                onRequestEnableBluetooth = onRequestEnableBluetooth
            )
        }
    }
}

@Composable
private fun ComposableBluetoothDisabledCard(
    onRequestEnableBluetooth: () -> Unit,
    modifier: Modifier = Modifier
) {
    InfoElementCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                modifier = Modifier.size(36.dp),
                painter = painterResource(DesignSystem.drawable.ic_bluetooth_disable),
                tint = LocalPallet.current.accentSecond,
                contentDescription = stringResource(R.string.info_device_bluetooth_disabled_title)
            )
            Text(
                modifier = Modifier.padding(top = 8.dp),
                text = stringResource(R.string.info_device_bluetooth_disabled_title),
                style = LocalTypography.current.buttonB16,
                textAlign = TextAlign.Center
            )
            Text(
                modifier = Modifier.padding(top = 4.dp),
                text = stringResource(R.string.info_device_bluetooth_disabled_desc),
                style = LocalTypography.current.bodyR14,
                color = LocalPallet.current.text40,
                textAlign = TextAlign.Center
            )
            ComposableFlipperButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                text = stringResource(R.string.info_device_turn_on_bluetooth),
                onClick = onRequestEnableBluetooth
            )
        }
    }
}
