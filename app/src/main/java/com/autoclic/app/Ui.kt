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
    val BG = Color.rgb(244, 245, 248)
    val CARD = Color.WHITE
    val TEXT = Color.rgb(27, 29, 33)
    val TEXT2 = Color.rgb(107, 114, 128)
    val LINE = Color.rgb(226, 229, 235)
    val ACCENT = Color.rgb(37, 99, 235)
    val ACCENT_BG = Color.rgb(232, 240, 254)
    val GREEN = Color.rgb(22, 163, 74)
    val GREEN_BG = Color.rgb(230, 246, 236)
    val ORANGE_BG = Color.rgb(255, 243, 224)
    val ORANGE = Color.rgb(194, 101, 0)
    val RED = Color.rgb(220, 38, 38)
    val WHITE = Color.WHITE
    val PANEL_BG = Color.argb(235, 24, 26, 31)
    val PANEL_BTN = Color.rgb(55, 59, 68)
    val PANEL_HINT = Color.rgb(190, 195, 205)
    val REC_RED = Color.rgb(255, 120, 120)

    fun dp(ctx: Context, v: Number) = (v.toFloat() * ctx.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radius: Float, strokeColor: Int? = null, strokePx: Int = 0, dashed: Boolean = false) =
        GradientDrawable().apply {
            setColor(color); cornerRadius = radius
            if (strokeColor != null) {
                if (dashed) setStroke(strokePx, strokeColor, strokePx * 4f, strokePx * 3f) else setStroke(strokePx, strokeColor)
            }
        }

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

    fun card(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(CARD, dp(ctx, 18).toFloat(), LINE, dp(ctx, 1))
        val p = dp(ctx, 16); setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(ctx, 12) }
    }

    fun text(ctx: Context, s: CharSequence, size: Float = 15f, color: Int = TEXT, bold: Boolean = false) =
        TextView(ctx).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(0f, 1.15f)
        }

    /** Chip seleccionable. */
    fun chip(ctx: Context, s: String, selected: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
        text = s; textSize = 14f; gravity = Gravity.CENTER
        setTextColor(if (selected) ACCENT else TEXT)
        if (selected) setTypeface(typeface, Typeface.BOLD)
        background = rounded(if (selected) ACCENT_BG else CARD, dp(ctx, 18).toFloat(),
            if (selected) ACCENT else LINE, dp(ctx, if (selected) 1.5 else 1))
        val h = dp(ctx, 8); val w = dp(ctx, 14); setPadding(w, h, w, h)
        setOnClickListener { onClick() }
    }

    /** Fila de chips que salta de línea cuando no caben. */
    fun chipRow(ctx: Context, chips: List<View>): View = FlowLayout(ctx, dp(ctx, 8)).apply { chips.forEach { addView(it) } }

    fun primaryButton(ctx: Context, s: String, color: Int = ACCENT, onClick: () -> Unit) = TextView(ctx).apply {
        text = s; textSize = 16f; setTextColor(WHITE); gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(color, dp(ctx, 16).toFloat())
        val h = dp(ctx, 14); setPadding(h, h, h, h)
        setOnClickListener { onClick() }
    }

    fun secondaryButton(ctx: Context, s: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = s; textSize = 15f; setTextColor(TEXT); gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(CARD, dp(ctx, 16).toFloat(), LINE, dp(ctx, 1))
        val h = dp(ctx, 13); setPadding(h, h, h, h)
        setOnClickListener { onClick() }
    }
}

/** Contenedor simple que pone los hijos en filas y salta de línea. */
class FlowLayout(ctx: Context, private val gap: Int) : android.view.ViewGroup(ctx) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            measureChild(c, MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), hSpec)
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            x += c.measuredWidth + gap
            rowH = maxOf(rowH, c.measuredHeight)
        }
        setMeasuredDimension(MeasureSpec.getSize(wSpec), y + rowH + paddingTop + paddingBottom)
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
