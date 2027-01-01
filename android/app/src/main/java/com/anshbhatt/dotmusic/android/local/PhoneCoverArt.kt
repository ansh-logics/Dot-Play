package com.anshbhatt.dotmusic.android.local

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/** The cover of a song that has none: a note on a field of dots, in one calm colour for each album. */
internal object PhoneCoverArt {
    private val colours = intArrayOf(
        0xFF2B3A4A.toInt(), // slate
        0xFF3C4A35.toInt(), // moss
        0xFF4A3145.toInt(), // plum
        0xFF5A3A2C.toInt(), // clay
        0xFF26484A.toInt(), // sea
        0xFF3B3560.toInt(), // dusk
        0xFF5B4A28.toInt(), // straw
        0xFF4B2B33.toInt(), // wine
    )

    /** Dots along each side of the cover. */
    private const val DOTS = 21

    /** Small enough that the tall players, which show only the middle of a cover, don't cut it. */
    private val note = listOf(
        "....#...",
        "....##..",
        "....###.",
        "....#.##",
        "....#..#",
        "....#..#",
        "....#.#.",
        "....#...",
        ".####...",
        "#####...",
        "#####...",
        ".###....",
    )
    private const val LEFT = 7
    private const val TOP = 4

    fun colour(album: Long): Int = colours[Math.floorMod(album * 2654435761L ushr 7, colours.size.toLong()).toInt()]

    fun draw(album: Long, size: Int): Bitmap {
        val picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        canvas.drawColor(colour(album))
        val step = size / DOTS.toFloat()
        val lit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(236, 255, 255, 255) }
        val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(24, 255, 255, 255) }
        for (y in 0 until DOTS) {
            for (x in 0 until DOTS) {
                val dot = note.getOrNull(y - TOP)?.getOrNull(x - LEFT) == '#'
                canvas.drawCircle((x + 0.5f) * step, (y + 0.5f) * step, step * 0.38f, if (dot) lit else dim)
            }
        }
        return picture
    }
}
