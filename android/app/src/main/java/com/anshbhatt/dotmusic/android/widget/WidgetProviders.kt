package com.anshbhatt.dotmusic.android.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * What the phone calls when one of our widgets is added, resized or lost its picture (after a
 * restart). Everything else comes from [DotWidgets].
 */
abstract class WidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(context, ids)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        redraw(context, intArrayOf(id))

    override fun onDeleted(context: Context, ids: IntArray) = redraw(context, ids)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == DotWidgets.CHECK) redraw(context, IntArray(0)) else super.onReceive(context, intent)
    }

    private fun redraw(context: Context, ids: IntArray) {
        // Drawing happens on another thread: this keeps the phone from ending the app before it is done.
        val pending = goAsync()
        DotWidgets.refresh(context, ids) { pending?.finish() }
    }
}

class DotWidget : WidgetProvider()
class PillWidget : WidgetProvider()
class MatrixWidget : WidgetProvider()
class OrbitWidget : WidgetProvider()
class CurveWidget : WidgetProvider()
class LyricsWidget : WidgetProvider()

/** The class the phone knows a widget by. */
val WidgetKind.provider: Class<out WidgetProvider>
    get() = when (this) {
        WidgetKind.DOT -> DotWidget::class.java
        WidgetKind.PILL -> PillWidget::class.java
        WidgetKind.MATRIX -> MatrixWidget::class.java
        WidgetKind.ORBIT -> OrbitWidget::class.java
        WidgetKind.CURVE -> CurveWidget::class.java
        WidgetKind.LYRICS -> LyricsWidget::class.java
    }
