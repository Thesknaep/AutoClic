package com.autoclic.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.graphics.PointF
import android.os.Handler
import android.os.SystemClock
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Un punto de un dedo en el tiempo [t] (ms desde el inicio del grupo). */
data class TP(val t: Long, val x: Float, val y: Float)

/** El recorrido de un dedo: desde que toca hasta que se levanta. */
class Track(pts: List<TP>) {
    val pts: List<TP> = normalize(pts)
    val start get() = pts.first().t
    val end get() = pts.last().t

    /** Posición del dedo en el instante t (interpolada). */
    fun at(t: Long): PointF {
        if (t <= start) return PointF(pts.first().x, pts.first().y)
        if (t >= end) return PointF(pts.last().x, pts.last().y)
        for (i in 1 until pts.size) {
            val a = pts[i - 1]; val b = pts[i]
            if (t <= b.t) {
                val f = if (b.t == a.t) 1f else (t - a.t).toFloat() / (b.t - a.t)
                return PointF(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
            }
        }
        return PointF(pts.last().x, pts.last().y)
    }

    fun inner(a: Long, b: Long) = pts.filter { it.t in (a + 1) until b }

    fun shifted(dx: Float, dy: Float, dt: Long = 0) = Track(pts.map { TP(it.t + dt, it.x + dx, it.y + dy) })

    companion object {
        private fun normalize(p: List<TP>): List<TP> {
            if (p.isEmpty()) return p
            val out = mutableListOf(p.first())
            for (i in 1 until p.size) if (p[i].t >= out.last().t) out.add(p[i])
            if (out.last().t - out.first().t < 30) out.add(TP(out.first().t + 50, out.last().x, out.last().y))
            return out
        }
    }
}

/** Varios dedos que actúan juntos; [delayMs] = espera antes de empezar. */
class Group(val delayMs: Long, val tracks: List<Track>) {
    val duration get() = tracks.maxOf { it.end }
    fun shifted(dx: Float, dy: Float) = Group(delayMs, tracks.map { it.shifted(dx, dy) })
}

/** Ayudas para crear gestos típicos. */
object G {
    fun tap(p: PointF, at: Long = 0, dur: Long = 60) =
        Track(listOf(TP(at, p.x, p.y), TP(at + dur, p.x, p.y)))

    /** Toca [from], se mueve a [to] y mantiene el dedo ahí [ms] (ideal para joystick). */
    fun hold(from: PointF, to: PointF, ms: Long, ramp: Long = 150) =
        Track(listOf(TP(0, from.x, from.y), TP(ramp, to.x, to.y), TP(ramp + ms, to.x, to.y)))

    /**
     * Joystick en círculos: toca el centro, va al borde y lo recorre dando vueltas durante [ms].
     * Cada vuelta dura [lapMs]; [clockwise] cambia el sentido. El personaje camina en círculo.
     */
    fun circle(center: PointF, radius: Float, ms: Long, lapMs: Long = 4000, clockwise: Boolean = true): Track {
        val pts = mutableListOf(TP(0, center.x, center.y))
        val ramp = 150L
        val sign = if (clockwise) 1 else -1
        var t = 0L
        while (t <= ms) {
            val a = sign * 2 * Math.PI * t / lapMs - Math.PI / 2
            pts += TP(ramp + t, center.x + (radius * Math.cos(a)).toFloat(), center.y + (radius * Math.sin(a)).toFloat())
            t += 50
        }
        return Track(pts)
    }

    fun swipe(a: PointF, b: PointF, ms: Long) =
        Track(listOf(TP(0, a.x, a.y), TP(ms, b.x, b.y)))

