package com.autoclic.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.PointF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Corazón de la app: muestra el panel y los círculos, decide cuándo actuar,
 * vigila que el juego siga abierto y ejecuta los gestos.
 */
class ClickService : AccessibilityService() {

    companion object {
        var instance: ClickService? = null
            private set
    }

    private enum class State { SETUP, WAITING, ACTING, OUTSIDE, CONTROL, REOPENING, RECONNECTING, RECORDING }

    private sealed class Item {
        class Gest(val groups: List<Group>) : Item()
        class Cmd(val text: String) : Item()
        class Wait(val ms: Long) : Item()
    }

    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var player: GesturePlayer
    private var imePkgs = setOf<String>()
    private var eventPkg = ""

    var profile: Profile? = null
        private set
    private var state = State.SETUP
    private var nextAt = 0L
    private var count = 0
    private var outsideSince = 0L
    private var controlUntil = 0L
    private var cycleGen = 0
    private var issueText = ""
    private var issueUntil = 0L

    private var panel: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var statusView: TextView? = null
    private val markers = LinkedHashMap<String, Pair<MarkerView, WindowManager.LayoutParams>>()
    private val centers = HashMap<String, PointF>()

    private var recorder: RecorderView? = null
    private var recorderParams: WindowManager.LayoutParams? = null
    private var recBar: View? = null
    private var recCount: TextView? = null
    private var dotView: View? = null

    // Detección de desconexión
    private var dcRefCache: Vision.Ref? = null
    private var dcNextAt = 0L
    private var dcHits = 0
    private var dcBusy = false
    private var dcFailNotified = false
    private var reconnects = 0
    private var picker: View? = null

    // ---------------- Ciclo de vida ----------------

