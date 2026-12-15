package com.autoclic.app

import android.content.Context

/** Tipos de acción disponibles. El orden coincide con la lista de la pantalla principal. */
enum class Action(val label: String) {
    TAP("Toque simple"),
    DOUBLE_TAP("Doble toque"),
    TRIPLE_TAP("Triple toque"),
    LONG_PRESS("Mantener presionado"),
    SWIPE("Deslizar del punto 1 al 2 (personalizado)"),
    SWIPE_LEFT("Deslizar a la izquierda ← (pasar adelante)"),
    SWIPE_RIGHT("Deslizar a la derecha → (volver atrás)"),
    SWIPE_UP("Deslizar hacia arriba ↑ (siguiente video/publicación)"),
    SWIPE_DOWN("Deslizar hacia abajo ↓ (anterior / actualizar)"),
    SEQUENCE("Secuencia grabada (graba tus propios toques)");

    val isDirectionalSwipe get() = this in listOf(SWIPE_LEFT, SWIPE_RIGHT, SWIPE_UP, SWIPE_DOWN)
    val usesSwipeDuration get() = this == SWIPE || isDirectionalSwipe
}

/** Unidades de intervalo. */
enum class IntervalUnit(val label: String, val ms: Long) {
    SECONDS("segundos", 1_000L),
    MINUTES("minutos", 60_000L),
    HOURS("horas", 3_600_000L),
}

data class Config(
    var intervalValue: Int = 10,
    var unit: IntervalUnit = IntervalUnit.MINUTES,
    var action: Action = Action.TAP,
    var longPressMs: Int = 800,
    var swipeMs: Int = 300,
    var jitterPct: Int = 0,        // variación aleatoria del intervalo (±%)
    var offsetPx: Int = 0,         // variación aleatoria de la posición (±px)
    var maxRepeats: Int = 0,       // 0 = sin límite
    var keepScreenOn: Boolean = true,
    var firstImmediately: Boolean = false,
    var x1: Int = -1, var y1: Int = -1,
    var x2: Int = -1, var y2: Int = -1,
) {
    val intervalMs: Long get() = (intervalValue.coerceAtLeast(1) * unit.ms)

    fun save(ctx: Context) {
        prefs(ctx).edit()
            .putInt("intervalValue", intervalValue)
            .putInt("unit", unit.ordinal)
            .putInt("action", action.ordinal)
            .putInt("longPressMs", longPressMs)
            .putInt("swipeMs", swipeMs)
            .putInt("jitterPct", jitterPct)
            .putInt("offsetPx", offsetPx)
            .putInt("maxRepeats", maxRepeats)
            .putBoolean("keepScreenOn", keepScreenOn)
            .putBoolean("firstImmediately", firstImmediately)
            .putInt("x1", x1).putInt("y1", y1)
            .putInt("x2", x2).putInt("y2", y2)
            .apply()
    }

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("autoclic", Context.MODE_PRIVATE)

        fun load(ctx: Context): Config {
            val p = prefs(ctx)
            val d = Config()
            return Config(
                intervalValue = p.getInt("intervalValue", d.intervalValue),
                unit = IntervalUnit.entries.getOrElse(p.getInt("unit", d.unit.ordinal)) { d.unit },
                action = Action.entries.getOrElse(p.getInt("action", d.action.ordinal)) { d.action },
                longPressMs = p.getInt("longPressMs", d.longPressMs),
                swipeMs = p.getInt("swipeMs", d.swipeMs),
                jitterPct = p.getInt("jitterPct", d.jitterPct),
                offsetPx = p.getInt("offsetPx", d.offsetPx),
                maxRepeats = p.getInt("maxRepeats", d.maxRepeats),
                keepScreenOn = p.getBoolean("keepScreenOn", d.keepScreenOn),
                firstImmediately = p.getBoolean("firstImmediately", d.firstImmediately),
                x1 = p.getInt("x1", -1), y1 = p.getInt("y1", -1),
                x2 = p.getInt("x2", -1), y2 = p.getInt("y2", -1),
            )
        }

        /** Guarda solo la posición de los objetivos (se llama al arrastrarlos). */
        fun savePositions(ctx: Context, x1: Int, y1: Int, x2: Int, y2: Int) {
            prefs(ctx).edit().putInt("x1", x1).putInt("y1", y1)
                .putInt("x2", x2).putInt("y2", y2).apply()
        }
    }
}
