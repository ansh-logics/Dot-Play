package com.anshbhatt.dotmusic.android.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import com.anshbhatt.dotmusic.android.R
import com.anshbhatt.dotmusic.android.ui.PlainColors
import com.anshbhatt.dotmusic.android.ui.formatTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Everything one picture is made from. */
class Scene(
    val kind: WidgetKind,
    val state: WidgetState,
    val look: WidgetLook,
    /** Null while there is no cover, or none could be loaded. */
    val art: WidgetArt?,
    /** The phone's own widget corner, in dp. */
    val corner: Float = 28f,
    /** The size of text the owner of the phone has set. */
    val textScale: Float = 1f,
) {
    val playing: Boolean = state.playing && state.song != null

    /** The play button's and the dots' colour. */
    val accent: Int = if (state.song == null) look.brand else look.accent(art?.accent)
    val onAccent: Int = if (state.song == null) look.onBrand else look.onAccent

    /** Dots already played: in the cover's colour while the song plays, quiet while it waits. */
    val played: Int = if (playing) accent else look.asleep

    fun layout(width: Float, height: Float) = widgetLayout(kind, width, height, state.contents, corner)
}

/**
 * Draws the widgets. All of them are made of the same few things (a ground, a cover, dots, round
 * buttons, words), placed by [widgetLayout]; lengths are in dp unless they say otherwise.
 * Not for two threads at once.
 */
class WidgetPainter(context: Context) {
    private val regular: Typeface = context.resources.getFont(R.font.geist_regular)
    private val medium: Typeface = context.resources.getFont(R.font.geist_medium)
    private val dotted: Typeface = context.resources.getFont(R.font.doto_900)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** A picture of [scene] for a widget of [place]; [over] is an older one to draw over, if it has the right size. */
    fun paint(scene: Scene, place: Place, density: Float, over: Bitmap? = null): Bitmap {
        val width = (place.width * density).roundToInt().coerceAtLeast(1)
        val height = (place.height * density).roundToInt().coerceAtLeast(1)
        val picture = over?.takeIf { it.width == width && it.height == height } ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        // So that it comes out in the right size, also when it had to be drawn smaller.
        picture.density = (density * 160f).roundToInt()
        picture.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(picture)
        val layout = scene.layout(place.width, place.height)
        canvas.scale(density, density)
        val ground = groundPath(layout.ground)
        canvas.ground(scene, layout.ground, ground)
        if (scene.kind == WidgetKind.MATRIX) {
            canvas.matrix(scene, layout.ground, density)
        } else {
            layout.cover?.let { canvas.cover(scene, it, layout.ground, ground, density) }
            val wave = layout.wave
            val dots = layout.dots
            if (wave != null && dots != null) canvas.wave(scene, wave, dots) else dots?.let { canvas.dots(scene, it) }
            layout.buttons.forEach { canvas.knob(scene, it) }
            layout.texts.forEach { if (it.specs.first().words == Words.LENGTH) canvas.time(scene, it, density) else canvas.words(scene, it) }
        }
        canvas.edge(scene, layout.ground, ground)
        canvas.setBitmap(null)
        return picture
    }

    // ---- The ground ----

    private fun groundPath(ground: Ground): Path {
        val b = ground.box
        val side = min(b.width, b.height)
        val path = Path()
        if (ground.corner >= side / 2f - 0.5f) {
            path.addRoundRect(b.rect(), side / 2f, side / 2f, Path.Direction.CW)
        } else {
            path.squircle(b, ground.corner)
        }
        return path
    }

