package com.anshbhatt.dotmusic.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.anshbhatt.dotmusic.android.MainActivity
import com.anshbhatt.dotmusic.android.R
import com.anshbhatt.dotmusic.android.playback.PlayerCommands
import com.anshbhatt.dotmusic.android.playback.PlayerCommands.Command
import com.anshbhatt.dotmusic.android.ui.AppLinks
import com.anshbhatt.dotmusic.android.ui.Skin
import com.anshbhatt.dotmusic.android.ui.ThemeFamily
import com.anshbhatt.dotmusic.android.ui.ThemeMode
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The phone the widgets are on, as far as it changes how they are drawn. */
data class Phone(
    val dark: Boolean,
    val landscape: Boolean,
    val textScale: Float,
    val density: Float,
    /** The corner of the phone's own widgets, in dp. */
    val corner: Float,
    /** Pixels on the whole screen. All pictures of a widget together may have half as many again. */
    val pixels: Long,
) {
    companion object {
        fun of(context: Context): Phone {
            val res = context.resources
            val screen = res.displayMetrics
            val corner = if (Build.VERSION.SDK_INT >= 31) {
                res.getDimension(android.R.dimen.system_app_widget_background_radius) / screen.density
            } else {
                28f
            }
            return Phone(
                dark = res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES,
                landscape = res.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
                textScale = res.configuration.fontScale.coerceIn(0.85f, 1.3f),
                density = screen.density,
                corner = corner.coerceIn(16f, 32f),
                pixels = screen.widthPixels.toLong() * screen.heightPixels,
            )
        }
    }
}

/** The look in the phone's light and in its dark mode; both are the same unless the app follows it. */
data class WidgetLooks(val light: WidgetLook, val dark: WidgetLook) {
    fun now(phone: Phone) = if (phone.dark) dark else light

    companion object {
        fun of(skin: Skin, family: ThemeFamily, mode: ThemeMode) =
            WidgetLooks(WidgetLook.of(skin, family, mode, systemDark = false), WidgetLook.of(skin, family, mode, systemDark = true))
    }
}

