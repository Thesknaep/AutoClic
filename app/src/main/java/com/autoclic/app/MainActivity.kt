package com.autoclic.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/** Pantalla de configuración. Interfaz creada en código para no depender de librerías externas. */
class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var intervalValue: EditText
    private lateinit var unitSpinner: Spinner
    private lateinit var actionSpinner: Spinner
    private lateinit var longPressMs: EditText
    private lateinit var swipeMs: EditText
    private lateinit var jitter: EditText
    private lateinit var offset: EditText
    private lateinit var maxRepeats: EditText
    private lateinit var keepScreenOn: CheckBox
    private lateinit var firstImmediately: CheckBox
    private lateinit var longRow: View
    private lateinit var swipeRow: View
    private lateinit var actionHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = Config.load(this)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(32))
        }

        status = TextView(this).apply { textSize = 15f; setPadding(0, 0, 0, dp(8)) }
        root.addView(status)
        root.addView(button("Abrir ajustes de accesibilidad") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        section("Cada cuánto tiempo")
        intervalValue = number(c.intervalValue)
        unitSpinner = spinner(IntervalUnit.entries.map { it.label }, c.unit.ordinal)
        root.addView(row(intervalValue, unitSpinner))

        section("Qué hacer")
        actionSpinner = spinner(Action.entries.map { it.label }, c.action.ordinal)
        root.addView(actionSpinner)

        longPressMs = number(c.longPressMs)
        longRow = labeled("Duración al mantener (ms)", longPressMs)
        swipeMs = number(c.swipeMs)
        swipeRow = labeled("Duración del deslizamiento (ms)", swipeMs)
        actionHint = TextView(this).apply { setTextColor(Color.DKGRAY); setPadding(0, dp(4), 0, 0) }
        root.addView(actionHint)
        actionSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = refreshRows()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        section("Opciones extra")
        jitter = number(c.jitterPct)
        labeled("Variación aleatoria del tiempo (± %)", jitter)
        offset = number(c.offsetPx)
        labeled("Variación aleatoria de la posición (± px)", offset)
        maxRepeats = number(c.maxRepeats)
        labeled("Detener después de N acciones (0 = nunca)", maxRepeats)
        keepScreenOn = CheckBox(this).apply {
            text = "Mantener la pantalla encendida mientras funciona"; isChecked = c.keepScreenOn
        }
        root.addView(keepScreenOn)
        firstImmediately = CheckBox(this).apply {
            text = "Hacer la primera acción al instante"; isChecked = c.firstImmediately
        }
        root.addView(firstImmediately)

        root.addView(button("Guardar y mostrar panel flotante") { saveAndShow() }.apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(20)
        })
        root.addView(TextView(this).apply {
            setPadding(0, dp(12), 0, 0); setTextColor(Color.DKGRAY)
            text = "Cómo se usa: arrastra el círculo rojo (1) hasta donde quieres tocar. " +
                "En \"Secuencia grabada\" no hay círculos: usa ● Grabar en el panel. " +
                "Pulsa ▶ Iniciar en el panel. Mientras funciona, los círculos se vuelven " +
                "transparentes y no se pueden mover: pulsa ■ Detener para moverlos."
        })

        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(root) })
        refreshRows()
    }

    override fun onResume() {
        super.onResume()
        val on = ClickService.instance != null
        status.text = if (on) "✅ Servicio activo" else
            "⚠️ Servicio desactivado. Actívalo en Accesibilidad → AutoClic."
        status.setTextColor(if (on) Color.rgb(46, 125, 50) else Color.rgb(198, 40, 40))
        refreshRows() // actualiza el número de pasos grabados
    }

    private fun refreshRows() {
        val a = Action.entries[actionSpinner.selectedItemPosition]
        longRow.visibility = if (a == Action.LONG_PRESS) View.VISIBLE else View.GONE
        swipeRow.visibility = if (a.usesSwipeDuration) View.VISIBLE else View.GONE
        actionHint.text = when {
            a == Action.SEQUENCE -> {
                val n = Recording.load(this).size
                "Secuencia guardada: $n pasos. En el panel flotante pulsa ● Grabar, haz tus " +
                    "toques y deslizamientos (se ejecutan en la app de abajo mientras grabas) " +
                    "y pulsa ✓ Guardar. Luego ▶ Iniciar la repite cada intervalo, con las mismas pausas."
            }
            a.isDirectionalSwipe -> "El deslizamiento empieza en el círculo rojo (1). Ponlo en el centro de lo que quieres pasar."
            a == Action.SWIPE -> "Arrastra el rojo (1) al inicio y el azul (2) al final del deslizamiento."
            else -> ""
        }
        actionHint.visibility = if (actionHint.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun saveAndShow() {
        val c = Config.load(this) // conserva las posiciones guardadas
        c.intervalValue = intervalValue.int(10).coerceAtLeast(1)
        c.unit = IntervalUnit.entries[unitSpinner.selectedItemPosition]
        c.action = Action.entries[actionSpinner.selectedItemPosition]
        c.longPressMs = longPressMs.int(800)
        c.swipeMs = swipeMs.int(300)
        c.jitterPct = jitter.int(0).coerceIn(0, 90)
        c.offsetPx = offset.int(0).coerceAtLeast(0)
        c.maxRepeats = maxRepeats.int(0).coerceAtLeast(0)
        c.keepScreenOn = keepScreenOn.isChecked
        c.firstImmediately = firstImmediately.isChecked
        c.save(this)

        val service = ClickService.instance
        if (service == null) {
            Toast.makeText(this, "Primero activa AutoClic en Accesibilidad", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        service.stop()
        service.showOverlay()
        moveTaskToBack(true) // vuelve a la app que quieres tocar
    }

    // ---------- Helpers de interfaz ----------

    private fun EditText.int(def: Int) = text.toString().trim().toIntOrNull() ?: def

    private fun section(title: String) = root.addView(TextView(this).apply {
        text = title; textSize = 17f; setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(4))
    })

    private fun number(v: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER; setText(v.toString()); minEms = 4
    }

    private fun spinner(items: List<String>, sel: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(sel)
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }

    private fun labeled(label: String, field: EditText): View {
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(TextView(this@MainActivity).apply { text = label }, LinearLayout.LayoutParams(0, -2, 2f))
            addView(field, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(l)
        return l
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
