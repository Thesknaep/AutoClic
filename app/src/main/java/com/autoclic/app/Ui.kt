package com.autoclic.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Colores y piezas de interfaz reutilizables (sin librerías externas). */
object Ui {
    // Colores de la pantalla (cambian con el modo oscuro). El panel del juego siempre es oscuro.
    var dark = false
        private set
    var BG = 0; var CARD = 0; var TEXT = 0; var TEXT2 = 0; var LINE = 0
    var ACCENT = 0; var ACCENT_DARK = 0; var ACCENT_BG = 0
    var GREEN = 0; var GREEN_BG = 0; var ORANGE = 0; var ORANGE_BG = 0; var RED = 0
    val ACCENT_LIGHT = Color.rgb(116, 150, 255)
    val GREEN_LIGHT = Color.rgb(74, 222, 128)
    val ORANGE_LIGHT = Color.rgb(251, 176, 59)
    val WHITE = Color.WHITE
    val WHITE_SOFT = Color.argb(210, 255, 255, 255)
    val WHITE_GLASS = Color.argb(46, 255, 255, 255)

    init { setDark(false) }

    fun setDark(on: Boolean) {
        dark = on
        if (!on) {
            BG = Color.rgb(243, 244, 248); CARD = Color.WHITE
            TEXT = Color.rgb(22, 24, 29); TEXT2 = Color.rgb(104, 110, 124); LINE = Color.rgb(228, 231, 237)
            ACCENT = Color.rgb(59, 91, 219); ACCENT_DARK = Color.rgb(40, 62, 170); ACCENT_BG = Color.rgb(234, 239, 253)
            GREEN = Color.rgb(18, 150, 84); GREEN_BG = Color.rgb(229, 246, 236)
            ORANGE = Color.rgb(194, 101, 0); ORANGE_BG = Color.rgb(255, 243, 224)
            RED = Color.rgb(220, 38, 38)
        } else {
            BG = Color.rgb(14, 16, 20); CARD = Color.rgb(27, 30, 37)
            TEXT = Color.rgb(236, 238, 243); TEXT2 = Color.rgb(150, 157, 172); LINE = Color.rgb(45, 49, 59)
            ACCENT = Color.rgb(92, 122, 240); ACCENT_DARK = Color.rgb(40, 56, 140); ACCENT_BG = Color.rgb(33, 42, 74)
            GREEN = Color.rgb(22, 163, 74); GREEN_BG = Color.rgb(21, 50, 35)
            ORANGE = Color.rgb(251, 176, 59); ORANGE_BG = Color.rgb(58, 41, 16)
            RED = Color.rgb(248, 113, 113)
        }
    }

    /** Decide el modo según el ajuste (0 sistema, 1 claro, 2 oscuro). */
    fun applyTheme(ctx: Context) {
        val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        setDark(when (Store.theme(ctx)) { 1 -> false; 2 -> true; else -> night })
    }

    val PANEL_BG = Color.argb(238, 22, 24, 30)
    val PANEL_BTN = Color.rgb(54, 58, 68)
    val PANEL_HINT = Color.rgb(190, 195, 205)
    val REC_RED = Color.rgb(255, 120, 120)

    /** Color suave de fondo para el ícono de cada modo. */
    fun modeTint(m: Mode) = if (dark) when (m) {
        Mode.GUARD -> Color.rgb(35, 45, 80)
        Mode.RECORDED -> Color.rgb(70, 30, 38)
        Mode.SWIPE -> Color.rgb(22, 55, 42)
        else -> Color.rgb(65, 48, 20)
    } else when (m) {
        Mode.GUARD -> Color.rgb(232, 238, 255)
        Mode.RECORDED -> Color.rgb(255, 235, 238)
        Mode.SWIPE -> Color.rgb(232, 247, 240)
        else -> Color.rgb(255, 244, 230)
    }

    fun dp(ctx: Context, v: Number) = (v.toFloat() * ctx.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radius: Float, strokeColor: Int? = null, strokePx: Int = 0, dashed: Boolean = false) =
        GradientDrawable().apply {
            setColor(color); cornerRadius = radius
            if (strokeColor != null) {
                if (dashed) setStroke(strokePx, strokeColor, strokePx * 4f, strokePx * 3f) else setStroke(strokePx, strokeColor)
            }
        }

