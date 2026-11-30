package com.flipperdevices.info.impl.compose.elements

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.flipperdevices.core.ui.theme.LocalPallet
import com.flipperdevices.core.ui.theme.LocalTypography
import com.flipperdevices.info.impl.R
import com.flipperdevices.info.impl.compose.dialogs.ComposableForgotDialog
import com.flipperdevices.info.impl.model.ConnectRequestState
import com.flipperdevices.info.impl.model.DeviceStatus
import com.flipperdevices.info.impl.viewmodel.ConnectViewModel
import com.flipperdevices.info.shared.ButtonElementRow
import com.flipperdevices.info.shared.ComposableInfoDivider
import com.flipperdevices.info.shared.InfoElementCard
import com.flipperdevices.rootscreen.api.LocalRootNavigation
import com.flipperdevices.rootscreen.model.RootScreenConfig
import com.flipperdevices.core.ui.res.R as DesignSystem

@Composable
fun ComposablePairDeviceActionCard(
    connectViewModel: ConnectViewModel,
    deviceStatus: DeviceStatus,
    onRequestEnableBluetooth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rootNavigation = LocalRootNavigation.current
    val connectRequest by connectViewModel.getConnectRequestState().collectAsState()
    val orchestratorConnecting by connectViewModel.isConnecting().collectAsState()

    InfoElementCard(modifier = modifier) {
        when (deviceStatus) {
            is DeviceStatus.Connected ->
                ComposableDisconnectElement(onDisconnect = connectViewModel::onDisconnect)

            DeviceStatus.NoDevice -> if (orchestratorConnecting) {
                ComposableConnectingElement()
            } else {
                ComposableFirstConnectElement(
                    onGoToConnectScreen = {
                        rootNavigation.push(RootScreenConfig.FirstPair(null))
                    }
                )
            }

            is DeviceStatus.NoDeviceInformation -> when {
                deviceStatus.bluetoothDisabled -> ComposableTurnOnBluetoothElement(
                    onRequestEnableBluetooth = onRequestEnableBluetooth
                )

                deviceStatus.connectInProgress ||
                    orchestratorConnecting ||
                    connectRequest == ConnectRequestState.CONNECTING_AND_SYNCHRONIZING ->
                    ComposableConnectingElement()

                else -> ComposableConnectElement(
                    onConnectAndSynchronize = connectViewModel::connectAndSynchronize
                )
            }
        }

        if (deviceStatus is DeviceStatus.NoDevice) {
            return@InfoElementCard
        }

        ComposableInfoDivider()

        var isForgotDialogOpen by remember { mutableStateOf(false) }
        ButtonElementRow(
            titleId = R.string.info_device_forget,
            iconId = R.drawable.ic_disconnection,
            color = LocalPallet.current.forgetFlipper,
            onClick = { isForgotDialogOpen = true }
        )
        if (isForgotDialogOpen) {
            ComposableForgotDialog(
                flipperName = deviceStatus.getFlipperName(),
                onCancel = { isForgotDialogOpen = false },
                onForget = connectViewModel::forgetFlipper
            )
        }
    }
}

@Composable
private fun ComposableConnectingElement(
    modifier: Modifier = Modifier
) {
    val mutedColor = LocalPallet.current.text30
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .padding(
                    start = 12.dp,
                    top = 12.dp,
                    end = 10.dp,
                    bottom = 12.dp
                )
                .size(24.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = mutedColor,
                strokeWidth = 2.dp
            )
        }
        Text(
            modifier = Modifier.weight(1f),
            text = stringResource(R.string.info_device_connecting),
            style = LocalTypography.current.bodyM14,
            color = mutedColor
        )
    }
}

@Composable
private fun ComposableDisconnectElement(
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    ButtonElementRow(
        modifier = modifier,
        titleId = R.string.info_device_disconnect,
        iconId = DesignSystem.drawable.ic_bluetooth_disable,
        color = LocalPallet.current.accentSecond,
        onClick = onDisconnect
    )
}

@Composable
private fun ComposableConnectElement(
    onConnectAndSynchronize: () -> Unit,
    modifier: Modifier = Modifier
) {
    ButtonElementRow(
        modifier = modifier,
        titleId = R.string.info_device_connect,
        iconId = DesignSystem.drawable.ic_bluetooth,
        color = LocalPallet.current.accentSecond,
        onClick = onConnectAndSynchronize
    )
}

@Composable
private fun ComposableTurnOnBluetoothElement(
    onRequestEnableBluetooth: () -> Unit,
    modifier: Modifier = Modifier
) {
    ButtonElementRow(
        modifier = modifier,
        titleId = R.string.info_device_turn_on_bluetooth,
        iconId = DesignSystem.drawable.ic_bluetooth_disable,
        color = LocalPallet.current.accentSecond,
        onClick = onRequestEnableBluetooth
    )
}

@Composable
private fun ComposableFirstConnectElement(
    onGoToConnectScreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    ButtonElementRow(
        modifier = modifier,
        titleId = R.string.info_device_connect,
        iconId = DesignSystem.drawable.ic_bluetooth,
        color = LocalPallet.current.accentSecond,
        onClick = onGoToConnectScreen
    )
}