/** The sizes a launcher has told us for a widget, or its usual one. */
fun placesOf(options: Bundle?, kind: WidgetKind, density: Float): List<Place> {
    val usual = places(listOf(kind.usual), density)
    if (options == null) return usual
    if (Build.VERSION.SDK_INT >= 31) {
        @Suppress("DEPRECATION")
        val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty()
        places(sizes.map { Place(it.width, it.height) }, density).takeIf { it.isNotEmpty() }?.let { return it }
    }
    // Upright a widget is as narrow and as tall as it gets, on its side as wide and as low.
    fun dp(key: String) = options.getInt(key).toFloat()
    return places(
        listOf(
            Place(dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
            Place(dp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
        ),
        density,
    ).ifEmpty { usual }
}

/** What can be used of the sizes a launcher tells, in whole pixels: some tell a size of nothing before the widget is laid out. */
internal fun places(told: List<Place>, density: Float): List<Place> = told
    .filter { it.width >= 20f && it.height >= 20f }
    .map { Place((it.width * density).roundToInt() / density, (it.height * density).roundToInt() / density) }
    .distinct()
    .take(8)

/**
 * The sizes worth drawing while a song plays. With just two, one is for holding the phone upright
 * and one for on its side: upright only that one is on screen. On its side it takes both, as most
 * home screens stay upright, and after a game show again at once. With more than two (a phone that
 * folds) it can be any of them.
 */
internal fun heldNow(places: List<Place>, landscape: Boolean): List<Place> {
    if (landscape || places.size != 2) return places
    val (a, b) = places
    return when {
        a.width <= b.width && a.height >= b.height -> listOf(a)
        b.width <= a.width && b.height >= a.height -> listOf(b)
        else -> places
    }
}

/** By how much pictures with [pixels] in all are drawn smaller so that they stay within [most]. */
internal fun shrinkTo(pixels: Double, most: Long): Float = if (pixels <= most) 1f else sqrt(most / pixels).toFloat()

/** Makes what the launcher gets: a picture for each size, with the places to tap on it. */
class WidgetViews(private val context: Context, private val painter: WidgetPainter) {
    /** The pictures of the last time, to be drawn over: the phone has its own copy as soon as it has one. */
    private val used = HashMap<Any, Bitmap>()

    private val open by lazy { activity(AppLinks.playerIntent(context)) }

    // The same as a tap on the app's icon.
    private val launch by lazy {
        activity(
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
    private val toggle by lazy { PlayerCommands.pendingIntent(context, Command.TOGGLE) }
    private val previous by lazy { PlayerCommands.pendingIntent(context, Command.PREVIOUS) }
    private val next by lazy { PlayerCommands.pendingIntent(context, Command.NEXT) }

    private fun activity(intent: Intent) =
        PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * The widget in all of [places]. With [bothModes] it gets a light and a dark picture where the
     * app follows the phone, so that it still changes with the phone when the app isn't running.
     * Pictures are kept for the next time under [id], if there is one.
     */
    fun build(
        kind: WidgetKind,
        state: WidgetState,
        art: WidgetArt?,
        looks: WidgetLooks,
        phone: Phone,
        places: List<Place>,
        bothModes: Boolean = false,
        id: Int? = null,
    ): RemoteViews {
        val pixels = places.sumOf { it.width.toDouble() * it.height * phone.density * phone.density }
        val both = bothModes && Build.VERSION.SDK_INT >= 31 && looks.light != looks.dark && pixels * 2 <= phone.pixels
        val shown = if (both) listOf(looks.light, looks.dark) else listOf(looks.now(phone))
        val density = phone.density * shrinkTo(pixels * shown.size, phone.pixels)
        val views = places.associateWith { place ->
            val scenes = shown.map { Scene(kind, state, it, art, phone.corner, phone.textScale) }
            val pictures = scenes.mapIndexed { i, scene ->
                val key = id?.let { listOf(it, place, i) }
                painter.paint(scene, place, density, over = key?.let { used[it] }).also { if (key != null) used[key] = it }
            }
            one(place, scenes.first(), pictures, phone.density)
        }
        return when {
            places.size == 1 -> views.values.single()
            Build.VERSION.SDK_INT >= 31 -> RemoteViews(views.mapKeys { (place, _) -> SizeF(place.width, place.height) })
            else -> RemoteViews(views.getValue(places.maxBy { it.width / it.height }), views.getValue(places.minBy { it.width / it.height }))
        }
    }

    /** Lets go of the kept pictures. */
    fun clear() = used.clear()

    private fun one(place: Place, scene: Scene, pictures: List<Bitmap>, density: Float): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_canvas)
        if (pictures.size == 2 && Build.VERSION.SDK_INT >= 31) {
            views.setIcon(R.id.widget_picture, "setImageIcon", Icon.createWithBitmap(pictures[0]), Icon.createWithBitmap(pictures[1]))
        } else {
            views.setImageViewBitmap(R.id.widget_picture, pictures[0])
        }
        val layout = scene.layout(place.width, place.height)
        val state = scene.state
        PLACES.forEachIndexed { i, (frame, button) ->
            val area = layout.areas.getOrNull(i)
            views.setViewVisibility(frame, if (area == null) View.GONE else View.VISIBLE)
            if (area == null) return@forEachIndexed
            fun px(dp: Float) = (dp * density).roundToInt().coerceAtLeast(0)
            val box = area.box
            views.setViewPadding(frame, px(box.left), px(box.top), px(place.width - box.right), px(place.height - box.bottom))
            views.setContentDescription(button, state.spoken(area.tap, scene.kind, alone = layout.areas.size == 1))
            views.setOnClickPendingIntent(
                button,
                when {
                    state.song == null -> launch
                    area.tap == Tap.TOGGLE -> toggle
                    area.tap == Tap.PREVIOUS -> previous
                    area.tap == Tap.NEXT -> next
                    else -> open
                },
            )
            val press = when {
                area.tap == Tap.OPEN -> 0
                box.width - box.height in -1f..1f && layout.ground.corner >= box.width / 2f - 1f || layout.areas.size > 1 -> R.drawable.widget_press
                else -> R.drawable.widget_press_all
            }
            views.setInt(button, "setBackgroundResource", press)
        }
        return views
    }

    private companion object {
        val PLACES = listOf(
            R.id.widget_place_0 to R.id.widget_button_0,
            R.id.widget_place_1 to R.id.widget_button_1,
            R.id.widget_place_2 to R.id.widget_button_2,
            R.id.widget_place_3 to R.id.widget_button_3,
        )
    }
}
