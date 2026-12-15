package com.autoclic.app

import android.content.Context
import android.graphics.PointF
import org.json.JSONArray
import org.json.JSONObject

/**
 * Un paso de una secuencia grabada.
 * - 1 punto  = toque (si [durationMs] es largo, es "mantener presionado").
 * - 2+ puntos = deslizamiento que sigue el camino grabado.
 * [delayMs] = espera antes de este paso (lo que tardaste entre un toque y el siguiente).
 */
data class Step(val points: List<PointF>, val durationMs: Long, val delayMs: Long) {
    val isTap get() = points.size == 1
}

object Recording {
    private const val KEY = "steps"

    fun load(ctx: Context): List<Step> {
        val raw = ctx.getSharedPreferences("autoclic", Context.MODE_PRIVATE).getString(KEY, "[]")
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val p = o.getJSONArray("p")
                val pts = (0 until p.length() / 2).map { k ->
                    PointF(p.getDouble(k * 2).toFloat(), p.getDouble(k * 2 + 1).toFloat())
                }
                Step(pts, o.getLong("d"), o.getLong("w"))
            }
        }.getOrDefault(emptyList())
    }

    fun save(ctx: Context, steps: List<Step>) {
        val arr = JSONArray()
        steps.forEach { s ->
            val p = JSONArray()
            s.points.forEach { p.put(it.x.toDouble()); p.put(it.y.toDouble()) }
            arr.put(JSONObject().put("d", s.durationMs).put("w", s.delayMs).put("p", p))
        }
        ctx.getSharedPreferences("autoclic", Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    /** Duración total aproximada de la secuencia, en ms. */
    fun totalMs(steps: List<Step>) = steps.sumOf { it.delayMs + it.durationMs }
}
