package com.autoclic.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Compara una zona de la pantalla con la "pantalla de desconexión" que guardaste.
 * Se reduce la zona a una miniatura en grises (máx. 64 px) y se mide el parecido de 0 a 100.
 */
object Vision {
    private const val MAX = 64

    class Ref(val w: Int, val h: Int, val px: ByteArray)

    /** Miniatura en grises de la zona [r] (coordenadas 0..1). Si se da [tw]/[th] usa ese tamaño. */
    fun thumb(bmp: Bitmap, r: RectF, tw: Int = 0, th: Int = 0): Ref {
        val x = (r.left * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
        val y = (r.top * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
        val w = (r.width() * bmp.width).roundToInt().coerceIn(1, bmp.width - x)
        val h = (r.height() * bmp.height).roundToInt().coerceIn(1, bmp.height - y)
        val s = min(1f, MAX.toFloat() / max(w, h))
        val ow = if (tw > 0) tw else max(4, (w * s).roundToInt())
        val oh = if (th > 0) th else max(4, (h * s).roundToInt())
        val crop = Bitmap.createBitmap(bmp, x, y, w, h)
        val small = Bitmap.createScaledBitmap(crop, ow, oh, true)
        val px = IntArray(ow * oh); small.getPixels(px, 0, ow, 0, 0, ow, oh)
        val out = ByteArray(px.size) { i ->
            val c = px[i]
            ((Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000).toByte()
        }
        return Ref(ow, oh, out)
    }

    /** Parecido 0..100 entre la referencia y la pantalla actual. */
    fun similarity(ref: Ref, cur: Ref): Int {
        if (ref.w != cur.w || ref.h != cur.h) return 0
        val n = ref.px.size
        var ma = 0.0; var mb = 0.0
        for (i in 0 until n) { ma += ref.px[i].toInt() and 0xFF; mb += cur.px[i].toInt() and 0xFF }
        ma /= n; mb /= n
        var cov = 0.0; var va = 0.0; var vb = 0.0; var mad = 0.0
        for (i in 0 until n) {
            val a = (ref.px[i].toInt() and 0xFF) - ma
            val b = (cur.px[i].toInt() and 0xFF) - mb
            cov += a * b; va += a * a; vb += b * b
            mad += abs((ref.px[i].toInt() and 0xFF) - (cur.px[i].toInt() and 0xFF))
        }
        mad /= n
        // Diferencia directa de tonos (sirve para pantallas casi lisas, ej. negras).
        val byTone = (100 - mad * 100 / 128).coerceIn(0.0, 100.0)
        val sdA = sqrt(va / n)
        if (sdA < 6) return byTone.toInt()
        // Forma del contenido (letras, botones), aunque cambie un poco el brillo.
        val byShape = if (vb <= 0) 0.0 else (cov / sqrt(va * vb) * 100).coerceIn(0.0, 100.0)
        return (byShape * 0.8 + byTone * 0.2).toInt()
    }

    /** Agrega al perfil la zona elegida como pantalla marcada, con su acción. */
    fun addTo(p: Profile, bmp: Bitmap, r: RectF, action: DcAction): DcScreen {
        val n = p.dcScreens.size + 1
        val name = when (action) {
            DcAction.RECONNECT -> if (p.dcScreens.none { it.action == DcAction.RECONNECT }) "Desconexión" else "Desconexión $n"
            DcAction.STOP -> "Expulsión o baneo"
            DcAction.ALERT -> "Aviso $n"
        }
        val sc = DcScreen(name = name, rect = floatArrayOf(r.left, r.top, r.right, r.bottom),
            ref = encode(thumb(bmp, r)), land = bmp.width > bmp.height, action = action)
        p.dcScreens.add(sc)
        p.dcOn = true
        return sc
    }

    fun encode(r: Ref) = "${r.w},${r.h},${Base64.encodeToString(r.px, Base64.NO_WRAP)}"

    fun decode(s: String): Ref? = runCatching {
        val parts = s.split(",", limit = 3)
        Ref(parts[0].toInt(), parts[1].toInt(), Base64.decode(parts[2], Base64.NO_WRAP))
    }.getOrNull()
}

/** Muestra una captura y deja marcar con el dedo la zona que distingue la desconexión. */
class RegionPickerView(ctx: Context, private val bmp: Bitmap, initial: RectF?) : View(ctx) {
    /** Zona elegida en coordenadas 0..1 de la captura. */
    val rect = RectF(initial ?: RectF(0.15f, 0.35f, 0.85f, 0.6f))
    private val d = ctx.resources.displayMetrics.density
    private val dst = RectF()
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dim = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.ACCENT_LIGHT; style = Paint.Style.STROKE; strokeWidth = 3 * d }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    private var mode = 0 // 0 nada, 1 mover, 2 esquina, 3 nueva
    private var corner = 0
    private val start = PointF(); private val startRect = RectF()

    init { setBackgroundColor(Color.BLACK) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val s = min(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
        val bw = bmp.width * s; val bh = bmp.height * s
        dst.set((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2)
    }

    private fun toScreen(r: RectF) = RectF(dst.left + r.left * dst.width(), dst.top + r.top * dst.height(),
        dst.left + r.right * dst.width(), dst.top + r.bottom * dst.height())

    private fun toNorm(x: Float, y: Float) = PointF(
        ((x - dst.left) / dst.width()).coerceIn(0f, 1f), ((y - dst.top) / dst.height()).coerceIn(0f, 1f))

    override fun onDraw(c: Canvas) {
        c.drawBitmap(bmp, null, dst, bmpPaint)
        val r = toScreen(rect)
        c.drawRect(dst.left, dst.top, dst.right, r.top, dim)
        c.drawRect(dst.left, r.bottom, dst.right, dst.bottom, dim)
        c.drawRect(dst.left, r.top, r.left, r.bottom, dim)
        c.drawRect(r.right, r.top, dst.right, r.bottom, dim)
        c.drawRoundRect(r, 6 * d, 6 * d, line)
        for (p in corners(r)) c.drawCircle(p.x, p.y, 8 * d, knob)
    }

    private fun corners(r: RectF) = listOf(PointF(r.left, r.top), PointF(r.right, r.top), PointF(r.left, r.bottom), PointF(r.right, r.bottom))

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val n = toNorm(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = toScreen(rect)
                val near = corners(r).withIndex().minByOrNull { hypot(it.value.x - e.x, it.value.y - e.y) }!!
                start.set(n); startRect.set(rect)
                mode = when {
                    hypot(near.value.x - e.x, near.value.y - e.y) < 36 * d -> { corner = near.index; 2 }
                    r.contains(e.x, e.y) -> 1
                    else -> 3
                }
            }
            MotionEvent.ACTION_MOVE -> {
                when (mode) {
                    1 -> {
                        val dx = (n.x - start.x).coerceIn(-startRect.left, 1 - startRect.right)
                        val dy = (n.y - start.y).coerceIn(-startRect.top, 1 - startRect.bottom)
                        rect.set(startRect.left + dx, startRect.top + dy, startRect.right + dx, startRect.bottom + dy)
                    }
                    2 -> {
                        val l = if (corner % 2 == 0) n.x else startRect.left
                        val r = if (corner % 2 == 1) n.x else startRect.right
                        val t = if (corner < 2) n.y else startRect.top
                        val b = if (corner >= 2) n.y else startRect.bottom
                        setSorted(l, t, r, b)
                    }
                    3 -> setSorted(start.x, start.y, n.x, n.y)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                if (rect.width() < 0.03f || rect.height() < 0.03f) rect.set(startRect)
                mode = 0; invalidate()
            }
        }
        return true
    }

    private fun setSorted(a: Float, b: Float, c: Float, e: Float) = rect.set(min(a, c), min(b, e), max(a, c), max(b, e))

    companion object {
        /** Pantalla completa: captura + barra con instrucciones y botones. */
        fun screen(ctx: Context, bmp: Bitmap, initial: RectF?, onSave: (RectF, DcAction) -> Unit, onCancel: () -> Unit): FrameLayout {
            val picker = RegionPickerView(ctx, bmp, initial)
            var action = DcAction.RECONNECT
            lateinit var barRef: View
            return FrameLayout(ctx).apply {
                addView(picker, FrameLayout.LayoutParams(-1, -1))
                val bar = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    background = Ui.rounded(Ui.PANEL_BG, Ui.dp(ctx, 20).toFloat())
                    val p = Ui.dp(ctx, 12); setPadding(p + 2, p, p + 2, p)
                    addView(TextView(ctx).apply {
                        text = "Marca el mensaje y elige qué hacer"
                        setTextColor(Color.WHITE); textSize = 15f; setTypeface(typeface, android.graphics.Typeface.BOLD)
                    })
                    addView(TextView(ctx).apply {
                        text = "Encierra con el dedo algo que SOLO salga en esa pantalla (el texto o un botón). Cuando la vea:"
                        setTextColor(Ui.PANEL_HINT); textSize = 12.5f; maxWidth = Ui.dp(ctx, 300)
                        setPadding(0, Ui.dp(ctx, 3), 0, Ui.dp(ctx, 8))
                    })
                    // Qué hacer al ver esta pantalla.
                    val actionRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, Ui.dp(ctx, 8)) }
                    fun drawActions() {
                        actionRow.removeAllViews()
                        DcAction.entries.forEach { a ->
                            actionRow.addView(Ui.pillButton(ctx, "${a.emoji} ${a.label}", if (a == action) Ui.ACCENT_LIGHT else Ui.PANEL_BTN, small = true) {
                                action = a; drawActions()
                            })
                        }
                    }
                    drawActions()
                    addView(actionRow)
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(Ui.pillButton(ctx, "✓  Guardar", Ui.GREEN) { onSave(RectF(picker.rect), action) })
                        addView(Ui.pillButton(ctx, "Toda la pantalla", Ui.PANEL_BTN, small = true) {
                            picker.rect.set(0f, 0f, 1f, 1f); picker.invalidate()
                        })
                        addView(Ui.pillButton(ctx, "⇅", Ui.PANEL_BTN) {
                            // Mueve esta barra arriba/abajo para que no tape lo que quieres marcar.
                            val lp = barRef.layoutParams as FrameLayout.LayoutParams
                            val bottom = lp.gravity and Gravity.BOTTOM == Gravity.BOTTOM
                            lp.gravity = (if (bottom) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
                            barRef.layoutParams = lp
                        })
                        addView(Ui.pillButton(ctx, "✕", Ui.PANEL_BTN) { onCancel() })
                    })
                }
                barRef = bar
                addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    topMargin = Ui.dp(ctx, 16); bottomMargin = Ui.dp(ctx, 16)
                })
            }
        }
    }
}