    fun group(delay: Long, vararg t: Track) = Group(delay, t.toList())
}

/**
 * Reproduce grupos de gestos respetando los tiempos reales.
 * Divide cada gesto en trozos cortos y los encadena con continueStroke(), así se puede
 * mantener un dedo quieto varios segundos (joystick) y usar varios dedos a la vez.
 */
class GesturePlayer(private val svc: AccessibilityService, private val handler: Handler) {
    private var gen = 0
    var busy = false
        private set
    /** Cuántas veces el sistema no aceptó o canceló un gesto (sirve para "Probar todo"). */
    var failures = 0
        private set

    fun cancel() { gen++; busy = false }

    fun play(groups: List<Group>, onDone: () -> Unit) {
        val g = ++gen
        busy = true
        fun next(i: Int) {
            if (g != gen) return
            if (i >= groups.size) { busy = false; onDone(); return }
            val grp = groups[i]
            handler.postDelayed({
                if (g == gen) playGroup(grp, g) { next(i + 1) }
            }, grp.delayMs.coerceIn(0, 30 * 60_000L))
        }
        next(0)
    }

    private fun playGroup(grp: Group, g: Int, done: () -> Unit) {
        val tracks = grp.tracks.take(10)
        val prev = HashMap<Int, StrokeDescription>()
        val lastEnd = HashMap<Int, PointF>()
        val endT = tracks.maxOf { it.end }
        var flip = 1f

        fun chunk(t: Long) {
            if (g != gen) return
            if (t >= endT) { done(); return }
            val chunkEnd = t + CHUNK
            val active = tracks.withIndex().filter { (_, tr) -> tr.end > t && tr.start < chunkEnd }
            if (active.isEmpty()) {
                val ns = tracks.filter { it.start >= t }.minOfOrNull { it.start } ?: endT
                handler.postDelayed({ chunk(ns) }, (ns - t).coerceAtLeast(1))
                return
            }
            val b = GestureDescription.Builder()
            var anyContinues = false
            for ((i, tr) in active) {
                val s = max(t, tr.start); val e = min(chunkEnd, tr.end)
                val cont = e < tr.end
                val startP = lastEnd[i] ?: tr.at(s)
                val path = Path().apply { moveTo(startP.x, startP.y) }
                var cur = startP; var len = 0f
                for (p in tr.inner(s, e).map { PointF(it.x, it.y) } + tr.at(e)) {
                    path.lineTo(p.x, p.y); len += hypot(p.x - cur.x, p.y - cur.y); cur = p
                }
                if (len < 1f && (cont || prev.containsKey(i))) {
                    // Dedo quieto: un movimiento de 1 px para que el sistema mantenga el toque.
                    flip = -flip; cur = PointF(cur.x + flip, cur.y); path.lineTo(cur.x, cur.y)
                }
                val dur = (e - s).coerceAtLeast(1)
                val p0 = prev[i]
                val sd = if (p0 != null && s == t) p0.continueStroke(path, 0, dur, cont)
                else StrokeDescription(path, s - t, dur, cont)
                if (cont) { prev[i] = sd; anyContinues = true } else prev.remove(i)
                lastEnd[i] = cur
                b.addStroke(sd)
            }
            val started = SystemClock.uptimeMillis()
            val nextChunk = Runnable {
                val wait = if (anyContinues) 0L
                else (CHUNK - (SystemClock.uptimeMillis() - started)).coerceAtLeast(0)
                handler.postDelayed({ chunk(chunkEnd) }, wait)
            }
            val ok = runCatching {
                svc.dispatchGesture(b.build(), object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(d: GestureDescription?) = nextChunk.run()
                    override fun onCancelled(d: GestureDescription?) {
                        failures++
                        prev.clear(); lastEnd.clear(); nextChunk.run()
                    }
                }, null)
            }.getOrDefault(false)
            if (!ok) { failures++; prev.clear(); lastEnd.clear(); handler.postDelayed({ chunk(chunkEnd) }, CHUNK) }
        }
        chunk(tracks.minOf { it.start }.coerceAtLeast(0))
    }

    companion object { const val CHUNK = 300L }
}
