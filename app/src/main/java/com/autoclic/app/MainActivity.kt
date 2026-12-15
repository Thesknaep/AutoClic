package com.autoclic.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Pantalla principal: lista de perfiles y editor. Interfaz hecha en código, sin librerías. */
class MainActivity : Activity() {

    private var editing: Profile? = null
    private var isNew = false
    private var showMore = false
    private var scroll: ScrollView? = null

    // Campos de texto del editor (se leen antes de redibujar o guardar).
    private var nameField: EditText? = null
    private var commandsField: EditText? = null
    private var repeatsField: EditText? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
    }

    override fun onResume() {
        super.onResume()
        val e = editing
        if (e == null) renderHome() else renderEditor(e)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (editing != null) { editing = null; renderHome() } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun dp(v: Number) = Ui.dp(this, v)

    private fun page(keepScroll: Boolean = false, build: LinearLayout.() -> Unit) {
        val y = if (keepScroll) scroll?.scrollY ?: 0 else 0
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(40))
        }
        root.build()
        val sv = ScrollView(this).apply {
            fitsSystemWindows = true; setBackgroundColor(Ui.BG); isFillViewport = true; addView(root)
        }
        scroll = sv
        setContentView(sv)
        if (y > 0) sv.post { sv.scrollTo(0, y) }
    }

    private fun LinearLayout.gap(h: Int) = addView(View(context), LinearLayout.LayoutParams(-1, dp(h)))

    // =====================================================================
    // INICIO
    // =====================================================================

    private fun renderHome() {
        editing = null
        nameField = null; commandsField = null; repeatsField = null
        val profiles = Store.all(this)
        page {
            addView(Ui.text(context, "AutoClic", 30f, bold = true))
            addView(Ui.text(context, "Toques automáticos, a tu ritmo.", 15f, Ui.TEXT2))
            gap(18)

            if (ClickService.instance == null) addView(permissionCard())
            else addView(Ui.text(context, "✓  Permiso activo", 14f, Ui.GREEN, bold = true).apply {
                background = Ui.rounded(Ui.GREEN_BG, dp(14).toFloat())
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(16) }
            })

            addView(Ui.text(context, "Tus perfiles", 19f, bold = true))
            gap(10)
            if (profiles.isEmpty()) {
                addView(Ui.text(context, "Aún no tienes perfiles. Elige uno para empezar:", 15f, Ui.TEXT2))
                gap(10)
                templates().forEach { (mode, title, desc) -> addView(templateCard(mode, title, desc)) }
            } else {
                profiles.forEach { addView(profileCard(it)) }
                addView(Ui.text(context, "＋  Nuevo perfil", 16f, Ui.ACCENT, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = Ui.rounded(Ui.BG, dp(18).toFloat(), Ui.ACCENT, dp(1.5), dashed = true)
                    setPadding(dp(16), dp(18), dp(16), dp(18))
                    setOnClickListener { chooseTemplate() }
                })
                gap(10)
                addView(Ui.text(context, "Mantén presionado un perfil para duplicarlo o eliminarlo.", 13f, Ui.TEXT2))
            }
        }
    }

    private fun permissionCard() = Ui.card(this).apply {
        background = Ui.rounded(Ui.ORANGE_BG, dp(18).toFloat())
        addView(Ui.text(context, "Falta un permiso", 17f, Ui.ORANGE, bold = true))
        addView(Ui.text(context, "Activa AutoClic en Accesibilidad para que pueda tocar la pantalla por ti.", 15f, Ui.TEXT).apply {
            setPadding(0, dp(4), 0, dp(12))
        })
        addView(Ui.primaryButton(context, "Activar permiso") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        addView(Ui.text(context, "¿El interruptor sale en gris? Toca aquí", 14f, Ui.ACCENT, bold = true).apply {
            setPadding(0, dp(12), 0, 0)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                Toast.makeText(context, "Toca ⋮ (arriba a la derecha) → Permitir ajustes restringidos", Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun profileCard(p: Profile) = Ui.card(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(Ui.text(context, p.mode.emoji, 24f).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.BG, dp(14).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(50)).apply { marginEnd = dp(12) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, p.name, 17f, bold = true))
            addView(Ui.text(context, p.summary(), 13.5f, Ui.TEXT2))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.text(context, "▶", 18f, Ui.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.GREEN, dp(24).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { startProfile(p) }
        })
        setOnClickListener { edit(p, false) }
        setOnLongClickListener { profileMenu(p); true }
    }

    private fun profileMenu(p: Profile) {
        AlertDialog.Builder(this).setTitle(p.name)
            .setItems(arrayOf("Editar", "Duplicar", "Eliminar")) { _, i ->
                when (i) {
                    0 -> edit(p, false)
                    1 -> { val c = p.copy(); c.id = java.util.UUID.randomUUID().toString(); c.name = "${p.name} (copia)"; Store.save(this, c); renderHome() }
                    2 -> confirmDelete(p)
                }
            }.show()
    }

    private fun confirmDelete(p: Profile) {
        AlertDialog.Builder(this).setTitle("¿Eliminar \"${p.name}\"?")
            .setMessage("Se borrará el perfil y sus grabaciones.")
            .setPositiveButton("Eliminar") { _, _ ->
                Store.delete(this, p.id)
                if (ClickService.instance?.profile?.id == p.id) ClickService.instance?.closeAll()
                editing = null; renderHome()
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun templates() = listOf(
        Triple(Mode.GUARD, "🛡️  Anti-AFK para juegos", "Mueve al personaje un poco para que no lo saquen"),
        Triple(Mode.TAP, "👆  Toque cada cierto tiempo", "Un toque en el punto que elijas"),
        Triple(Mode.SWIPE, "↕️  Deslizar", "Pasar videos, fotos o páginas"),
        Triple(Mode.RECORDED, "⏺️  Grabar mis toques", "Repite exactamente lo que hagas"),
    )

    private fun templateCard(mode: Mode, title: String, desc: String) = Ui.card(this).apply {
        addView(Ui.text(context, title, 16f, bold = true))
        addView(Ui.text(context, desc, 14f, Ui.TEXT2))
        setOnClickListener { edit(Profile.template(mode), true) }
    }

    private fun chooseTemplate() {
        val t = templates()
        AlertDialog.Builder(this).setTitle("¿Qué quieres crear?")
            .setItems(t.map { "${it.second}\n${it.third}" }.toTypedArray()) { _, i ->
                edit(Profile.template(t[i].first), true)
            }.show()
    }

    private fun startProfile(p: Profile) {
        val svc = ClickService.instance
        if (svc == null) {
            Toast.makeText(this, "Primero activa el permiso de AutoClic", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); return
        }
        svc.openProfile(p)
        if (p.gamePkg.isEmpty()) moveTaskToBack(true)
    }

    // =====================================================================
    // EDITOR
    // =====================================================================

    private fun edit(p: Profile, new: Boolean) {
        editing = p.copy(); isNew = new; showMore = false
        renderEditor(editing!!)
    }

    /** Lee los campos de texto al perfil en edición. */
    private fun collect(p: Profile) {
        nameField?.let { p.name = it.text.toString().trim().ifEmpty { "Perfil" } }
        commandsField?.let { p.commands = it.text.toString() }
        repeatsField?.let { p.maxRepeats = it.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0 }
    }

    private fun rerender() { val p = editing ?: return; collect(p); renderEditor(p, keepScroll = true) }

    private fun renderEditor(p: Profile, keepScroll: Boolean = false) {
        page(keepScroll) {
            addView(Ui.text(context, "←  Volver", 15f, Ui.TEXT2, bold = true).apply {
                setPadding(0, dp(2), dp(20), dp(10))
                setOnClickListener { editing = null; renderHome() }
            }, LinearLayout.LayoutParams(-2, -2))
            addView(Ui.text(context, if (isNew) "Nuevo perfil" else "Editar perfil", 26f, bold = true))
            gap(14)

            // Nombre
            addView(Ui.card(context).apply {
                addView(label("Nombre"))
                nameField = EditText(context).apply {
                    setText(p.name); textSize = 17f; setSingleLine()
                    background = Ui.rounded(Ui.BG, dp(12).toFloat())
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                addView(nameField)
            })

            // Qué hace
            addView(Ui.card(context).apply {
                addView(label("¿Qué hace?"))
                Mode.entries.chunked(3).forEach { row ->
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        row.forEach { m -> addView(modeTile(p, m), LinearLayout.LayoutParams(0, dp(78), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
                    })
                }
                gap(8)
                modeSection(this, p)
            })

            // Cada cuánto
            addView(Ui.card(context).apply {
                addView(label("¿Cada cuánto?"))
                addView(Ui.text(context, "Cada ${fmtInterval(p.intervalSec)}" + if (p.jitterPct > 0) " (± ${p.jitterPct}%)" else "", 14f, Ui.TEXT2).apply { setPadding(0, 0, 0, dp(10)) })
                val presets = listOf(30, 60, 120, 180, 300, 600, 1800, 3600)
                val chips = presets.map { s -> Ui.chip(context, fmtInterval(s), p.intervalSec == s) { p.intervalSec = s; rerender() } } +
                    Ui.chip(context, if (p.intervalSec in presets) "Otro…" else "✎ ${fmtInterval(p.intervalSec)}", p.intervalSec !in presets) { customInterval(p) }
                addView(Ui.chipRow(context, chips))
                gap(6)
                addView(switchRow("Variar un poco el tiempo", "Para que no sea siempre exacto, como una persona", p.jitterPct > 0) {
                    p.jitterPct = if (it) 25 else 0; rerender()
                })
            })

            // Juego
            addView(gameCard(p))

            // Más opciones
            addView(Ui.card(context).apply {
                addView(Ui.text(context, if (showMore) "Más opciones  ▴" else "Más opciones  ▾", 16f, bold = true).apply {
                    setOnClickListener { showMore = !showMore; rerender() }
                })
                if (showMore) moreOptions(this, p)
            })

            gap(4)
            addView(Ui.primaryButton(context, "▶  Guardar e iniciar", Ui.GREEN) {
                collect(p); Store.save(context, p); editing = null; startProfile(p); renderHome()
            })
            gap(10)
            addView(Ui.secondaryButton(context, "Guardar") {
                collect(p); Store.save(context, p)
                Toast.makeText(context, "Guardado", Toast.LENGTH_SHORT).show()
                editing = null; renderHome()
            })
            if (!isNew) {
                gap(18)
                addView(Ui.text(context, "Eliminar perfil", 15f, Ui.RED, bold = true).apply {
                    gravity = Gravity.CENTER; setOnClickListener { confirmDelete(p) }
                })
            }
        }
    }

    private fun label(s: String) = Ui.text(this, s, 16f, bold = true).apply { setPadding(0, 0, 0, dp(8)) }

    private fun info(s: String) = Ui.text(this, s, 14f, Ui.TEXT2).apply { setPadding(0, dp(4), 0, dp(8)) }

    private fun modeTile(p: Profile, m: Mode) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        val sel = p.mode == m
        background = Ui.rounded(if (sel) Ui.ACCENT_BG else Ui.CARD, dp(14).toFloat(), if (sel) Ui.ACCENT else Ui.LINE, dp(if (sel) 2 else 1))
        addView(Ui.text(context, m.emoji, 22f).apply { gravity = Gravity.CENTER })
        addView(Ui.text(context, m.title, 13f, if (sel) Ui.ACCENT else Ui.TEXT, bold = sel).apply { gravity = Gravity.CENTER })
        setOnClickListener { p.mode = m; rerender() }
    }

    private fun modeSection(box: LinearLayout, p: Profile) {
        when (p.mode) {
            Mode.TAP, Mode.DOUBLE_TAP -> box.addView(info("Toca donde pongas el círculo rojo. Lo colocas en pantalla al iniciar."))
            Mode.LONG_PRESS -> {
                box.addView(info("Mantiene presionado donde pongas el círculo rojo."))
                box.addView(sub("¿Cuánto tiempo?"))
                box.addView(Ui.chipRow(this, listOf(500 to "0,5 s", 1000 to "1 s", 2000 to "2 s", 5000 to "5 s").map { (v, l) ->
                    Ui.chip(this, l, p.longPressMs == v) { p.longPressMs = v; rerender() }
                }))
            }
            Mode.SWIPE -> {
                box.addView(info("Empieza en el círculo rojo y desliza hacia donde elijas."))
                box.addView(sub("Dirección"))
                val names = mapOf(Dir.UP to "↑ Arriba", Dir.DOWN to "↓ Abajo", Dir.LEFT to "← Izquierda", Dir.RIGHT to "→ Derecha", Dir.CUSTOM to "Del punto 1 al 2")
                box.addView(Ui.chipRow(this, Dir.entries.map { d -> Ui.chip(this, names[d]!!, p.swipeDir == d) { p.swipeDir = d; rerender() } }))
                box.addView(sub("Velocidad"))
                box.addView(Ui.chipRow(this, listOf(200 to "Rápido", 400 to "Normal", 800 to "Lento").map { (v, l) ->
                    Ui.chip(this, l, p.swipeMs == v) { p.swipeMs = v; rerender() }
                }))
            }
            Mode.GUARD -> {
                box.addView(info("En cada ciclo hace 1 o 2 acciones al azar para que el personaje se vea activo. Al iniciar colocas cada círculo sobre su control del juego."))
                box.addView(toggleBlock("🚶  Dar pasos y volver", "Camina un poco con el joystick y regresa al mismo lugar", p.gSteps,
                    { p.gSteps = it }) { b ->
                    b.addView(Ui.chipRow(this, listOf(500 to "Pasos cortos", 900 to "Medianos", 1500 to "Largos").map { (v, l) ->
                        Ui.chip(this, l, p.gStepMs == v) { p.gStepMs = v; rerender() }
                    }))
                })
                box.addView(toggleBlock("🎥  Girar la cámara", "Desliza suave sobre la zona de la cámara", p.gCamera, { p.gCamera = it }))
                box.addView(toggleBlock("🔘  Tocar un botón", "Ej. agacharse: lo toca, espera unos segundos y lo vuelve a tocar", p.gButton, { p.gButton = it }))
                box.addView(toggleBlock("💬  Escribir comandos", "Abre el chat y escribe uno de tus comandos al azar", p.gCommands,
                    { p.gCommands = it }) { b ->
                    commandsField = EditText(this).apply {
                        setText(p.commands); hint = "/anim 1\n/fumar\n/me mira alrededor"
                        textSize = 15f; minLines = 3; gravity = Gravity.TOP
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        background = Ui.rounded(Ui.BG, dp(12).toFloat())
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                    }
                    b.addView(Ui.text(this, "Un comando por línea:", 13.5f, Ui.TEXT2).apply { setPadding(0, 0, 0, dp(6)) })
                    b.addView(commandsField)
                    b.addView(switchRow("Tocar un botón Enviar", "Actívalo si el comando no se envía solo", p.needSend) { p.needSend = it; rerender() })
                })
                box.addView(toggleBlock("📍  Volver a la esquina", "Al final camina contra una pared para quedar siempre en el mismo punto", p.gAnchor,
                    { p.gAnchor = it }) { b ->
                    b.addView(sub("Hacia dónde está la pared"))
                    b.addView(Ui.chipRow(this, listOf(Dir.UP, Dir.DOWN, Dir.LEFT, Dir.RIGHT).map { d ->
                        Ui.chip(this, d.arrow, p.anchorDir == d) { p.anchorDir = d; rerender() }
                    }))
                    b.addView(sub("Cuánto camina"))
                    b.addView(Ui.chipRow(this, listOf(2000 to "2 s", 3000 to "3 s", 5000 to "5 s").map { (v, l) ->
                        Ui.chip(this, l, p.anchorMs == v) { p.anchorMs = v; rerender() }
                    }))
                })
                if (!p.gSteps && !p.gCamera && !p.gButton && !p.gCommands && !p.gAnchor) {
                    box.addView(Ui.text(this, "⚠ Activa al menos una acción.", 14f, Ui.RED, bold = true))
                }
            }
            Mode.RECORDED -> {
                val n = p.recording.size
                box.addView(info(if (n == 0) "Aún no grabas nada." else "Tienes $n pasos grabados."))
                box.addView(info("Pulsa \"Guardar e iniciar\" y luego ⏺ Grabar en el panel. Haz tus toques en el juego: puedes usar varios dedos a la vez (joystick y botón). Se guardan también las pausas."))
                if (n > 0) box.addView(Ui.secondaryButton(this, "Borrar grabación") { p.recording = emptyList(); rerender() })
            }
        }
    }

    private fun sub(s: String) = Ui.text(this, s, 14f, Ui.TEXT, bold = true).apply { setPadding(0, dp(10), 0, dp(6)) }

    private fun gameCard(p: Profile) = Ui.card(this).apply {
        addView(label("¿En qué juego o app?"))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(context, if (p.gamePkg.isEmpty()) "Cualquier app" else "🎮  ${p.gameLabel}", 16f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Ui.chip(context, "Elegir", false) { pickApp(p) })
        })
        if (p.gamePkg.isEmpty()) {
            addView(info("Si eliges el juego, la app se pausa sola cuando sales de él y puede volver a abrirlo si se cierra."))
        } else {
            addView(info("Se pausa sola si sales del juego y sigue cuando vuelves."))
            addView(switchRow("Reabrir el juego si se cierra", "Si pasa un rato sin el juego en pantalla, lo vuelve a abrir", p.reopen) {
                p.reopen = it; rerender()
            })
            if (p.reopen) {
                addView(sub("Reabrir después de"))
                addView(Ui.chipRow(context, listOf(1, 3, 5, 10).map { m -> Ui.chip(context, "$m min", p.reopenAfterMin == m) { p.reopenAfterMin = m; rerender() } }))
                addView(sub("Esperar a que cargue"))
                addView(Ui.chipRow(context, listOf(10, 20, 40, 60).map { s -> Ui.chip(context, "$s s", p.reconnectWaitSec == s) { p.reconnectWaitSec = s; rerender() } }))
                val n = p.reconnect.size
                addView(info(if (n == 0) "Toques para reconectar: ninguno. Si al abrir hay que tocar \"Conectar\" o escribir algo, grábalo desde el panel con 🔁."
                else "Toques para reconectar: $n pasos (se cambian desde el panel con 🔁)."))
            }
        }
    }

    private fun moreOptions(box: LinearLayout, p: Profile) {
        box.gap(8)
        box.addView(switchRow("Mantener la pantalla encendida", "Con la pantalla apagada no se puede tocar", p.keepScreenOn) { p.keepScreenOn = it; rerender() })
        box.addView(switchRow("Brillo al mínimo", "Gasta menos batería y se calienta menos", p.dimScreen) { p.dimScreen = it; rerender() })
        box.addView(switchRow("Primera acción al instante", "No espera el primer intervalo", p.firstNow) { p.firstNow = it; rerender() })
        box.addView(sub("Al tocar ✋ te da el control por"))
        box.addView(Ui.chipRow(this, listOf(5, 10, 20, 30).map { m -> Ui.chip(this, "$m min", p.takeControlMin == m) { p.takeControlMin = m; rerender() } }))
        if (p.mode == Mode.GUARD) {
            box.addView(sub("Tamaño del joystick del juego"))
            box.addView(Ui.chipRow(this, listOf(45 to "Pequeño", 60 to "Mediano", 80 to "Grande").map { (v, l) ->
                Ui.chip(this, l, p.joySizeDp == v) { p.joySizeDp = v; rerender() }
            }))
        } else {
            box.addView(sub("Variar el lugar del toque"))
            box.addView(Ui.chipRow(this, listOf(0 to "Exacto", 8 to "Un poco", 20 to "Más").map { (v, l) ->
                Ui.chip(this, l, p.offsetPx == v) { p.offsetPx = v; rerender() }
            }))
        }
        box.addView(sub("Detener después de (0 = nunca)"))
        repeatsField = EditText(this).apply {
            setText(p.maxRepeats.toString()); inputType = InputType.TYPE_CLASS_NUMBER; textSize = 16f
            background = Ui.rounded(Ui.BG, dp(12).toFloat()); setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        box.addView(repeatsField, LinearLayout.LayoutParams(dp(120), -2))
    }

    /** Fila con título, descripción e interruptor. */
    private fun switchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(context, title, 15f, bold = true))
                addView(Ui.text(context, subtitle, 13f, Ui.TEXT2))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val sw = Switch(context).apply { isChecked = checked; setOnCheckedChangeListener { _, v -> onChange(v) } }
            addView(sw)
            setOnClickListener { sw.toggle() }
        }

    /** Acción activable con contenido extra visible solo cuando está activa. */
    private fun toggleBlock(title: String, subtitle: String, on: Boolean, set: (Boolean) -> Unit,
                            extra: ((LinearLayout) -> Unit)? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(if (on) Ui.ACCENT_BG else Ui.BG, dp(14).toFloat())
        setPadding(dp(12), dp(4), dp(12), dp(if (on && extra != null) 12 else 4))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        addView(switchRow(title, subtitle, on) { set(it); rerender() })
        if (on && extra != null) extra(this)
    }

    private fun customInterval(p: Profile) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val num = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "15"; textSize = 18f }
        val units = listOf("segundos" to 1, "minutos" to 60, "horas" to 3600)
        val sp = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, units.map { it.first })
            setSelection(1)
        }
        box.addView(num, LinearLayout.LayoutParams(0, -2, 1f)); box.addView(sp, LinearLayout.LayoutParams(0, -2, 1.3f))
        AlertDialog.Builder(this).setTitle("¿Cada cuánto?").setView(box)
            .setPositiveButton("Listo") { _, _ ->
                val v = num.text.toString().toIntOrNull()
                if (v != null && v > 0) { p.intervalSec = v * units[sp.selectedItemPosition].second; rerender() }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun pickApp(p: Profile) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .filter { it.second != packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
        val labels = listOf("Cualquier app (no vigilar)") + apps.map { it.first }
        AlertDialog.Builder(this).setTitle("Elige el juego")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i == 0) { p.gamePkg = ""; p.gameLabel = "" }
                else { p.gamePkg = apps[i - 1].second; p.gameLabel = apps[i - 1].first }
                rerender()
            }.show()
    }
}

