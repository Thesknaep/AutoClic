package com.autoclic.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Servicio de accesibilidad: muestra el panel flotante y los objetivos,
 * graba secuencias y ejecuta los gestos con dispatchGesture().
 */
class ClickService : AccessibilityService() {

    companion object {
        /** Instancia activa (null si el servicio no está habilitado en Ajustes). */
        var instance: ClickService? = null
            private set
    }

    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var cfg = Config()

    private var panel: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var statusText: TextView? = null
    private var playButton: Button? = null

    private var target1: TargetView? = null
    private var target1Params: WindowManager.LayoutParams? = null
    private var target2: TargetView? = null
    private var target2Params: WindowManager.LayoutParams? = null

    private var running = false
    private var count = 0
    private var nextAt = 0L

    // Secuencia grabada
    private var steps: List<Step> = emptyList()
    private var playing = false
    private var playGen = 0

    // Grabación
    private var recorder: RecorderView? = null
    private var recorderParams: WindowManager.LayoutParams? = null
    private var recToolbar: View? = null
    private var recCountText: TextView? = null

    // ---------- Ciclo de vida ----------

    override fun onServiceConnected() {
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        stop(); hideOverlay(); instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stop(); hideOverlay(); instance = null
        super.onDestroy()
    }

    // ---------- Overlay ----------

    fun showOverlay() {
        hideOverlay()
        cfg = Config.load(this)
        steps = Recording.load(this)
        val dm = resources.displayMetrics
        val size = dp(56)

        if (cfg.action != Action.SEQUENCE) {
            val x1 = if (cfg.x1 >= 0) cfg.x1 else dm.widthPixels / 2 - size / 2
            val y1 = if (cfg.y1 >= 0) cfg.y1 else dm.heightPixels / 2 - size / 2
            target1 = TargetView(this, "1", Color.rgb(229, 57, 53)).also { v ->
                target1Params = overlayParams(size, size, x1, y1).also { p ->
                    makeDraggable(v, p) { savePositions() }
                    wm.addView(v, p)
                }
            }

            if (cfg.action == Action.SWIPE) {
                val x2 = if (cfg.x2 >= 0) cfg.x2 else x1
                val y2 = if (cfg.y2 >= 0) cfg.y2 else (y1 - dm.heightPixels / 4).coerceAtLeast(0)
                target2 = TargetView(this, "2", Color.rgb(30, 136, 229)).also { v ->
                    target2Params = overlayParams(size, size, x2, y2).also { p ->
                        makeDraggable(v, p) { savePositions() }
                        wm.addView(v, p)
                    }
                }
            }
        }

        buildPanel()
        updateStatus()
    }

    fun hideOverlay() {
        closeRecorder(save = false)
        listOf(panel, target1, target2).forEach { v ->
            if (v != null) runCatching { wm.removeView(v) }
        }
        panel = null; target1 = null; target2 = null
        statusText = null; playButton = null
    }