    private fun Canvas.ground(scene: Scene, ground: Ground, path: Path) {
        val look = scene.look
        fill.shader = null
        fill.color = look.ground
        if (!look.glass) {
            drawPath(path, fill)
            return
        }
        val b = ground.box
        val wash = scene.art?.wash
        if (wash == null) {
            drawPath(path, fill)
        } else {
            fill.color = Color.WHITE
            fill.shader = BitmapShader(wash, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(filling(wash, b, trim = 0.5f))
            }
            drawPath(path, fill)
        }
        if (scene.kind == WidgetKind.MATRIX) {
            // Lights show best in the dark.
            fill.shader = null
            fill.color = Color.BLACK.withAlpha(0.42f)
            drawPath(path, fill)
            fill.color = Color.WHITE
        }
        // The film of light of the app's glass cards, a little thinner: the words stand right on it.
        val light = glassLight(scene)
        fill.shader = LinearGradient(
            0f, b.top, 0f, b.bottom,
            intArrayOf(light.withAlpha(0.15f), light.withAlpha(0.10f), light.withAlpha(0.08f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        drawPath(path, fill)
        fill.shader = null
    }

    private fun glassLight(scene: Scene): Int =
        scene.art?.accent?.let { Color.WHITE.mix(it.onGlass.toArgb(), 0.55f) } ?: Color.WHITE

    /** The lit edge of glass, or Plain's hairline. */
    private fun Canvas.edge(scene: Scene, ground: Ground, path: Path) {
        val look = scene.look
        if (look.material == Material.SOLID) return
        val b = ground.box
        // Twice as wide as it looks: the outer half is outside the shape.
        line.strokeWidth = 2f
        if (look.glass) {
            val light = glassLight(scene)
            line.color = Color.WHITE
            line.shader = LinearGradient(
                0f, b.top, 0f, b.bottom,
                intArrayOf(Color.WHITE.mix(light, 0.4f).withAlpha(0.55f), light.withAlpha(0.20f), light.withAlpha(0.09f), light.withAlpha(0.24f)),
                floatArrayOf(0f, 0.22f, 0.8f, 1f), Shader.TileMode.CLAMP,
            )
        } else {
            line.color = PlainColors.Hairline.toArgb()
        }
        save()
        clipPath(path)
        drawPath(path, line)
        restore()
        line.shader = null
    }

    // ---- The cover ----

    private fun Canvas.cover(scene: Scene, shape: CoverShape, ground: Ground, groundPath: Path, density: Float) {
        val path: Path
        val box: Box
        when (shape) {
            is CoverShape.Disc -> {
                path = if (shape.bites.isEmpty()) circle(shape.x, shape.y, shape.radius) else bitten(shape)
                box = Box.around(shape.x, shape.y, shape.radius * 2f)
            }
            is CoverShape.Cut -> {
                val e = shape.edge
                path = Path()
                path.moveTo(ground.box.left - 1f, ground.box.top - 1f)
                path.lineTo(e.xs[0], ground.box.top - 1f)
                for (i in 0 until e.size) path.lineTo(e.xs[i], e.ys[i])
                path.lineTo(e.xs[e.size - 1], ground.box.bottom + 1f)
                path.lineTo(ground.box.left - 1f, ground.box.bottom + 1f)
                path.close()
                path.op(groundPath, Path.Op.INTERSECT)
                box = Box(ground.box.left, ground.box.top, (0 until e.size).maxOf { e.xs[it] }, ground.box.bottom)
            }
            is CoverShape.Tile -> {
                path = Path().apply { squircle(shape.box, shape.corner) }
                box = shape.box
            }
        }
        val art = scene.art
        if (art != null) {
            fill.color = Color.WHITE
            fill.shader = pictureShader(art, box, density)
        } else {
            fill.color = scene.look.soft
        }
        drawPath(path, fill)
        fill.shader = null
        if (art == null) placeholder(scene, path, box)
        if (scene.look.glass) {
            // A fine light edge, so that the cover doesn't melt into its own blurred copy.
            save()
            clipPath(path)
            line.strokeWidth = 2f
            line.color = Color.WHITE.withAlpha(0.22f)
            drawPath(path, line)
            restore()
        }
    }

    /**
     * A round cover with its cut-outs, as one closed line. To round off the corners between them
     * the shape is made a little smaller and then grown again by as much.
     */
    private fun bitten(disc: CoverShape.Disc): Path {
        val round = disc.radius * 0.11f
        val small = circle(disc.x, disc.y, disc.radius - round)
        for (b in disc.bites) small.op(circle(disc.x + b.x, disc.y + b.y, b.radius + round), Path.Op.DIFFERENCE)
        // Outlines are only worked out to about a quarter of a unit, so this is done in larger ones.
        small.transform(Matrix().apply { setScale(PRECISE, PRECISE) })
        val grown = Path()
        fill.style = Paint.Style.FILL_AND_STROKE
        fill.strokeJoin = Paint.Join.ROUND
        fill.strokeWidth = round * 2f * PRECISE
        fill.getFillPath(small, grown)
        fill.style = Paint.Style.FILL
        // The small shape and its thick edge still lie over each other in there: join them up and
        // keep the outermost line.
        grown.op(Path(), Path.Op.UNION)
        val outline = Path()
        val lines = PathMeasure(grown, false)
        var longest = 0f
        do {
            if (lines.length > longest) {
                longest = lines.length
                outline.rewind()
                lines.getSegment(0f, longest, outline, true)
            }
        } while (lines.nextContour())
        outline.close()
        outline.transform(Matrix().apply { setScale(1f / PRECISE, 1f / PRECISE) })
        return outline
    }

    /** The cover filling [box], cropped rather than squeezed. */
    private fun pictureShader(art: WidgetArt, box: Box, density: Float): Shader {
        val picture = art.sized((max(box.width, box.height) * density).roundToInt())
        return BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(filling(picture, box)) }
    }

    /** Places [picture] so that it fills [box] without being squeezed; [trim] pixels of its edge stay outside. */
    private fun filling(picture: Bitmap, box: Box, trim: Float = 0f): Matrix {
        val scale = max(box.width / (picture.width - 2 * trim), box.height / (picture.height - 2 * trim))
        return Matrix().apply {
            setScale(scale, scale)
            postTranslate(box.centerX - picture.width * scale / 2f, box.centerY - picture.height * scale / 2f)
        }
    }

    /** For a song without a cover, and before the first song: rings of dots round a large one, like a record. */
    private fun Canvas.placeholder(scene: Scene, shape: Path, box: Box) {
        val side = min(box.width, box.height)
        save()
        clipPath(shape)
        fill.color = scene.look.ink.withAlpha(0.20f)
        val pitch = (side / 15f).coerceIn(3.4f, 11f)
        val centre = side * 0.13f
        var r = centre + pitch * 1.5f
        while (r < max(box.width, box.height) * 0.75f) {
            val n = (2 * PI * r / pitch).roundToInt()
            for (i in 0 until n) {
                val a = 2 * PI * i / n
                drawCircle(box.centerX + (r * sin(a)).toFloat(), box.centerY - (r * cos(a)).toFloat(), pitch * 0.17f, fill)
            }
            r += pitch
        }
        fill.color = scene.look.asleep
        drawCircle(box.centerX, box.centerY, centre, fill)
        restore()
    }

    // ---- Dots ----

    private fun Canvas.dots(scene: Scene, dots: Dots) {
        val lit = if (scene.state.song == null) 0 else litDots(scene.state.positionMs, scene.state.durationMs, dots.size)
        for (i in 0 until dots.size) {
            fill.color = if (i < lit) scene.played else scene.look.dim
            drawCircle(dots.xs[i], dots.ys[i], if (i < lit) dots.lit else dots.unlit, fill)
        }
    }

    /** A sound wave in dots, one column for each dot of the progress. */
    private fun Canvas.wave(scene: Scene, box: Box, dots: Dots) {
        val song = scene.state.song
        val lit = if (song == null) 0 else litDots(scene.state.positionMs, scene.state.durationMs, dots.size)
        val pitch = if (dots.size > 1) dots.xs[1] - dots.xs[0] else box.height
        val half = ((box.height / pitch - 1f) / 2f).toInt().coerceAtLeast(0)
        val heights = waveHeights(song?.videoId.hashCode(), dots.size)
        for (i in 0 until dots.size) {
            val reach = (heights[i] * half).roundToInt()
            for (row in -reach..reach) {
                fill.color = if (i < lit) scene.played else scene.look.dim
                drawCircle(dots.xs[i], box.centerY + row * pitch, if (i < lit) dots.lit else dots.unlit, fill)
            }
        }
    }

    // ---- The matrix ----

    private fun Canvas.matrix(scene: Scene, ground: Ground, density: Float) {
        // Whole pixels here, so that all dots come out the same.
        save()
        scale(1f / density, 1f / density)
        val left = (ground.box.left * density).roundToInt()
        val top = (ground.box.top * density).roundToInt()
        val width = (ground.box.width * density).roundToInt()
        val height = (ground.box.height * density).roundToInt()
        val grid = matrixGrid(width, height, density)
        val look = scene.look
        val art = scene.art
        val cells = art?.let { MatrixMath.cells(it.square(MATRIX_SOURCE), MATRIX_SOURCE, grid.columns, grid.rows) }
        val levels = cells?.let(MatrixMath::levels)
        val inside = BooleanArray(grid.columns * grid.rows) { insideCorner(it % grid.columns, it / grid.columns, grid, width, height, ground.corner * density) }
        val count = inside.count { it }
        val steps = if (scene.state.song == null) 0 else litDots(scene.state.positionMs, scene.state.durationMs, WidgetLayout.STEPS)
        val lit = count * steps / WidgetLayout.STEPS
        val middleX = grid.columns / 2
        val middleY = grid.rows / 2
        val sign = if (scene.state.song == null || scene.playing) null else MatrixMath.playSign(min(middleX, middleY))
        var seen = 0
        for (i in inside.indices) {
            if (!inside[i]) continue
            val column = i % grid.columns
            val row = i / grid.columns
            val x = left + grid.left + column * grid.pitch + grid.pitch / 2f
            val y = top + grid.top + row * grid.pitch + grid.pitch / 2f
            val on = seen < lit
            seen++
            val level = levels?.get(i) ?: 0.35f
            // How much light or ink the dot has: on a light ground the dark parts are the large dots.
            val weight = if (look.light) 1f - level else level
            var radius = if (on) 0.24f + 0.20f * weight else 0.12f + 0.13f * weight
            var color = when {
                !on -> look.ink.withAlpha(0.13f + 0.20f * weight)
                cells == null -> look.asleep
                look.light -> MatrixMath.printed(cells[i], level)
                // Behind glass the same colours are in the ground: the dots are lighter than those.
                look.glass -> MatrixMath.glowing(cells[i], level).mix(Color.WHITE, 0.30f)
                else -> MatrixMath.glowing(cells[i], level)
            }
            if (on && !scene.playing) color = color.withAlpha(0.5f)
            val far = hypot((column - middleX).toFloat(), (row - middleY).toFloat())
            if (sign != null && far <= sign.clearing) {
                val shown = sign.has(column - middleX, row - middleY)
                radius = if (shown) 0.45f else 0.12f
                color = if (shown) scene.accent else look.ink.withAlpha(0.16f)
            }
            if (scene.state.song == null) {
                if (far <= min(middleX, middleY) * 0.38f) {
                    radius = 0.45f
                    color = look.brand
                }
            }
            fill.color = color
            drawCircle(x, y, radius * grid.pitch, fill)
        }
        restore()
    }

    /** Whether a dot of the grid lies inside the ground's round corners. */
    private fun insideCorner(column: Int, row: Int, grid: Grid, width: Int, height: Int, corner: Float): Boolean {
        val x = grid.left + (column + 0.5f) * grid.pitch
        val y = grid.top + (row + 0.5f) * grid.pitch
        val inset = min(grid.left, grid.top).toFloat()
        val r = corner - inset
        val dx = max(corner - x, x - (width - corner))
        val dy = max(corner - y, y - (height - corner))
        if (dx <= 0f || dy <= 0f) return true
        return hypot(dx, dy) + grid.pitch * 0.45f <= r + grid.pitch * 0.2f
    }

    // ---- Buttons ----

    private fun Canvas.knob(scene: Scene, knob: Knob) {
        val look = scene.look
        if (!knob.bare) {
            fill.color = if (knob.main) scene.accent else look.soft
            drawCircle(knob.x, knob.y, knob.radius, fill)
        }
        // Before the first song the Dot is just that: the brand's one dot.
        if (scene.kind == WidgetKind.DOT && scene.state.song == null) return
        val color = if (knob.main) scene.onAccent else look.ink
        when {
            knob.main && scene.playing -> pause(knob.x, knob.y, knob.radius * 0.92f, color)
            knob.main -> play(knob.x, knob.y, knob.radius * 0.92f, color)
            else -> skip(knob.x, knob.y, if (knob.bare) 27f else knob.radius * 1.18f, color, forward = knob.tap == Tap.NEXT)
        }
    }

    /** The app's play triangle, in a box [size] wide. */
    private fun Canvas.play(x: Float, y: Float, size: Float, color: Int) {
        val path = Path()
        path.moveTo(x + size * (0.27f - 0.5f), y + size * (0.17f - 0.5f))
        path.lineTo(x + size * (0.84f - 0.5f), y)
        path.lineTo(x + size * (0.27f - 0.5f), y + size * (0.83f - 0.5f))
        path.close()
        sign(path, color, size * 0.075f)
    }

    private fun Canvas.pause(x: Float, y: Float, size: Float, color: Int) {
        val path = Path()
        path.addRect(x - size * 0.25f, y - size * 0.31f, x - size * 0.12f, y + size * 0.31f, Path.Direction.CW)
        path.addRect(x + size * 0.12f, y - size * 0.31f, x + size * 0.25f, y + size * 0.31f, Path.Direction.CW)
        sign(path, color, size * 0.075f)
    }

    /** The same rounded skip sign as in the app: a triangle against a bar. */
    private fun Canvas.skip(x: Float, y: Float, size: Float, color: Int, forward: Boolean) {
        val s = (if (forward) 1f else -1f) * size / 24f
        val u = size / 24f
        val path = Path()
        path.moveTo(x - 5f * s, y - 4f * u)
        path.lineTo(x + 0.7f * s, y)
        path.lineTo(x - 5f * s, y + 4f * u)
        path.close()
        sign(path, color, 2f * u)
        line.color = color
        line.strokeWidth = 2f * u
        drawLine(x + 5f * s, y - 5f * u, x + 5f * s, y + 5f * u, line)
    }

    /** A sign with softly rounded corners: filled, with an outline of the same colour. */
    private fun Canvas.sign(path: Path, color: Int, round: Float) {
        fill.color = color
        fill.style = Paint.Style.FILL_AND_STROKE
        fill.strokeWidth = round
        fill.strokeJoin = Paint.Join.ROUND
        drawPath(path, fill)
        fill.style = Paint.Style.FILL
    }

    // ---- Words ----

    private fun text(scene: Scene, words: Words): String {
        val song = scene.state.song ?: return when (words) {
            Words.TITLE, Words.LINE -> "Play something"
            Words.ARTIST, Words.SONG, Words.NEXT -> "dot(.)music"
            Words.LENGTH -> ""
        }
        return when (words) {
            Words.TITLE -> song.title
            Words.ARTIST -> song.artist
            Words.SONG -> if (song.artist.isBlank()) song.title else "${song.title} · ${song.artist}"
            Words.LINE -> scene.state.singing?.line.orEmpty()
            Words.NEXT -> scene.state.singing?.next.orEmpty()
            Words.LENGTH -> if (scene.state.durationMs >= 1000L) formatTime(scene.state.durationMs) else ""
        }
    }

    private fun Canvas.words(scene: Scene, stack: TextStack) {
        val specs = stack.specs.filter { text(scene, it.words).isNotBlank() }
        fun measure(spec: TextSpec, size: Float, lines: Int): Measured {
            val text = text(scene, spec.words)
            val layout = lay(scene, text, spec, size, lines, stack)
            return Measured(layout.height.toFloat() / PRECISE, layout.isWhole(text, lines))
        }
        // "Song · Artist" that doesn't fit is better as the song alone than cut in the middle of a name.
        val name = specs.singleOrNull()?.takeIf { it.words == Words.SONG }
        if (name != null && !measure(name, name.sizes.last(), 1).whole) {
            words(scene, stack.copy(specs = listOf(name.copy(words = Words.TITLE))))
            return
        }
        val fitted = fitStack(specs, stack.box.height, stack.gap, ::measure)
        if (fitted.isEmpty()) return
        val height = fitted.sumOf { it.height.toDouble() }.toFloat() + stack.gap * (fitted.size - 1)
        var y = stack.box.top + (stack.box.height - height) * stack.anchor
        for (f in fitted) {
            val text = text(scene, f.spec.words)
            var layout = lay(scene, text, f.spec, f.size, f.lines, stack)
            layout.endingWithAWord(text)?.let { layout = lay(scene, it, f.spec, f.size, f.lines, stack) }
            save()
            translate(stack.box.left, y)
            scale(1f / PRECISE, 1f / PRECISE)
            layout.draw(this)
            restore()
            y += f.height + stack.gap
        }
    }

    /**
     * Lays a text out. Text is measured in whole numbers, so everything is done [PRECISE] times
     * larger and drawn that much smaller.
     */
    @SuppressLint("WrongConstant") // The same numbers; the class it asks for is newer than Android 8.
    private fun lay(scene: Scene, text: String, spec: TextSpec, size: Float, lines: Int, stack: TextStack): StaticLayout {
        val look = scene.look
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
        paint.typeface = if (spec.quiet) regular else medium
        paint.textSize = size * PRECISE * scene.textScale
        val waiting = spec.words == Words.LINE && scene.state.singing?.sung == false
        paint.color = if (spec.quiet || waiting) look.quiet else look.ink
        paint.letterSpacing = if (spec.quiet) 0f else -0.015f
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, (stack.box.width * PRECISE).toInt())
            .setIncludePad(false)
            .setLineSpacing(0f, if (spec.quiet) 1.02f else 0.98f)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setBreakStrategy(if (spec.words == Words.LINE) Layout.BREAK_STRATEGY_BALANCED else Layout.BREAK_STRATEGY_HIGH_QUALITY)
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
        when (stack.align) {
            Align.START -> Unit
            Align.CENTRE -> builder.setAlignment(Layout.Alignment.ALIGN_CENTER)
            Align.END -> builder.setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
        }
        if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
        return builder.build()
    }

    /**
     * The song's length in the brand's dotted figures, at the right end of its box. As in the app
     * (DotTime) the font's own colon, two small crosses, is left out for two dots on the font's
     * grid. A column of that grid is a whole number of pixels here, so all dots come out alike.
     */
    private fun Canvas.time(scene: Scene, stack: TextStack, density: Float) {
        val text = text(scene, Words.LENGTH)
        if (text.isEmpty()) return
        val columns = timeColumns(text)
        val cell = stack.specs.first().sizes
            .map { (it * scene.textScale * density / 10f).roundToInt() / density }
            .firstOrNull { it * columns <= stack.box.width } ?: return
        fun whole(dp: Float) = (dp * density).roundToInt() / density
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
        paint.typeface = dotted
        paint.textSize = cell * 10f
        paint.color = scene.look.quiet
        val foot = whole(stack.box.centerY + cell * 3.5f)
        var x = whole(stack.box.right - cell * columns)
        for (c in text) {
            if (c == ':') {
                // The dots of this weight fill nine tenths of a column.
                for (row in 2..4 step 2) drawRect(x + cell * 0.05f, foot - (row + 0.95f) * cell, x + cell * 0.95f, foot - (row + 0.05f) * cell, paint)
            } else {
                drawText(c.toString(), x, foot, paint)
            }
            x += cell * columnsOf(c)
        }
    }

    /** A text that had to be cut, cut after a whole word; null when it is fine as it is. */
    private fun StaticLayout.endingWithAWord(text: String): String? {
        val last = lineCount - 1
        if (getEllipsisCount(last) == 0) return null
        val from = getLineStart(last)
        val space = text.lastIndexOf(' ', from + getEllipsisStart(last))
        return if (space > from) text.substring(0, space).trimEnd(' ', ',', '&', '-', '(') + "…" else null
    }

    /** Whether all of the text is there and no word is broken in two. */
    private fun StaticLayout.isWhole(text: String, lines: Int): Boolean {
        if (lineCount > lines || (0 until lineCount).any { getEllipsisCount(it) > 0 }) return false
        for (i in 0 until lineCount - 1) {
            val at = getLineEnd(i)
            if (at in 1 until text.length && text[at - 1].joinsWords() && text[at].joinsWords()) return false
        }
        return true
    }

    /** Letters of scripts that put spaces between words; Japanese or Thai may break anywhere. */
    private fun Char.joinsWords(): Boolean = isLetterOrDigit() && !Character.isIdeographic(code) && when (Character.UnicodeScript.of(code)) {
        Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.THAI,
        Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR -> false
        else -> true
    }

    private fun Box.rect() = RectF(left, top, right, bottom)

    private fun circle(x: Float, y: Float, radius: Float) = Path().apply { addCircle(x, y, radius, Path.Direction.CW) }

    companion object {
        private const val PRECISE = 8f

        /** Side of the small copy of the cover the matrix takes its colours from. */
        private const val MATRIX_SOURCE = 200
    }
}

/** The app's corner: it flows into the straight sides instead of starting at once (SquircleShape). */
fun Path.squircle(box: Box, corner: Float) {
    val r = min(corner, min(box.width, box.height) / 2f / 1.52866483f)
    // Each corner: its point, back along the side that leads to it, on along the side that leaves it.
    fun turn(x: Float, y: Float, ux: Float, uy: Float, vx: Float, vy: Float, first: Boolean = false) {
        fun px(a: Float, b: Float) = x + (ux * a + vx * b) * r
        fun py(a: Float, b: Float) = y + (uy * a + vy * b) * r
        fun curve(a1: Float, b1: Float, a2: Float, b2: Float, a3: Float, b3: Float) =
            cubicTo(px(a1, b1), py(a1, b1), px(a2, b2), py(a2, b2), px(a3, b3), py(a3, b3))
        if (first) moveTo(px(1.52866483f, 0f), py(1.52866483f, 0f)) else lineTo(px(1.52866483f, 0f), py(1.52866483f, 0f))
        curve(1.08849323f, 0f, 0.86840689f, 0f, 0.66993427f, 0.06549600f)
        lineTo(px(0.63149399f, 0.07491100f), py(0.63149399f, 0.07491100f))
        curve(0.37282392f, 0.16905899f, 0.16906013f, 0.37282401f, 0.07491176f, 0.63149399f)
        curve(0f, 0.86840701f, 0f, 1.08849299f, 0f, 1.52866483f)
    }
    turn(box.right, box.top, -1f, 0f, 0f, 1f, first = true)
    turn(box.right, box.bottom, 0f, -1f, -1f, 0f)
    turn(box.left, box.bottom, 1f, 0f, 0f, -1f)
    turn(box.left, box.top, 0f, 1f, 1f, 0f)
    close()
}

/** Columns of dots a sign of a time takes, with the empty one after it. */
private fun columnsOf(c: Char): Int = if (c == ':') 2 else 6

/** Columns of dots a whole time takes. */
fun timeColumns(time: String): Int = time.sumOf(::columnsOf) - 1

/** A sound wave for a song, from 0 to 1 per column: always the same for the same [seed], thin at both ends. */
fun waveHeights(seed: Int, columns: Int): FloatArray {
    val dice = Random(seed)
    val turn = dice.nextFloat() * 6.28f
    val verses = 2.2f + dice.nextFloat() * 1.6f
    return FloatArray(columns) { i ->
        val t = i / (columns - 1f).coerceAtLeast(1f)
        val swell = 0.5f + 0.5f * sin(t * 6.28f * verses + turn)
        val beat = dice.nextFloat()
        val ends = min(1f, min(t, 1f - t) * 8f)
        (0.12f + 0.88f * (0.30f + 0.70f * swell) * (0.35f + 0.65f * beat) * ends).coerceIn(0f, 1f)
    }
}
