package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.link.RemoteClient
import com.anshbhatt.dotmusic.android.data.link.RemoteStatus
import com.anshbhatt.dotmusic.android.playback.Device
import com.anshbhatt.dotmusic.android.playback.Handoff

/** Where the music plays: this phone, or a computer it is paired with. */
@Composable
fun DevicePickerSheet(
    devices: List<Device>,
    active: Device,
    switching: Boolean,
    onSelect: (Device) -> Unit,
    onPairComputer: () -> Unit,
    onDismiss: () -> Unit,
) {
    val remoteStatus by RemoteClient.status.collectAsStateWithLifecycle()
    // What was picked happens once the sheet has slid away: the app drops it at that moment.
    var picked by remember { mutableStateOf<(() -> Unit)?>(null) }

    DotGlassSheet(
        onDismiss = {
            picked?.invoke()
            onDismiss()
        },
        title = "Playing on",
    ) {
        val close = LocalCloseSheet.current
        val haptics = rememberHaptics()
        fun pick(action: () -> Unit) {
            if (picked != null) return
            haptics.confirm()
            picked = action
            close()
        }

        devices.forEach { device ->
            val isActive = device.id == active.id
            DotSheetRow(
                label = Handoff.deviceName(device),
                onClick = { if (!switching) pick { onSelect(device) } },
                icon = when (device) {
                    Device.Phone -> Icons.Rounded.Smartphone
                    is Device.Computer -> Icons.Rounded.Computer
                },
                subtitle = if (device is Device.Computer) computerStatus(remoteStatus) else null,
                modifier = Modifier.semantics { selected = isActive },
                trailing = {
                    if (switching && !isActive) {
                        DotLoader(size = 18.dp, color = Dot.Text2)
                    } else if (isActive) {
                        PlayingDot()
                    }
                },
            )
        }
        if (devices.none { it is Device.Computer }) {
            DotSheetRow("Connect a computer", { pick(onPairComputer) }, icon = Icons.Rounded.Add)
        }
        Text(
            "Your song and Up next move with you.",
            style = DotText.Label.copy(color = Dot.Text2, lineHeight = 18.sp),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        )
    }
}

/** How the paired computer is doing, or null when there is nothing to say. */
private fun computerStatus(status: RemoteStatus): String? = when (status) {
    RemoteStatus.Connected -> "Connected"
    RemoteStatus.Connecting -> "Connecting…"
    RemoteStatus.ComputerOffline -> "Offline. Open dot(.)music on your computer."
    RemoteStatus.Idle -> "Tap to connect"
    RemoteStatus.AwaitingApproval -> "Waiting for approval"
    is RemoteStatus.Error -> status.message
    else -> null
}