    override fun onServiceConnected() {
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        player = GesturePlayer(this, handler)
        imePkgs = runCatching {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .enabledInputMethodList.map { it.packageName }.toSet()
        }.getOrDefault(emptySet())
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui" || pkg in imePkgs) return
        eventPkg = pkg
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean { closeAll(); instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { closeAll(); instance = null; super.onDestroy() }

    val isRunning get() = state != State.SETUP && state != State.RECORDING

    // ---------------- Abrir / cerrar un perfil ----------------

    /** Llamado desde la pantalla principal: abre el panel para este perfil. */
    fun openProfile(p: Profile) {
        closeAll(stopKeepAlive = false)
        profile = p
        state = State.SETUP
        showMarkers()
        buildPanel()
        if (p.gamePkg.isNotEmpty()) launchGame(p)
    }

    fun closeAll(stopKeepAlive: Boolean = true) {
        stopRun()
        closeRecorder(null)
        closePicker()
        if (stopKeepAlive) KeepAliveService.stop(this)
        markers.values.forEach { (v, _) -> runCatching { wm.removeView(v) } }
        markers.clear()
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null; panelParams = null; statusView = null
        profile = null
        handler.removeCallbacksAndMessages(null)
    }

    private fun launchGame(p: Profile): Boolean {
        val i = packageManager.getLaunchIntentForPackage(p.gamePkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { startActivity(i); true }.getOrDefault(false)
    }

    // ---------------- Iniciar / detener ----------------

    private fun start() {
        val p = profile ?: return
        if (p.mode == Mode.RECORDED && p.recording.isEmpty()) {
            toast("Primero graba tus toques con ⏺ Grabar"); return
        }
        // Guarda el centro de cada círculo antes de esconderlos.
        centers.clear()
        markers.forEach { (name, pair) -> centers[name] = pair.first.centerOnScreen() }
        setMarkersVisible(false)
        count = 0; outsideSince = 0; reconnects = 0
        dcRefCache = if (p.dcOn && p.hasDcRef) Vision.decode(p.dcRef) else null
        dcHits = 0; dcFailNotified = false
        dcNextAt = now() + 10_000
        if (p.dcOn && !p.hasDcRef) toast("Detección de desconexión: falta marcar la pantalla (📸)")
        state = State.WAITING
        nextAt = now() + if (p.firstNow) 1500L else nextDelay(p)
        buildPanel()
        applyScreenFlags()
        handler.removeCallbacks(tick); handler.post(tick)
    }

    private fun stopRun() {
        cancelCycle()
        handler.removeCallbacks(tick)
        if (state != State.RECORDING) state = State.SETUP
        applyScreenFlags()
    }

    /** Detener desde el panel: vuelve a la configuración con los círculos visibles. */
    private fun stopToSetup() {
        stopRun()
        setMarkersVisible(true)
        buildPanel()
    }

    private fun cancelCycle() {
        cycleGen++
        if (::player.isInitialized) player.cancel()
    }

    private fun toggleControl() {
        val p = profile ?: return
        if (state == State.CONTROL) {
            state = State.WAITING; nextAt = now() + 2000
        } else {
            cancelCycle()
            state = State.CONTROL
            controlUntil = now() + p.takeControlMin * 60_000L
            toast("Tienes el control por ${p.takeControlMin} min")
        }
        updateStatus()
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun nextDelay(p: Profile): Long {
        val base = p.intervalSec.coerceAtLeast(1) * 1000.0
        val j = p.jitterPct.coerceIn(0, 90) / 100.0
        val f = if (j > 0) 1 + Random.nextDouble(-j, j) else 1.0
        return (base * f).toLong().coerceAtLeast(1000L)
    }

    private val tick = object : Runnable {
        override fun run() {
            val p = profile ?: return
            if (!isRunning) return
            val t = now()
            val screenOn = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

            // Vigilar que el juego esté en pantalla.
            if (p.gamePkg.isNotEmpty() && state != State.REOPENING && state != State.RECONNECTING && state != State.CONTROL && screenOn) {
                val inGame = foregroundPkg() == p.gamePkg
                if (!inGame) {
                    if (outsideSince == 0L) outsideSince = t
                    if (state != State.OUTSIDE && t - outsideSince > 3000) { cancelCycle(); state = State.OUTSIDE }
                    if (state == State.OUTSIDE && p.reopen && t - outsideSince > p.reopenAfterMin * 60_000L) reopenGame(p)
                } else {
                    outsideSince = 0
                    if (state == State.OUTSIDE) { state = State.WAITING; nextAt = max(nextAt, t + 3000) }
                }
            }

            // Revisar cada cierto tiempo si el servidor te desconectó.
            if (state == State.WAITING && screenOn && dcRefCache != null && !dcBusy && t >= dcNextAt) {
                dcNextAt = t + p.dcEverySec * 1000L
                checkDisconnect(p)
            }

            when (state) {
                State.CONTROL -> if (t >= controlUntil) { state = State.WAITING; nextAt = t + 2000 }
                State.WAITING -> if (t >= nextAt && screenOn && !dcBusy) runCycle(p)
                else -> {}
            }
            updateStatus()
            handler.postDelayed(this, 1000)
        }
    }

    private fun runCycle(p: Profile) {
        state = State.ACTING
        val g = ++cycleGen
        runItems(buildCycle(p), 0, g) {
            if (g != cycleGen) return@runItems
            count++
            if (p.maxRepeats in 1..count) { stopToSetup(); toast("Listo: $count repeticiones"); return@runItems }
            state = State.WAITING
            nextAt = now() + nextDelay(p)
            updateStatus()
        }
    }

    private fun runItems(items: List<Item>, i: Int, g: Int, done: () -> Unit) {
        if (g != cycleGen) return
        if (i >= items.size) { done(); return }
        val next = { runItems(items, i + 1, g, done) }
        when (val it = items[i]) {
            is Item.Gest -> player.play(it.groups) { next() }
            is Item.Wait -> handler.postDelayed({ next() }, it.ms)
            is Item.Cmd -> typeCommand(it.text, g, next)
        }
    }

    // ---------------- Qué hacer en cada ciclo ----------------

    private fun m(name: String): PointF? = centers[name]

    private fun buildCycle(p: Profile): List<Item> {
        val off = randomOffset(p)
        fun one(vararg t: Track) = listOf(Item.Gest(listOf(Group(0, t.toList()).shifted(off.x, off.y))))
        val p1 = m("p1")
        return when (p.mode) {
            Mode.TAP -> if (p1 == null) emptyList() else one(G.tap(p1))
            Mode.DOUBLE_TAP -> if (p1 == null) emptyList() else one(G.tap(p1, 0), G.tap(p1, 130))
            Mode.LONG_PRESS -> if (p1 == null) emptyList() else one(G.tap(p1, 0, p.longPressMs.toLong()))
            Mode.SWIPE -> {
                if (p1 == null) emptyList() else {
                    val end = if (p.swipeDir == Dir.CUSTOM) m("p2") ?: p1 else dirEnd(p1, p.swipeDir)
                    one(G.swipe(p1, end, p.swipeMs.toLong()))
                }
            }
            Mode.RECORDED -> listOf(Item.Gest(p.recording.map { it.shifted(off.x, off.y) }))
            Mode.GUARD -> buildGuard(p)
        }
    }

    private fun buildGuard(p: Profile): List<Item> {
        val r = dp(p.joySizeDp).toFloat()
        val joy = m("joy"); val cam = m("cam"); val btn = m("btn")
        val acts = mutableListOf<() -> List<Item>>()

        if (p.gSteps && joy != null) acts += {
            val d = Dir.entries.filter { it != Dir.CUSTOM }.random()
            val ms = (p.gStepMs * Random.nextDouble(0.7, 1.3)).toLong()
            val go = PointF(joy.x + d.dx * r, joy.y + d.dy * r)
            val back = PointF(joy.x - d.dx * r, joy.y - d.dy * r)
            listOf(Item.Gest(listOf(
                G.group(0, G.hold(joy, go, ms)),
                G.group(Random.nextLong(300, 900), G.hold(joy, back, ms)),
            )))
        }
        if (p.gCamera && cam != null) acts += {
            val w = screenSize().x
            val dx = (if (Random.nextBoolean()) 1 else -1) * w * Random.nextDouble(0.06, 0.16).toFloat()
            val dy = Random.nextDouble(-0.02, 0.02).toFloat() * w
            val a = cam; val b = PointF(cam.x + dx, cam.y + dy)
            val groups = mutableListOf(G.group(0, G.swipe(a, b, Random.nextLong(350, 700))))
            if (Random.nextBoolean()) groups += G.group(Random.nextLong(800, 2500), G.swipe(b, a, Random.nextLong(350, 700)))
            listOf(Item.Gest(groups))
        }
        if (p.gButton && btn != null) acts += {
            listOf(Item.Gest(listOf(
                G.group(0, G.tap(btn)),
                G.group(Random.nextLong(1500, 5000), G.tap(btn)),
            )))
        }

        val items = mutableListOf<Item>()
        val n = if (acts.size <= 1) acts.size else Random.nextInt(1, min(2, acts.size) + 1)
        acts.shuffled().take(n).forEach { a -> items += a(); items += Item.Wait(Random.nextLong(600, 1800)) }

        val cmds = p.commandList
        if (p.gCommands && cmds.isNotEmpty() && m("chat") != null && (items.isEmpty() || Random.nextFloat() < 0.35f)) {
            items += Item.Cmd(cmds.random()); items += Item.Wait(1000)
        }
        if (p.gAnchor && joy != null && p.anchorDir != Dir.CUSTOM) {
            val to = PointF(joy.x + p.anchorDir.dx * r, joy.y + p.anchorDir.dy * r)
            items += Item.Gest(listOf(G.group(300, G.hold(joy, to, p.anchorMs.toLong()))))
        }
        return items
    }

    private fun randomOffset(p: Profile): PointF {
        val o = p.offsetPx
        if (o <= 0 || p.mode == Mode.GUARD) return PointF(0f, 0f)
        return PointF(Random.nextInt(-o, o + 1).toFloat(), Random.nextInt(-o, o + 1).toFloat())
    }

    private fun dirEnd(a: PointF, d: Dir): PointF {
        val s = screenSize()
        val end = PointF(a.x + d.dx * s.x * 0.4f, a.y + d.dy * s.y * 0.35f)
        return PointF(end.x.coerceIn(5f, s.x - 5f), end.y.coerceIn(5f, s.y - 5f))
    }

    // ---------------- Escribir comandos ----------------

    private fun typeCommand(text: String, g: Int, done: () -> Unit) {
        val p = profile ?: return done()
        val chat = m("chat") ?: return done()
        player.play(listOf(G.group(0, G.tap(chat)))) {
            handler.postDelayed(inner@{
                if (g != cycleGen) return@inner
                val node = findInput()
                if (node == null) {
                    issue("No encontré el cuadro del chat. Revisa el círculo 'Chat'.")
                    done(); return@inner
                }
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    issue("El chat de este juego no deja escribir automáticamente")
                }
                handler.postDelayed(send@{
                    if (g != cycleGen) return@send
                    val sendBtn = m("send")
                    if (p.needSend && sendBtn != null) {
                        player.play(listOf(G.group(0, G.tap(sendBtn)))) { handler.postDelayed(done, 500) }
                    } else {
                        val sent = Build.VERSION.SDK_INT >= 30 &&
                            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                        if (!sent) issue("No se envió solo: activa 'Tocar botón Enviar'")
                        handler.postDelayed(done, 500)
                    }
                }, 400)
            }, 900)
        }
    }

    private fun findInput(): AccessibilityNodeInfo? {
        findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it }
        val roots = runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList()) +
            listOfNotNull(rootInActiveWindow)
        for (root in roots) {
            val queue = ArrayDeque<AccessibilityNodeInfo>(); queue.add(root)
            var seen = 0
            while (queue.isNotEmpty() && seen < 400) {
                val n = queue.removeFirst(); seen++
                if (n.isEditable && n.isVisibleToUser) return n
                for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    // ---------------- Vigilar y reabrir el juego ----------------

    private fun foregroundPkg(): String {
        val apps = runCatching { windows }.getOrNull()
            ?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION } ?: emptyList()
        val w = apps.firstOrNull { it.isFocused } ?: apps.firstOrNull { it.isActive } ?: apps.maxByOrNull { it.layer }
        return w?.root?.packageName?.toString() ?: eventPkg
    }

    private fun reopenGame(p: Profile) {
        cancelCycle()
        state = State.REOPENING
        if (!launchGame(p)) {
            issue("No pude abrir el juego"); state = State.OUTSIDE; outsideSince = now(); return
        }
        handler.postDelayed({
            if (state != State.REOPENING) return@postDelayed
            if (foregroundPkg() != p.gamePkg) { state = State.OUTSIDE; outsideSince = now(); return@postDelayed }
            outsideSince = 0
            dcNextAt = now() + 30_000
            if (p.reconnect.isNotEmpty()) {
                state = State.ACTING
                val g = ++cycleGen
                player.play(p.reconnect) { if (g == cycleGen) { state = State.WAITING; nextAt = now() + 5000 } }
            } else {
                state = State.WAITING; nextAt = now() + 5000
            }
        }, p.reconnectWaitSec * 1000L)
    }

    // ---------------- Detectar desconexión ----------------

    /** Saca una captura sin el panel encima (el panel se oculta un instante). */
    private fun grabClean(cb: (android.graphics.Bitmap?) -> Unit) {
        val pv = panel
        pv?.visibility = View.INVISIBLE
        handler.postDelayed({
            Screen.grab(this) { bmp -> pv?.visibility = View.VISIBLE; cb(bmp) }
        }, 150)
    }

    /** Parecido (0..100) entre la pantalla actual y la de desconexión, o -1 si no se pudo medir. */
    private fun measure(p: Profile, ref: Vision.Ref, cb: (Int) -> Unit) {
        grabClean { bmp ->
            if (bmp == null) { cb(-1); return@grabClean }
            val r = p.dcRectF()
            // Si la captura guardada era horizontal y ahora la pantalla está vertical (o al revés), no se compara.
            if ((bmp.width > bmp.height) != p.dcLand) { cb(0); return@grabClean }
            cb(Vision.similarity(ref, Vision.thumb(bmp, r, ref.w, ref.h)))
        }
    }

    private fun checkDisconnect(p: Profile) {
        val ref = dcRefCache ?: return
        if (p.gamePkg.isNotEmpty() && foregroundPkg() != p.gamePkg) return
        if (!Screen.canGrab()) {
            if (!dcFailNotified) { dcFailNotified = true; issue("Sin permiso de captura: inicia el perfil desde la app") }
            return
        }
        dcBusy = true
        measure(p, ref) { sim ->
            dcBusy = false
            if (profile !== p || state != State.WAITING) return@measure
            if (sim < 0) {
                if (!dcFailNotified) { dcFailNotified = true; issue("No pude revisar la pantalla") }
                return@measure
            }
            if (sim >= p.dcMin) {
                dcHits++
                if (dcHits >= 2) { dcHits = 0; reconnectNow(p) }
                else dcNextAt = now() + 4000   // confirma de nuevo en 4 s para no equivocarse
            } else dcHits = 0
        }
    }

    private fun reconnectNow(p: Profile) {
        cancelCycle()
        reconnects++
        if (p.reconnect.isEmpty()) {
            issue("Te desconectaron, pero no grabaste la reconexión (🔁)")
            dcNextAt = now() + 120_000; return
        }
        state = State.RECONNECTING
        updateStatus()
        val g = ++cycleGen
        player.play(p.reconnect) {
            if (g != cycleGen) return@play
            state = State.WAITING
            nextAt = max(nextAt, now() + p.reconnectWaitSec * 1000L)
            dcNextAt = now() + p.reconnectWaitSec * 1000L + 15_000
            updateStatus()
        }
    }

    /** Botón 📸: captura la pantalla actual y abre el marcador de zona. */
    private fun captureReference() {
        val p = profile ?: return
        if (!Screen.canGrab()) { toast("Inicia el perfil desde la app y acepta el permiso de captura"); return }
        setMarkersVisible(false)
        grabClean { bmp ->
            if (bmp == null) { setMarkersVisible(true); toast("No pude sacar la captura. Inténtalo otra vez."); return@grabClean }
            openPicker(p, bmp)
        }
    }

    private fun openPicker(p: Profile, bmp: android.graphics.Bitmap) {
        panel?.let { it.visibility = View.GONE; setTouchable(it, panelParams, false) }
        val initial = if (p.hasDcRef) p.dcRectF() else null
        val v = RegionPickerView.screen(this, bmp, initial, onSave = { r ->
            saveReference(p, bmp, r)
            closePicker(); backFromPicker()
        }, onCancel = { closePicker(); backFromPicker() })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(v, lp)
        picker = v
    }

    private fun saveReference(p: Profile, bmp: android.graphics.Bitmap, r: android.graphics.RectF) {
        Vision.applyTo(p, bmp, r)
        Store.save(this, p)
        toast("Listo. Ahora la app reconoce esa pantalla.")
    }

    private fun closePicker() {
        picker?.let { runCatching { wm.removeView(it) } }
        picker = null
    }

    private fun backFromPicker() {
        panel?.let { it.visibility = View.VISIBLE; setTouchable(it, panelParams, true) }
        setMarkersVisible(true)
        buildPanel()
    }

    /** Botón 🔍: dice qué tan parecida está la pantalla ahora a la de desconexión. */
    private fun testDetection() {
        val p = profile ?: return
        val ref = (if (p.hasDcRef) Vision.decode(p.dcRef) else null) ?: run { toast("Primero marca la pantalla con 📸"); return }
        setMarkersVisible(false)
        measure(p, ref) { sim ->
            setMarkersVisible(true)
            when {
                sim < 0 -> toast("No pude sacar la captura")
                sim >= p.dcMin -> toast("Parecido $sim % → la app diría: DESCONECTADO")
                else -> toast("Parecido $sim % → la app diría: conectado (necesita ${p.dcMin} %)")
            }
        }
    }

    // ---------------- Panel flotante ----------------

    private fun buildPanel() {
        val p = profile ?: return
        val layout = panel ?: LinearLayout(this).also { l ->
            val params = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, dp(12), dp(60))
            panel = l; panelParams = params
            wm.addView(l, params)
        }
        layout.removeAllViews()
        val params = panelParams!!

        if (isRunning) {
            // Píldora mínima mientras funciona: ● estado · ✋ tomar control · ■ detener
            layout.orientation = LinearLayout.HORIZONTAL
            layout.gravity = Gravity.CENTER_VERTICAL
            layout.background = Ui.rounded(Ui.PANEL_BG, dp(24).toFloat())
            layout.setPadding(dp(12), dp(5), dp(5), dp(5))
            val dot = View(this).apply { background = Ui.rounded(Ui.GREEN_LIGHT, dp(5).toFloat()) }
            dotView = dot
            layout.addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
            val status = TextView(this).apply {
                setTextColor(Ui.WHITE); textSize = 13.5f; setPadding(0, 0, dp(10), 0)
                setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            }
            statusView = status
            layout.addView(status)
            layout.addView(Ui.roundIcon(this, "✋", Ui.PANEL_BTN) { toggleControl() })
            layout.addView(Ui.roundIcon(this, "■", Ui.RED) { stopToSetup() })
            makeDraggable(status, params, layout)
            makeDraggable(dot, params, layout)
        } else {
            dotView = null
            layout.orientation = LinearLayout.VERTICAL
            layout.gravity = Gravity.NO_GRAVITY
            layout.background = Ui.rounded(Ui.PANEL_BG, dp(22).toFloat())
            layout.setPadding(dp(16), dp(12), dp(16), dp(14))
            val title = TextView(this).apply {
                text = "⠿   ${p.mode.emoji}  ${p.name}"; setTextColor(Ui.WHITE); textSize = 15.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            layout.addView(title)

            // Pasos numerados: qué falta hacer antes de iniciar.
            val steps = mutableListOf<String>()
            if (markers.isNotEmpty()) steps += "Arrastra cada círculo sobre su botón del juego"
            if (p.mode == Mode.RECORDED && p.recording.isEmpty()) steps += "Toca ⏺ Grabar y haz tus toques"
            if (p.gamePkg.isNotEmpty() && (p.reopen || p.dcOn) && p.reconnect.isEmpty()) steps += "Graba cómo reconectar (🔁)"
            if (p.dcOn && !p.hasDcRef) steps += "Cuando salga la pantalla de desconexión, toca 📸"
            steps += "Toca ▶ Iniciar"
            layout.addView(TextView(this).apply {
                setTextColor(Ui.PANEL_HINT); textSize = 12.5f; setPadding(0, dp(6), 0, dp(10))
                maxWidth = dp(280); setLineSpacing(0f, 1.2f)
                text = steps.mapIndexed { i, s -> "${i + 1}.  $s" }.joinToString("\n")
            })

            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(Ui.pillButton(this, "▶  Iniciar", Ui.GREEN) { start() })
            if (p.mode == Mode.RECORDED) {
                val label = if (p.recording.isEmpty()) "⏺  Grabar" else "⏺  Regrabar"
                row.addView(Ui.pillButton(this, label, Ui.PANEL_BTN) { openRecorder(false) })
            }
            row.addView(Ui.pillButton(this, "✕", Ui.PANEL_BTN) { closeAll() })
            layout.addView(row)

            val extras = mutableListOf<View>()
            if (p.gamePkg.isNotEmpty() && (p.reopen || p.dcOn)) {
                val label = if (p.reconnect.isEmpty()) "🔁 Grabar reconexión" else "🔁 Reconexión ✓"
                extras += Ui.pillButton(this, label, Ui.PANEL_BTN, small = true) { openRecorder(true) }
            }
            if (p.dcOn) {
                extras += Ui.pillButton(this, if (p.hasDcRef) "📸 Desconexión ✓" else "📸 Marcar desconexión", Ui.PANEL_BTN, small = true) { captureReference() }
                if (p.hasDcRef) extras += Ui.pillButton(this, "🔍 Probar", Ui.PANEL_BTN, small = true) { testDetection() }
            }
            if (extras.isNotEmpty()) {
                layout.addView(FlowLayout(this, dp(6), maxWidthPx = dp(290)).apply {
                    setPadding(0, dp(8), 0, 0)
                    extras.forEach { v -> (v.layoutParams as? LinearLayout.LayoutParams)?.marginEnd = 0; addView(v) }
                })
            }
            makeDraggable(title, params, layout)
        }
        runCatching { wm.updateViewLayout(layout, params) }
        updateStatus()
    }

    private fun updateStatus() {
        val v = statusView ?: return
        val p = profile ?: return
        val t = now()
        val rc = if (reconnects > 0) "  🔁$reconnects" else ""
        val text = when (state) {
            State.WAITING -> "${clock(nextAt - t)} · $count" + (if (p.maxRepeats > 0) "/${p.maxRepeats}" else "") + rc
            State.ACTING -> "Actuando… · $count$rc"
            State.OUTSIDE -> {
                val left = p.reopenAfterMin * 60_000L - (t - outsideSince)
                if (p.reopen) "Fuera · reabre en ${clock(left)}" else "Fuera del juego"
            }
            State.CONTROL -> "Tu control · ${clock(controlUntil - t)}"
            State.REOPENING -> "Abriendo el juego…"
            State.RECONNECTING -> "Reconectando…"
            else -> ""
        }
        val warn = t < issueUntil
        v.text = if (warn) "⚠ $issueText" else text
        dotView?.background = Ui.rounded(when {
            warn -> Ui.RED
            state == State.WAITING -> Ui.GREEN_LIGHT
            state == State.ACTING -> Ui.ACCENT_LIGHT
            state == State.RECONNECTING || state == State.REOPENING -> Ui.ACCENT_LIGHT
            else -> Ui.ORANGE_LIGHT
        }, dp(5).toFloat())
    }

    private fun clock(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        val h = s / 3600; val mi = (s % 3600) / 60; val se = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, mi, se) else "%02d:%02d".format(mi, se)
    }

    private fun issue(msg: String) {
        issueText = msg; issueUntil = now() + 8000
        toast(msg); updateStatus()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    /** Pantalla encendida y brillo mínimo mientras funciona. */
    private fun applyScreenFlags() {
        val v = panel ?: return; val lp = panelParams ?: return
        val p = profile
        val on = isRunning && p != null
        lp.flags = if (on && p!!.keepScreenOn) lp.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        else lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        lp.screenBrightness = if (on && p!!.dimScreen) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        runCatching { wm.updateViewLayout(v, lp) }
    }

    // ---------------- Círculos ----------------

    private fun showMarkers() {
        val p = profile ?: return
        val s = screenSize()
        for (name in p.neededMarkers()) {
            val info = MarkerView.info(name)
            val ring = if (name == "joy") dp(p.joySizeDp) else 0
            val v = MarkerView(this, info.first, info.second, ring)
            val (w, h) = v.windowSize()
            val saved = p.markers[name]
            val def = MarkerView.defaultFraction(name)
            val x = saved?.get(0) ?: (s.x * def.first - w / 2f).toInt()
            val y = saved?.get(1) ?: (s.y * def.second - h / 2f).toInt()
            val lp = overlayParams(w, h, x, y)
            makeDraggable(v, lp, v) { saveMarker(name, lp) }
            wm.addView(v, lp)
            markers[name] = v to lp
        }
    }

    private fun saveMarker(name: String, lp: WindowManager.LayoutParams) {
        val p = profile ?: return
        p.markers[name] = intArrayOf(lp.x, lp.y)
        Store.save(this, p)
    }

    private fun setMarkersVisible(visible: Boolean) {
        markers.values.forEach { (v, lp) ->
            v.visibility = if (visible) View.VISIBLE else View.GONE
            setTouchable(v, lp, visible)
        }
    }

    // ---------------- Grabación ----------------

    private fun openRecorder(forReconnect: Boolean) {
        val p = profile ?: return
        stopRun()
        state = State.RECORDING
        setMarkersVisible(false)
        panel?.let { it.visibility = View.GONE; setTouchable(it, panelParams, false) }

        val rec = RecorderView(this)
        val rp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        rec.onGroup = { grp -> passThrough(rec, grp) }
        wm.addView(rec, rp)
        recorder = rec; recorderParams = rp

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.PANEL_BG, dp(22).toFloat())
            setPadding(dp(14), dp(10), dp(14), dp(12))
        }
        val title = TextView(this).apply {
            text = if (forReconnect) "⠿  ⏺ Grabando reconexión" else "⠿  ⏺ Grabando"
            setTextColor(Ui.REC_RED); textSize = 14f
        }
        recCount = TextView(this).apply {
            setTextColor(Ui.PANEL_HINT); textSize = 12.5f; setPadding(0, dp(4), 0, dp(8)); maxWidth = dp(260)
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Ui.pillButton(this, "✓ Guardar", Ui.GREEN) {
            val groups = rec.groups.toList()
            if (groups.isEmpty()) toast("No grabaste nada") else {
                if (forReconnect) p.reconnect = groups else p.recording = groups
                Store.save(this, p)
                toast("Guardado: ${groups.size} pasos")
            }
            closeRecorder(true)
        })
        row.addView(Ui.pillButton(this, "↶", Ui.PANEL_BTN) { rec.undo(); updateRecCount() })
        row.addView(Ui.pillButton(this, "✕", Ui.PANEL_BTN) { closeRecorder(true) })
        bar.addView(title); bar.addView(recCount); bar.addView(row)
        val bp = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, dp(12), dp(24))
        makeDraggable(title, bp, bar)
        wm.addView(bar, bp)
        recBar = bar
        updateRecCount()
    }

