package com.anshbhatt.dotmusic.android.widget

import android.content.Context
import android.graphics.BitmapFactory
import com.anshbhatt.dotmusic.android.R
import com.anshbhatt.dotmusic.android.data.Song

/** A made-up song, for showing the widgets to someone who hasn't played anything yet. */
internal object WidgetDemo {
    private val song = Song("demo", "", "Night Swim", "Low Harbour", 198, null)

    fun state(kind: WidgetKind) = WidgetState(
        song = song, playing = true, positionMs = 87_000L, durationMs = song.durationSec * 1000L,
        singing = Singing("Hold the colours, hold them steady", "till the morning settles in", sung = true).takeIf { kind == WidgetKind.LYRICS },
    )

    fun art(context: Context) = WidgetArt(
        // As it is in the file, whatever the phone's density.
        BitmapFactory.decodeResource(context.resources, R.drawable.widget_demo_cover, BitmapFactory.Options().apply { inScaled = false }),
    )
}
