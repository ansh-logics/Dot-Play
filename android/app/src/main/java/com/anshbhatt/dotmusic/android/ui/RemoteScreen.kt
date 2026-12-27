package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.link.RemoteClient
import com.anshbhatt.dotmusic.android.data.link.RemoteProtocol
import com.anshbhatt.dotmusic.android.data.link.RemoteStatus
import com.anshbhatt.dotmusic.android.playback.Device
import com.anshbhatt.dotmusic.android.playback.Devices
import com.anshbhatt.dotmusic.android.playback.Handoff
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

@Composable
fun RemoteScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val status by RemoteClient.status.collectAsStateWithLifecycle()
    // Asked again with every new status: pairing and forgetting change both.
    val paired = RemoteClient.isPaired

    LaunchedEffect(Unit) {
        RemoteClient.init(context)
        if (RemoteClient.isPaired) RemoteClient.connect()
    }
    DisposableEffect(Unit) {
        onDispose { if (RemoteClient.isPaired && !Devices.isRemote()) RemoteClient.disconnect() }
    }

    Column(Modifier.fillMaxSize()) {
        CardPageBar("Control your computer", onBack) { if (paired) ForgetMenu() }
        AnimatedContent(
            targetState = status,
            contentKey = { stage(it) },
            transitionSpec = { fadeIn(tween(Motion.MEDIUM, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
            label = "remote",
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { now ->
            when (now) {
                RemoteStatus.NotPaired -> Pairing(null)
                RemoteStatus.Denied -> Pairing("Your computer denied the pairing request.")
                is RemoteStatus.Error -> Pairing(now.message)
                RemoteStatus.Connecting -> Waiting("Connecting…")
                RemoteStatus.AwaitingApproval -> Waiting("Approve this phone on your computer.")
                RemoteStatus.ComputerOffline -> Paired("Your computer is offline. Open dot(.)music on it.", onBack)
                RemoteStatus.Idle -> Paired("Not connected", onBack)
                RemoteStatus.Connected -> Paired("Connected", onBack)
            }
        }
    }
}

/** Statuses that share a page change its words without a new page coming in. */
private fun stage(status: RemoteStatus): Any = when (status) {
    RemoteStatus.NotPaired, RemoteStatus.Denied, is RemoteStatus.Error -> "pairing"
    RemoteStatus.ComputerOffline, RemoteStatus.Idle, RemoteStatus.Connected -> "paired"
    RemoteStatus.Connecting, RemoteStatus.AwaitingApproval -> status
}

@Composable
private fun ForgetMenu() {
    var open by remember { mutableStateOf(false) }
    Box {
        DotIconButton(Icons.Rounded.MoreVert, "More options", { open = true })
        GlassDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Forget this computer", fontFamily = Geist, fontSize = DotType.Base, color = DotColors.OnSurface) },
                onClick = {
                    open = false
                    RemoteClient.forget()
                },
            )
        }
    }
}

@Composable
private fun RemotePage(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .meltTop(scroll)
            .verticalScroll(scroll)
            .padding(start = TabEdge, end = TabEdge, top = 8.dp, bottom = barRoom(150.dp)),
    ) { content() }
}

@Composable
private fun Paired(status: String, onBack: () -> Unit) {
    val os by RemoteClient.computerOs.collectAsStateWithLifecycle()
    val active by Devices.active.collectAsStateWithLifecycle()
    RemotePage {
        Column(Modifier.fillMaxWidth().pageCard(cardShape(24.dp)).padding(horizontal = CardEdge, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Disc(Modifier.size(60.dp)) { Icon(Icons.Rounded.Computer, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(28.dp)) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    val name = Handoff.deviceName(Device.Computer(os)).replaceFirstChar { it.lowercase() }
                    Text("Paired with $name", style = DotText.CardTitle, modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(3.dp))
                    Text(
                        status,
                        style = DotText.Body.copy(color = Dot.Text2, lineHeight = 19.sp),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "The music plays on your computer, and the player on this phone controls it.",
                style = DotText.Body.copy(color = Dot.Text2, lineHeight = 20.sp),
            )
            Spacer(Modifier.height(18.dp))
            MainAction(
                "Play on this computer", Icons.Rounded.PlayArrow,
                onClick = {
                    Devices.select(Device.Computer(os))
                    onBack()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (active is Device.Computer) {
                Spacer(Modifier.height(10.dp))
                SidePill("Play on this phone", { Devices.select(Device.Phone) }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Pairing(error: String?) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var link by rememberSaveable { mutableStateOf("") }
    val pairWith: (String?) -> Unit = { text ->
        val parsed = text?.let(RemoteProtocol::parseLink)
        if (parsed != null) {
            focus.clearFocus()
            RemoteClient.pair(parsed, Build.MODEL)
        } else {
            say(context, "That isn't a dot(.)music pairing code.")
        }
    }
    val signature = LocalSkin.current == Skin.SIGNATURE
    RemotePage {
        if (error != null) ErrorNote(error, Modifier.padding(bottom = 14.dp))
        NumberedSteps(
            "Pair this phone",
            listOf("Open dot(.)music on your computer.", "Go to Settings → Phone remote.", "Scan the QR code it shows."),
        )
        MainAction("Scan QR code", Icons.Rounded.QrCodeScanner, { scan(context, pairWith) }, Modifier.fillMaxWidth().padding(top = 14.dp))
        OrLine("or paste the link", Modifier.padding(horizontal = 4.dp, vertical = 18.dp))
        Column(if (signature) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().pageCard(cardShape(24.dp)).padding(CardEdge)) {
            DotTextField(
                value = link,
                onValueChange = { link = it },
                placeholder = "https://…",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { pairWith(link) }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            SidePill("Pair", { pairWith(link) }, Modifier.fillMaxWidth(), enabled = link.isNotBlank())
        }
    }
}

private fun scan(context: Context, onText: (String?) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(context, options)
        .startScan()
        .addOnSuccessListener { onText(it.rawValue) }
        .addOnFailureListener { say(context, "Could not scan QR code.") }
}

private fun say(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