    private fun updateRecCount() {
        val n = recorder?.groups?.size ?: 0
        recCount?.text = if (n == 0) "Haz tus toques y deslizamientos. Puedes usar varios dedos. " +
            "Cada gesto se repite en el juego al soltar el dedo."
        else "$n pasos grabados · ↶ quita el último"
    }

    /** Envía al juego el gesto que acabas de hacer (la capa deja pasar los toques mientras tanto). */
    private fun passThrough(rec: RecorderView, grp: Group) {
        updateRecCount()
        setTouchable(rec, recorderParams, false)
        player.play(listOf(Group(0, grp.tracks))) {
            if (recorder === rec) {
                setTouchable(rec, recorderParams, true)
                rec.readyAt = SystemClock.uptimeMillis()
            }
        }
    }

    /** [backToSetup] = true vuelve a mostrar el panel y los círculos. */
    private fun closeRecorder(backToSetup: Boolean?) {
        if (::player.isInitialized) player.cancel()
        listOf(recorder, recBar).forEach { v -> if (v != null) runCatching { wm.removeView(v) } }
        recorder = null; recorderParams = null; recBar = null; recCount = null
        if (state == State.RECORDING) state = State.SETUP
        if (backToSetup == true) {
            panel?.let { it.visibility = View.VISIBLE; setTouchable(it, panelParams, true) }
            setMarkersVisible(true)
            buildPanel()
        }
    }

    // ---------------- Utilidades de ventanas ----------------

    private fun overlayParams(w: Int, h: Int, x: Int, y: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }

    private fun setTouchable(v: View, lp: WindowManager.LayoutParams?, touchable: Boolean) {
        lp ?: return
        lp.flags = if (touchable) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun makeDraggable(handleView: View, lp: WindowManager.LayoutParams, moveView: View, onDone: () -> Unit = {}) {
        var sx = 0; var sy = 0; var dx0 = 0f; var dy0 = 0f
        handleView.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; dx0 = e.rawX; dy0 = e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - dx0).toInt(); val dy = (e.rawY - dy0).toInt()
                    if (abs(dx) > 2 || abs(dy) > 2) {
                        lp.x = sx + dx; lp.y = sy + dy
                        runCatching { wm.updateViewLayout(moveView, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> onDone()
            }
            true
        }
    }

    private fun screenSize(): Point {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds; Point(b.width(), b.height())
        } else {
            @Suppress("DEPRECATION")
            Point().also { wm.defaultDisplay.getRealSize(it) }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
