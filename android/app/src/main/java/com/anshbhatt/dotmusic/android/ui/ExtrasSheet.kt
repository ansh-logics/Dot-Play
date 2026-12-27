package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.playback.Crossfade
import com.anshbhatt.dotmusic.android.playback.PlaybackExtras
import com.anshbhatt.dotmusic.android.playback.SleepTimer
import kotlinx.coroutines.delay

@Composable
fun ExtrasSheet(
    rate: Float,
    sleep: SleepTimer?,
    crossfade: Int,
    onRate: (Float) -> Unit,
    onSleepMinutes: (Int) -> Unit,
    onSleepEndOfTrack: () -> Unit,
    onCancelSleep: () -> Unit,
    onCrossfade: (Int) -> Unit,
    onDismiss: () -> Unit,
    header: (@Composable () -> Unit)? = null,
) {
    var now by remember(sleep) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleep) {
        if (sleep is SleepTimer.At) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val inset = Modifier.padding(horizontal = 20.dp)
    DotGlassSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (header != null) Box(inset) { header() }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Speed",
                    style = DotText.BodyStrong.copy(fontSize = DotType.Lg),
                    modifier = inset,
                )
                // The choices slide out under the sheet's edges instead of being cut short of them.
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).then(inset),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlaybackExtras.RATES.forEach { r ->
                        DotChip(
                            text = PlaybackExtras.formatRate(r),
                            selected = r == rate,
                            onClick = { onRate(r) },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Sleep timer",
                    style = DotText.BodyStrong.copy(fontSize = DotType.Lg),
                    modifier = inset,
                )
                if (sleep != null) {
                    val statusText = when (sleep) {
                        is SleepTimer.At -> {
                            val remaining = PlaybackExtras.sleepRemainingMs(sleep, now) ?: 0L
                            "Stops in ${PlaybackExtras.formatSleepRemaining(remaining)}"
                        }
                        SleepTimer.EndOfTrack -> "Stops after this song"
                    }
                    Text(
                        text = statusText,
                        style = DotText.BodyStrong.copy(color = Dot.Red),
                        modifier = inset,
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).then(inset),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlaybackExtras.SLEEP_PRESETS_MIN.forEach { m ->
                        val label = if (m == 60) "1 hour" else "$m min"
                        DotChip(
                            text = label,
                            selected = (sleep as? SleepTimer.At)?.minutes == m,
                            onClick = { onSleepMinutes(m) },
                        )
                    }
                    DotChip(
                        text = "End of song",
                        selected = sleep is SleepTimer.EndOfTrack,
                        onClick = onSleepEndOfTrack,
                    )
                }
                if (sleep != null) {
                    DotButton("Cancel timer", onCancelSleep, inset, kind = DotButtonKind.Ghost, small = true)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Crossfade",
                    style = DotText.BodyStrong.copy(fontSize = DotType.Lg),
                    modifier = inset,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).then(inset),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Crossfade.CHOICES.forEach { s ->
                        val label = if (s == 0) "Off" else "$s s"
                        DotChip(
                            text = label,
                            selected = s == crossfade,
                            onClick = { onCrossfade(s) },
                        )
                    }
                }
                Text(
                    text = "Blends the end of a song into the next one.",
                    style = DotText.Caption,
                    modifier = inset,
                )
            }
        }
    }
}
