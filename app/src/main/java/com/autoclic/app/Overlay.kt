package com.autoclic.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.max

/** Círculo arrastrable que marca dónde tocar. [ringPx] > 0 dibuja el alcance del joystick. */
class MarkerView(ctx: Context, private val label: String, private val color: Int, private val ringPx: Int) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val circle = (46 * d).toInt()
    private val side = max(circle, ringPx * 2 + (10 * d).toInt())
    private val labelH = (22 * d).toInt()
    private val width0 = max(side, (100 * d).toInt())

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.argb(80, Color.red(color), Color.green(color), Color.blue(color)) }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = 3 * d }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = 2 * d
        pathEffect = DashPathEffect(floatArrayOf(8 * d, 6 * d), 0f)
    }
    private val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val tagText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = Color.WHITE; textSize = 12 * d; textAlign = Paint.Align.CENTER; isFakeBoldText = true
    }

    fun windowSize() = width0 to (side + labelH)

    fun centerOnScreen(): PointF {
        val loc = IntArray(2); getLocationOnScreen(loc)
        return PointF(loc[0] + width0 / 2f, loc[1] + side / 2f)
    }

    override fun onDraw(c: Canvas) {
        val cx = width0 / 2f; val cy = side / 2f; val r = circle / 2f - 3 * d
        if (ringPx > 0) c.drawCircle(cx, cy, ringPx.toFloat(), ring)
        c.drawCircle(cx, cy, r, fill)
        c.drawCircle(cx, cy, r, stroke)
        c.drawLine(cx - r * 0.45f, cy, cx + r * 0.45f, cy, stroke)
        c.drawLine(cx, cy - r * 0.45f, cx, cy + r * 0.45f, stroke)
        val tw = tagText.measureText(label) + 14 * d
        val top = side + 2 * d
        c.drawRoundRect(RectF(cx - tw / 2, top, cx + tw / 2, top + 18 * d), 9 * d, 9 * d, tagBg)
        c.drawText(label, cx, top + 13.5f * d, tagText)
    }

    companion object {
        fun info(name: String): Pair<String, Int> = when (name) {
            "p1" -> "Punto 1" to Color.rgb(229, 57, 53)
            "p2" -> "Punto 2" to Color.rgb(30, 136, 229)
            "joy" -> "Joystick" to Color.rgb(245, 124, 0)
            "cam" -> "Cámara" to Color.rgb(142, 36, 170)
            "btn" -> "Botón" to Color.rgb(67, 160, 71)
            "chat" -> "Chat" to Color.rgb(0, 137, 123)
            "send" -> "Enviar" to Color.rgb(0, 105, 92)
            else -> if (name.startsWith("tap")) {
                val n = name.removePrefix("tap").toIntOrNull() ?: 1
                val palette = intArrayOf(Color.rgb(67, 160, 71), Color.rgb(216, 27, 96), Color.rgb(57, 73, 171), Color.rgb(109, 76, 65), Color.rgb(0, 151, 167))
                "Botón $n" to palette[(n - 1).mod(palette.size)]
            } else name to Color.GRAY
        }

        /** Posición inicial (fracción del ancho y alto) pensada para juegos en horizontal. */
        fun defaultFraction(name: String): Pair<Float, Float> = when (name) {
            "joy" -> 0.15f to 0.72f
            "cam" -> 0.62f to 0.45f
            "btn" -> 0.88f to 0.62f
            "chat" -> 0.06f to 0.35f
            "send" -> 0.9f to 0.45f
            "p2" -> 0.5f to 0.3f
            else -> if (name.startsWith("tap")) {
                // Botones de la rutina: en fila a la derecha, uno debajo del otro.
                val n = (name.removePrefix("tap").toIntOrNull() ?: 1) - 1
                (0.78f - 0.1f * (n / 5)) to (0.25f + 0.13f * (n % 5))
            } else 0.5f to 0.55f
        }
    }
}

/**
 * Capa de grabación a pantalla completa. Captura tus gestos (varios dedos a la vez)
 * con sus tiempos reales y los entrega como [Group] cuando levantas todos los dedos.
 */
class RecorderView(ctx: Context) : View(ctx) {
    val groups = mutableListOf<Group>()
    var onGroup: ((Group) -> Unit)? = null
    /** Momento (uptime) en que la app terminó de repetir el gesto anterior. */
    var readyAt = SystemClock.uptimeMillis()

    private val d = ctx.resources.displayMetrics.density
    private val live = HashMap<Int, MutableList<TP>>()
    private val finished = mutableListOf<List<TP>>()
    private var gStart = 0L

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 82, 82); strokeWidth = 4 * d; style = Paint.Style.STROKE
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(210, 255, 82, 82) }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 12 * d; isFakeBoldText = true
    }

    init { setBackgroundColor(Color.argb(45, 255, 0, 0)) }

    fun undo() { if (groups.isNotEmpty()) { groups.removeAt(groups.lastIndex); invalidate() } }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val ox = e.rawX - e.x; val oy = e.rawY - e.y
        fun add(i: Int) {
            val id = e.getPointerId(i)
            live[id] = mutableListOf(TP(e.eventTime - gStart, e.getX(i) + ox, e.getY(i) + oy))
        }
        fun finish(i: Int) {
            val id = e.getPointerId(i)
            val l = live.remove(id) ?: return
            l.add(TP(e.eventTime - gStart, e.getX(i) + ox, e.getY(i) + oy))
            finished.add(l)
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { live.clear(); finished.clear(); gStart = e.eventTime; add(e.actionIndex) }
            MotionEvent.ACTION_POINTER_DOWN -> add(e.actionIndex)
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val l = live[e.getPointerId(i)] ?: continue
                    val x = e.getX(i) + ox; val y = e.getY(i) + oy
                    val last = l.last()
                    if (hypot(x - last.x, y - last.y) > 3 * d) l.add(TP(e.eventTime - gStart, x, y))
                }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> finish(e.actionIndex)
            MotionEvent.ACTION_UP -> {
                finish(e.actionIndex)
                val delay = if (groups.isEmpty()) 0L else (gStart - readyAt).coerceAtLeast(100L)
                val grp = Group(delay, finished.map { Track(it) })
                finished.clear()
                groups.add(grp); invalidate()
                onGroup?.invoke(grp)
            }
            MotionEvent.ACTION_CANCEL -> { live.clear(); finished.clear(); invalidate() }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val loc = IntArray(2); getLocationOnScreen(loc)
        val ox = loc[0].toFloat(); val oy = loc[1].toFloat()
        fun drawTrack(pts: List<TP>) {
            if (pts.size < 2) return
            val path = Path(); path.moveTo(pts[0].x - ox, pts[0].y - oy)
            pts.drop(1).forEach { path.lineTo(it.x - ox, it.y - oy) }
            c.drawPath(path, line)
        }
        groups.forEachIndexed { gi, g ->
            g.tracks.forEach { t ->
                drawTrack(t.pts)
                val a = t.pts.first()
                c.drawCircle(a.x - ox, a.y - oy, 13 * d, dot)
                c.drawText("${gi + 1}", a.x - ox, a.y - oy + 4 * d, num)
            }
        }
        live.values.forEach { drawTrack(it) }
    }
}