    private fun buildPanel() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg()
            setPadding(dp(10), dp(6), dp(10), dp(8))
        }
        val handle = TextView(this).apply {
            text = "⠿ AutoClic · ${cfg.action.label}"
            setTextColor(Color.LTGRAY); textSize = 12f
            setPadding(0, dp(2), 0, dp(4))
        }
        statusText = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f }
        playButton = Button(this).apply {
            setOnClickListener { if (running) stop() else start() }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(playButton)
            if (cfg.action == Action.SEQUENCE) {
                addView(Button(this@ClickService).apply {
                    text = "● Grabar"
                    setOnClickListener { stop(); openRecorder() }
                })
            }
            addView(Button(this@ClickService).apply {
                text = "✕"
                setOnClickListener { stop(); hideOverlay() }
            })
        }
        layout.addView(handle); layout.addView(statusText); layout.addView(row)

        val p = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            dp(12), dp(80)
        )
        makeDraggable(handle, p, moveView = layout) {}
        panel = layout; panelParams = p
        wm.addView(layout, p)
    }

    private fun roundedBg() = GradientDrawable().apply {
        setColor(Color.argb(225, 33, 33, 33)); cornerRadius = dp(14).toFloat()
    }

    private fun overlayParams(w: Int, h: Int, x: Int, y: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }

    /** Permite arrastrar [touchView]; mueve la ventana [moveView] (por defecto la misma vista). */
    private fun makeDraggable(
        touchView: View, params: WindowManager.LayoutParams,
        moveView: View = touchView, onDone: () -> Unit
    ) {
        var startX = 0; var startY = 0; var downX = 0f; var downY = 0f
        touchView.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y; downX = e.rawX; downY = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt(); val dy = (e.rawY - downY).toInt()
                    if (abs(dx) > 2 || abs(dy) > 2) {
                        params.x = startX + dx; params.y = startY + dy
                        runCatching { wm.updateViewLayout(moveView, params) }
                    }
                }
                MotionEvent.ACTION_UP -> onDone()
            }
            true
        }
    }

    private fun savePositions() {
        Config.savePositions(
            this,
            target1Params?.x ?: -1, target1Params?.y ?: -1,
            target2Params?.x ?: cfg.x2, target2Params?.y ?: cfg.y2
        )
    }

    private fun setTouchable(v: View?, p: WindowManager.LayoutParams?, touchable: Boolean) {
        if (v == null || p == null) return
        p.flags = if (touchable)
            p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else
            p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(v, p) }
    }

    /** Mientras corre, los objetivos dejan pasar los toques (si no, se tocarían a sí mismos). */
    private fun setTargetsTouchable(touchable: Boolean) {
        listOf(target1 to target1Params, target2 to target2Params).forEach { (v, p) ->
            setTouchable(v, p, touchable)
            v?.alpha = if (touchable) 1f else 0.45f
        }
    }

    private fun setKeepScreenOn(on: Boolean) {
        val v = panel ?: return; val p = panelParams ?: return
        p.flags = if (on) p.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        else p.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        runCatching { wm.updateViewLayout(v, p) }
    }

    // ---------- Temporizador ----------

    private fun start() {
        cfg = Config.load(this)
        if (cfg.action == Action.SEQUENCE) {
            steps = Recording.load(this)
            if (steps.isEmpty()) {
                Toast.makeText(this, "Primero graba una secuencia con ● Grabar", Toast.LENGTH_LONG).show()
                return
            }
        } else if (target1 == null) return

        running = true; count = 0
        setTargetsTouchable(false)
        setKeepScreenOn(cfg.keepScreenOn)
        nextAt = SystemClock.elapsedRealtime() + if (cfg.firstImmediately) 300L else nextDelay()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun stop() {
        running = false
        playing = false
        playGen++
        handler.removeCallbacks(tick)
        setTargetsTouchable(true)
        setKeepScreenOn(false)
        updateStatus()
    }

    private fun nextDelay(): Long {
        val base = cfg.intervalMs.toDouble()
        val j = cfg.jitterPct.coerceIn(0, 90) / 100.0
        val factor = if (j > 0) 1 + Random.nextDouble(-j, j) else 1.0
        return (base * factor).toLong().coerceAtLeast(500L)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            // Si una secuencia aún se está reproduciendo, espera a que termine.
            if (now >= nextAt && !playing) {
                performAction()
                count++
                if (cfg.maxRepeats in 1..count && !playing) {
                    stop(); return
                }
                nextAt = now + nextDelay()
            }
            if (!playing && cfg.maxRepeats in 1..count) {
                stop(); return
            }
            updateStatus()
            val remaining = nextAt - SystemClock.elapsedRealtime()
            handler.postDelayed(this, remaining.coerceIn(50L, 1000L))
        }
    }

    private fun updateStatus() {
        val what = if (cfg.action == Action.SEQUENCE) " · ${steps.size} pasos" else ""
        statusText?.text = when {
            running && playing -> "Reproduciendo secuencia…  ·  Hechos: $count"
            running -> {
                val sec = ((nextAt - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 999) / 1000
                val limit = if (cfg.maxRepeats > 0) "/${cfg.maxRepeats}" else ""
                "Próximo en ${format(sec)}  ·  Hechos: $count$limit"
            }
            else -> "Detenido · cada ${cfg.intervalValue} ${cfg.unit.label}$what"
        }
        playButton?.text = if (running) "■ Detener" else "▶ Iniciar"
    }

    private fun format(totalSec: Long): String {
        val h = totalSec / 3600; val m = (totalSec % 3600) / 60; val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    // ---------- Gestos ----------

    private fun center(v: View): PointF {
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        return PointF(loc[0] + v.width / 2f, loc[1] + v.height / 2f)
    }

    private fun randomOffset(): PointF {
        val o = cfg.offsetPx
        if (o <= 0) return PointF(0f, 0f)
        return PointF(Random.nextInt(-o, o + 1).toFloat(), Random.nextInt(-o, o + 1).toFloat())
    }

    private fun withOffset(p: PointF): PointF {
        val d = randomOffset(); return PointF(p.x + d.x, p.y + d.y)
    }

    private fun performAction() {
        if (cfg.action == Action.SEQUENCE) {
            playSequence(steps); return
        }
        val t1 = target1 ?: return
        val p1 = withOffset(center(t1))
        val gesture = when (cfg.action) {
            Action.TAP -> taps(p1, 1)
            Action.DOUBLE_TAP -> taps(p1, 2)
            Action.TRIPLE_TAP -> taps(p1, 3)
            Action.LONG_PRESS -> single(pointPath(p1), cfg.longPressMs.toLong())
            Action.SWIPE -> {
                val p2 = withOffset(center(target2 ?: return))
                single(linePath(p1, p2), cfg.swipeMs.toLong())
            }
            Action.SWIPE_LEFT, Action.SWIPE_RIGHT, Action.SWIPE_UP, Action.SWIPE_DOWN ->
                single(linePath(p1, directionalEnd(p1, cfg.action)), cfg.swipeMs.toLong())
            Action.SEQUENCE -> return
        }
        dispatchGesture(gesture, null, null)
    }

    /** Punto final de un deslizamiento por dirección, partiendo del objetivo 1. */
    private fun directionalEnd(p: PointF, a: Action): PointF {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat(); val h = dm.heightPixels.toFloat()
        val dx = w * 0.45f; val dy = h * 0.35f
        val end = when (a) {
            Action.SWIPE_LEFT -> PointF(p.x - dx, p.y)
            Action.SWIPE_RIGHT -> PointF(p.x + dx, p.y)
            Action.SWIPE_UP -> PointF(p.x, p.y - dy)
            else -> PointF(p.x, p.y + dy)
        }
        return PointF(end.x.coerceIn(5f, w - 5f), end.y.coerceIn(5f, h - 5f))
    }

    /** Reproduce los pasos uno tras otro, respetando las pausas grabadas. */
    private fun playSequence(list: List<Step>) {
        if (list.isEmpty()) return
        playing = true
        val gen = ++playGen
        val shift = randomOffset() // misma variación para toda la secuencia
        fun runStep(i: Int) {
            if (gen != playGen || !running) return
            if (i >= list.size) { playing = false; updateStatus(); return }
            val s = list[i]
            val delay = if (i == 0) 0L else s.delayMs.coerceIn(0L, 10 * 60_000L)
            handler.postDelayed({
                if (gen != playGen || !running) return@postDelayed
                val ok = dispatchGesture(stepGesture(s, shift), object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) = runStep(i + 1)
                    override fun onCancelled(g: GestureDescription?) = runStep(i + 1)
                }, null)
                if (!ok) runStep(i + 1)
            }, delay)
        }
        runStep(0)
        updateStatus()
    }

    private fun stepGesture(s: Step, shift: PointF): GestureDescription {
        val pts = s.points.map { PointF(it.x + shift.x, it.y + shift.y) }
        val path = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (k in 1 until pts.size) lineTo(pts[k].x, pts[k].y)
        }
        return single(path, s.durationMs)
    }

    private fun single(path: Path, durationMs: Long) = GestureDescription.Builder()
        .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(30L, 59_000L)))
        .build()

    /** N toques rápidos en el mismo punto, dentro de un solo gesto (sirve para doble/triple toque). */
    private fun taps(p: PointF, n: Int): GestureDescription {
        val b = GestureDescription.Builder()
        for (i in 0 until n) {
            b.addStroke(GestureDescription.StrokeDescription(pointPath(p), i * 120L, 40L))
        }
        return b.build()
    }

    private fun pointPath(p: PointF) = Path().apply { moveTo(p.x, p.y) }
    private fun linePath(a: PointF, b: PointF) = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------- Grabación ----------

    /**
     * Pone una capa transparente sobre toda la pantalla que captura tus toques y deslizamientos.
     * Cada gesto se guarda y, al instante, se "pasa" a la app de abajo para que reaccione
     * como siempre (así puedes grabar una secuencia de varias pantallas).
     */
    private fun openRecorder() {
        closeRecorder(save = false)
        panel?.visibility = View.GONE

        val rec = RecorderView(this)
        val rp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        rec.onGesture = { step -> passThrough(step) }
        wm.addView(rec, rp)
        recorder = rec; recorderParams = rp

        // Barra de herramientas encima de la capa de grabación.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg()
            setPadding(dp(10), dp(6), dp(10), dp(8))
        }
        val handle = TextView(this).apply {
            text = "⠿ ● Grabando: haz tus toques en la pantalla"
            setTextColor(Color.rgb(255, 138, 128)); textSize = 12f
        }
        recCountText = TextView(this).apply { setTextColor(Color.WHITE); text = "0 pasos" }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Button(this@ClickService).apply {
                text = "✓ Guardar"; setOnClickListener { closeRecorder(save = true) }
            })
            addView(Button(this@ClickService).apply {
                text = "↶ Quitar último"; setOnClickListener { rec.undo(); updateRecCount() }
            })
            addView(Button(this@ClickService).apply {
                text = "✕"; setOnClickListener { closeRecorder(save = false) }
            })
        }
        bar.addView(handle); bar.addView(recCountText); bar.addView(row)
        val bp = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            dp(12), dp(40)
        )
        makeDraggable(handle, bp, moveView = bar) {}
        wm.addView(bar, bp)
        recToolbar = bar
    }

    /** Envía el gesto grabado a la app de abajo: la capa deja pasar toques mientras se ejecuta. */
    private fun passThrough(step: Step) {
        updateRecCount()
        val rec = recorder ?: return
        setTouchable(rec, recorderParams, false)
        val restore = { if (recorder === rec) setTouchable(rec, recorderParams, true) }
        val ok = dispatchGesture(stepGesture(step, PointF(0f, 0f)), object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { handler.postDelayed(restore, 50) }
            override fun onCancelled(g: GestureDescription?) { handler.postDelayed(restore, 50) }
        }, null)
        if (!ok) restore()
    }

    private fun updateRecCount() {
        recCountText?.text = "${recorder?.steps?.size ?: 0} pasos (se van ejecutando en la app de abajo)"
    }

    private fun closeRecorder(save: Boolean) {
        val rec = recorder
        if (save && rec != null) {
            if (rec.steps.isEmpty()) {
                Toast.makeText(this, "No grabaste ningún paso", Toast.LENGTH_SHORT).show()
            } else {
                Recording.save(this, rec.steps.toList())
                steps = Recording.load(this)
                Toast.makeText(this, "Secuencia guardada: ${steps.size} pasos", Toast.LENGTH_SHORT).show()
            }
        }
        listOf(rec, recToolbar).forEach { v -> if (v != null) runCatching { wm.removeView(v) } }
        recorder = null; recorderParams = null; recToolbar = null; recCountText = null
        panel?.visibility = View.VISIBLE
        updateStatus()
    }

    /** Capa de grabación: convierte cada toque/deslizamiento en un [Step] y lo dibuja. */
    private class RecorderView(ctx: Context) : View(ctx) {
        val steps = mutableListOf<Step>()
        var onGesture: ((Step) -> Unit)? = null

        private val current = mutableListOf<PointF>()
        private var downTime = 0L
        private var lastUpTime = 0L
        private val tapSlop = 12f * ctx.resources.displayMetrics.density // menos de esto = toque

        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 82, 82); strokeWidth = 6f; style = Paint.Style.STROKE
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 255, 82, 82) }
        private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 30f; isFakeBoldText = true
        }

        init { setBackgroundColor(Color.argb(40, 255, 0, 0)) }

        fun undo() { if (steps.isNotEmpty()) { steps.removeAt(steps.lastIndex); invalidate() } }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val p = PointF(e.rawX, e.rawY)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    current.clear(); current.add(p); downTime = e.eventTime
                }
                MotionEvent.ACTION_MOVE -> {
                    val last = current.lastOrNull() ?: return true
                    if (hypot(p.x - last.x, p.y - last.y) > 15f && current.size < 80) current.add(p)
                    invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    current.add(p)
                    val first = current.first()
                    val moved = current.maxOf { hypot(it.x - first.x, it.y - first.y) }
                    val pts = if (moved < tapSlop) listOf(first) else current.toList()
                    val dur = (e.eventTime - downTime).coerceAtLeast(40L)
                    val delay = if (steps.isEmpty()) 0L else (downTime - lastUpTime).coerceAtLeast(50L)
                    lastUpTime = e.eventTime
                    val step = Step(pts, dur, delay)
                    steps.add(step); current.clear(); invalidate()
                    onGesture?.invoke(step)
                }
                MotionEvent.ACTION_CANCEL -> { current.clear(); invalidate() }
            }
            return true
        }

        override fun onDraw(c: Canvas) {
            val loc = IntArray(2); getLocationOnScreen(loc)
            val ox = loc[0].toFloat(); val oy = loc[1].toFloat()
            steps.forEachIndexed { i, s ->
                if (s.points.size > 1) {
                    val path = Path()
                    path.moveTo(s.points[0].x - ox, s.points[0].y - oy)
                    s.points.drop(1).forEach { path.lineTo(it.x - ox, it.y - oy) }
                    c.drawPath(path, line)
                    val end = s.points.last()
                    c.drawCircle(end.x - ox, end.y - oy, 10f, dot)
                }
                val a = s.points[0]
                c.drawCircle(a.x - ox, a.y - oy, 26f, dot)
                c.drawText("${i + 1}", a.x - ox, a.y - oy + 10f, num)
            }
            if (current.size > 1) {
                val path = Path()
                path.moveTo(current[0].x - ox, current[0].y - oy)
                current.drop(1).forEach { path.lineTo(it.x - ox, it.y - oy) }
                c.drawPath(path, line)
            }
        }
    }

    // ---------- Vista del objetivo (punto de mira) ----------

    private class TargetView(ctx: Context, private val label: String, private val color: Int) : View(ctx) {
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 5f; this.color = color
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.argb(70, Color.red(color), Color.green(color), Color.blue(color))
        }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE; textAlign = Paint.Align.CENTER; isFakeBoldText = true
        }

        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f; val r = width / 2f - 4f
            c.drawCircle(cx, cy, r, fill)
            c.drawCircle(cx, cy, r, ring)
            c.drawLine(cx - r * 0.5f, cy, cx + r * 0.5f, cy, ring)
            c.drawLine(cx, cy - r * 0.5f, cx, cy + r * 0.5f, ring)
            text.textSize = width / 4f
            c.drawText(label, cx + r * 0.55f, cy - r * 0.35f, text)
        }
    }
}