    fun gradient(from: Int, to: Int, radius: Float) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(from, to)).apply { cornerRadius = radius }

    /** Botón redondeado para el panel flotante. */
    fun pillButton(ctx: Context, text: String, color: Int, small: Boolean = false, onClick: () -> Unit) =
        TextView(ctx).apply {
            this.text = text
            setTextColor(WHITE)
            textSize = if (small) 12.5f else 14f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            val h = dp(ctx, if (small) 8 else 10); val w = dp(ctx, if (small) 12 else 16)
            setPadding(w, h, w, h)
            minWidth = dp(ctx, 44)
            background = rounded(color, dp(ctx, 20).toFloat())
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(ctx, 6) }
            setOnClickListener { onClick() }
        }

    /** Botón circular pequeño (píldora en el juego). */
    fun roundIcon(ctx: Context, text: String, color: Int, onClick: () -> Unit) = TextView(ctx).apply {
        this.text = text; setTextColor(WHITE); textSize = 15f; gravity = Gravity.CENTER
        background = rounded(color, dp(ctx, 20).toFloat())
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40)).apply { marginStart = dp(ctx, 4) }
        setOnClickListener { onClick() }
    }

    fun card(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(CARD, dp(ctx, 20).toFloat())
        elevation = dp(ctx, 1).toFloat()
        val p = dp(ctx, 16); setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(ctx, 12) }
    }

    fun text(ctx: Context, s: CharSequence, size: Float = 15f, color: Int = TEXT, bold: Boolean = false) =
        TextView(ctx).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(0f, 1.15f)
        }

    /** Título de sección con número en círculo: "① ¿Qué hace?". */
    fun stepTitle(ctx: Context, n: Int, s: String) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(ctx, 12))
        addView(TextView(ctx).apply {
            text = n.toString(); setTextColor(WHITE); textSize = 13f; gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            background = rounded(ACCENT, dp(ctx, 13).toFloat())
        }, LinearLayout.LayoutParams(dp(ctx, 26), dp(ctx, 26)).apply { marginEnd = dp(ctx, 10) })
        addView(text(ctx, s, 17f, bold = true))
    }

    /** Cuadrado con emoji sobre fondo de color (íconos de perfiles y opciones). */
    fun iconBubble(ctx: Context, emoji: String, bg: Int, sizeDp: Int = 48) = TextView(ctx).apply {
        text = emoji; textSize = sizeDp * 0.42f; gravity = Gravity.CENTER
        background = rounded(bg, dp(ctx, sizeDp * 0.32f).toFloat())
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp)).apply { marginEnd = dp(ctx, 12) }
    }

    /** Etiqueta pequeña de estado ("✓ Activo", "Falta permiso"). */
    fun badge(ctx: Context, s: String, fg: Int, bg: Int) = text(ctx, s, 12.5f, fg, bold = true).apply {
        background = rounded(bg, dp(ctx, 12).toFloat())
        setPadding(dp(ctx, 10), dp(ctx, 5), dp(ctx, 10), dp(ctx, 5))
    }

    /** Chip seleccionable. */
    fun chip(ctx: Context, s: String, selected: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
        text = s; textSize = 14f; gravity = Gravity.CENTER
        setTextColor(if (selected) WHITE else TEXT)
        if (selected) setTypeface(typeface, Typeface.BOLD)
        background = if (selected) rounded(ACCENT, dp(ctx, 18).toFloat())
        else rounded(BG, dp(ctx, 18).toFloat())
        val h = dp(ctx, 9); val w = dp(ctx, 15); setPadding(w, h, w, h)
        setOnClickListener { onClick() }
    }

    /** Fila de chips que salta de línea cuando no caben. */
    fun chipRow(ctx: Context, chips: List<View>): View = FlowLayout(ctx, dp(ctx, 8)).apply { chips.forEach { addView(it) } }

    fun primaryButton(ctx: Context, s: String, color: Int = ACCENT, onClick: () -> Unit) = TextView(ctx).apply {
        text = s; textSize = 16.5f; setTextColor(WHITE); gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(color, dp(ctx, 18).toFloat())
        val h = dp(ctx, 15); setPadding(h, h, h, h)
        setOnClickListener { onClick() }
    }

    fun secondaryButton(ctx: Context, s: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = s; textSize = 15.5f; setTextColor(ACCENT); gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(ACCENT_BG, dp(ctx, 18).toFloat())
        val h = dp(ctx, 14); setPadding(h, h, h, h)
        setOnClickListener { onClick() }
    }
}

/** Contenedor simple que pone los hijos en filas y salta de línea. */
class FlowLayout(ctx: Context, private val gap: Int, private val maxWidthPx: Int = 0) : android.view.ViewGroup(ctx) {
    private fun limit(spec: Int): Int {
        val w = MeasureSpec.getSize(spec)
        val avail = if (MeasureSpec.getMode(spec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else w
        return (if (maxWidthPx > 0) minOf(avail, maxWidthPx) else avail) - paddingLeft - paddingRight
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = limit(wSpec)
        var x = 0; var y = 0; var rowH = 0; var used = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            measureChild(c, MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), hSpec)
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            used = maxOf(used, x + c.measuredWidth)
            x += c.measuredWidth + gap
            rowH = maxOf(rowH, c.measuredHeight)
        }
        val w = if (MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(wSpec)
        else used + paddingLeft + paddingRight
        setMeasuredDimension(w, y + rowH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            c.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + c.measuredWidth, paddingTop + y + c.measuredHeight)
            x += c.measuredWidth + gap
            rowH = maxOf(rowH, c.measuredHeight)
        }
    }
}
