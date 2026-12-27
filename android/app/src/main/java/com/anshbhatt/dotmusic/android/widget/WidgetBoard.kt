package com.anshbhatt.dotmusic.android.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.Log
import com.anshbhatt.dotmusic.android.BuildConfig
import com.anshbhatt.dotmusic.android.ui.Skin
import com.anshbhatt.dotmusic.android.ui.ThemeFamily
import com.anshbhatt.dotmusic.android.ui.ThemeMode
import java.util.concurrent.ConcurrentHashMap

/** A widget on the home screen, with the sizes it is shown in there. */
data class Placed(val id: Int, val kind: WidgetKind, val places: List<Place>)

/**
 * The widgets on the home screen and what each of them shows now. Used by one thread at a time,
 * which is not the main one; only [forget] can be called from anywhere.
 */
internal class WidgetBoard(private val context: Context) {
    // There is none on devices without a home screen for widgets.
    private val manager: AppWidgetManager? = AppWidgetManager.getInstance(context)
    private val views by lazy { WidgetViews(context, WidgetPainter(context)) }
    private val shown = ConcurrentHashMap<Int, Any>()

    fun placed(): List<Placed> {
        val manager = manager ?: return emptyList()
        val density = context.resources.displayMetrics.density
        return WidgetKind.entries.flatMap { kind ->
            manager.getAppWidgetIds(ComponentName(context, kind.provider)).map { Placed(it, kind, placesOf(manager.getAppWidgetOptions(it), kind, density)) }
        }
    }

    /** These have to be drawn again whatever they show. */
    fun forget(ids: IntArray) = ids.forEach { shown.remove(it) }

    /**
     * Draws those of [placed] that would look different now, and tells whether there were any.
     * While the song plays only for how the phone is held; when it stops the picture may have to
     * last, so then for every size and for light and dark.
     */
    fun show(placed: List<Placed>, state: WidgetState, art: WidgetArt?, looks: WidgetLooks, phone: Phone): Boolean {
        val moving = state.playing && state.song != null
        var drew = false
        for (widget in placed) {
            val places = if (moving) heldNow(widget.places, phone.landscape) else widget.places
            val frames = places.map { state.frame(widget.kind, steps(widget.kind, it, state, phone)) }
            val now = listOf(places, frames, if (moving) looks.now(phone) else looks, phone, art)
            if (shown[widget.id] == now) continue
            shown[widget.id] = now
            try {
                manager?.updateAppWidget(widget.id, views.build(widget.kind, state, art, looks, phone, places, bothModes = !moving, id = widget.id))
            } catch (e: RuntimeException) {
                // The phone can refuse a picture (too large, just removed). Music must go on.
                Log.w("DotWidgets", "couldn't update ${widget.kind}", e)
            }
            drew = true
        }
        if (!moving) views.clear()
        return drew
    }

    /** How long until one of [placed] looks different, in milliseconds of the song; null when nothing is left to change. */
    fun untilNext(placed: List<Placed>, state: WidgetState, phone: Phone): Long? = placed.flatMap { widget ->
        heldNow(widget.places, phone.landscape).map { untilNextDot(state.positionMs, state.durationMs, steps(widget.kind, it, state, phone)) }
    }.filterNotNull().minOrNull()

    /**
     * The phone's list of widgets shows pictures from the app's files, in Signature's black and
     * white. Newer phones take one in the app's own look instead; each is sent once.
     */
    fun offerPreviews(looks: WidgetLooks, phone: Phone) {
        val manager = manager ?: return
        if (Build.VERSION.SDK_INT < 35) return
        val prefs = context.getSharedPreferences("dot_widgets", Context.MODE_PRIVATE)
        val usual = WidgetLooks.of(Skin.SIGNATURE, ThemeFamily.CLASSIC, ThemeMode.SYSTEM)
        val now = if (looks == usual) "" else "${BuildConfig.VERSION_CODE} ${looks.now(phone)}"
        val art by lazy { WidgetDemo.art(context) }
        for (kind in WidgetKind.entries) {
            if (prefs.getString(kind.name, "") == now) continue
            val provider = ComponentName(context, kind.provider)
            try {
                if (now.isEmpty()) {
                    manager.removeWidgetPreview(provider, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
                } else {
                    val picture = views.build(kind, WidgetDemo.state(kind), art, looks, phone.copy(textScale = 1f), placesOf(null, kind, phone.density))
                    // The phone only takes a few of these an hour. Then the next start tries again.
                    if (!manager.setWidgetPreview(provider, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, picture)) return
                }
                prefs.edit().putString(kind.name, now).apply()
            } catch (e: RuntimeException) {
                Log.w("DotWidgets", "no preview for $kind", e)
                return
            }
        }
    }

    private fun steps(kind: WidgetKind, place: Place, state: WidgetState, phone: Phone) =
        widgetLayout(kind, place.width, place.height, state.contents, phone.corner).steps
}
