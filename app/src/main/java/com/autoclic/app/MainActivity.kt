package com.autoclic.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Pantallas de la app: inicio, editor de perfil, preparar el teléfono. Interfaz hecha en código. */
class MainActivity : Activity() {

    private enum class Page { HOME, EDITOR, SETUP }

    private var screen = Page.HOME
    private var editing: Profile? = null
    private var isNew = false
    private var showMore = false
    private var scroll: ScrollView? = null
    private var pickingBmp: Bitmap? = null
    private var pendingStart: Profile? = null

    // Campos de texto del editor (se leen antes de redibujar o guardar).
    private var nameField: EditText? = null
    private var commandsField: EditText? = null
    private var repeatsField: EditText? = null

    companion object {
        private const val REQ_CAPTURE = 41
        private const val REQ_IMAGE = 42
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.CARD
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val bmp = pickingBmp
        val e = editing
        when {
            bmp != null && e != null -> renderPicker(e, bmp)
            screen == Page.EDITOR && e != null -> renderEditor(e)
            screen == Page.SETUP -> renderSetup()
            else -> renderHome()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            pickingBmp != null -> { pickingBmp = null; render() }
            screen != Page.HOME -> goHome()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun goHome() { editing = null; screen = Page.HOME; renderHome() }

    private fun dp(v: Number) = Ui.dp(this, v)

    /** Página con desplazamiento y, opcionalmente, una barra fija abajo con botones. */
    private fun page(keepScroll: Boolean = false, bottom: (LinearLayout.() -> Unit)? = null, build: LinearLayout.() -> Unit) {
        val y = if (keepScroll) scroll?.scrollY ?: 0 else 0
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(28))
        }
        content.build()
        val sv = ScrollView(this).apply { isFillViewport = true; addView(content) }
        scroll = sv
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Ui.BG)
            addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
            if (bottom != null) addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(Ui.CARD)
                elevation = dp(8).toFloat()
                setPadding(dp(16), dp(12), dp(16), dp(12))
                bottom()
            }, LinearLayout.LayoutParams(-1, -2))
        }
        setContentView(root)
        if (y > 0) sv.post { sv.scrollTo(0, y) }
    }

    private fun LinearLayout.gap(h: Int) = addView(View(context), LinearLayout.LayoutParams(-1, dp(h)))

    // =====================================================================
    // INICIO
    // =====================================================================

    private fun renderHome() {
        screen = Page.HOME
        editing = null
        nameField = null; commandsField = null; repeatsField = null
        val profiles = Store.all(this)
        val last = profiles.firstOrNull { it.id == Store.lastId(this) } ?: profiles.firstOrNull()

        val startBar: (LinearLayout.() -> Unit)? = last?.let { p ->
            fun LinearLayout.() {
                addView(Ui.primaryButton(context, "▶   Iniciar ${p.name}", Ui.GREEN) { startProfile(p) },
                    LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        page(bottom = startBar) {
            addView(hero())
            gap(14)

            val steps = Phone.steps()
            val done = steps.count { Phone.isDone(context, it) }
            if (ClickService.instance != null && done < steps.size) addView(setupCard(done, steps.size))

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(6), 0, dp(10))
                addView(Ui.text(context, "Tus perfiles", 19f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                if (profiles.isNotEmpty()) addView(Ui.badge(context, "＋  Nuevo", Ui.ACCENT, Ui.ACCENT_BG).apply {
                    textSize = 14f; setPadding(dp(14), dp(8), dp(14), dp(8))
                    setOnClickListener { chooseTemplate() }
                })
            })
            if (profiles.isEmpty()) {
                addView(Ui.text(context, "Aún no tienes perfiles. ¿Qué quieres hacer?", 15f, Ui.TEXT2).apply { setPadding(dp(4), 0, 0, dp(10)) })
                templates().forEach { (mode, title, desc) -> addView(templateCard(mode, title, desc)) }
            } else {
                profiles.forEach { addView(profileCard(it, it.id == last?.id)) }
                addView(Ui.text(context, "Toca un perfil para cambiarlo · mantén presionado para más opciones", 12.5f, Ui.TEXT2).apply {
                    gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0)
                })
            }
            if (ClickService.instance != null && done == steps.size) {
                gap(14)
                addView(Ui.text(context, "✓  ${Phone.brandName} preparado · revisar", 13.5f, Ui.GREEN, bold = true).apply {
                    gravity = Gravity.CENTER; setOnClickListener { renderSetup() }
                })
            }
        }
    }

    /** Cabecera azul con el estado del permiso. */
    private fun hero() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.gradient(Ui.ACCENT, Ui.ACCENT_DARK, dp(24).toFloat())
        setPadding(dp(20), dp(20), dp(20), dp(20))
        val active = ClickService.instance != null
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(context, "AutoClic", 28f, Ui.WHITE, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Ui.badge(context, if (active) "●  Activo" else "Sin permiso",
                if (active) Ui.GREEN else Ui.ORANGE, if (active) Ui.GREEN_BG else Ui.ORANGE_BG))
        })
        addView(Ui.text(context, "Tu personaje sigue activo aunque no estés.", 15f, Ui.WHITE_SOFT).apply { setPadding(0, dp(4), 0, 0) })
        if (!active) {
            addView(Ui.text(context, "Para empezar, activa AutoClic en Accesibilidad. Así puede tocar la pantalla por ti.", 14.5f, Ui.WHITE).apply {
                setPadding(0, dp(14), 0, dp(12))
            })
            addView(Ui.text(context, "Activar permiso", 16f, Ui.ACCENT, bold = true).apply {
                gravity = Gravity.CENTER
                background = Ui.rounded(Ui.WHITE, dp(16).toFloat())
                setPadding(dp(14), dp(13), dp(14), dp(13))
                setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            })
            addView(Ui.text(context, "¿El interruptor sale en gris? Toca aquí", 13.5f, Ui.WHITE, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0)
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    Toast.makeText(context, "Toca ⋮ (arriba a la derecha) → Permitir ajustes restringidos", Toast.LENGTH_LONG).show()
                }
            })
        }
    }

    private fun setupCard(done: Int, total: Int) = Ui.card(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(Ui.iconBubble(context, "📱", Ui.ORANGE_BG, 44))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, "Prepara tu ${Phone.brandName}", 16f, bold = true))
            addView(Ui.text(context, "$done de $total listos · para que no cierre AutoClic", 13f, Ui.TEXT2))
            addView(progress(done, total).apply { setPadding(0, dp(8), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.text(context, "›", 26f, Ui.TEXT2).apply { setPadding(dp(10), 0, 0, 0) })
        setOnClickListener { renderSetup() }
    }

    private fun progress(done: Int, total: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        val bar = LinearLayout(context).apply { background = Ui.rounded(Ui.LINE, dp(3).toFloat()) }
        bar.addView(View(context).apply { background = Ui.rounded(Ui.ORANGE_LIGHT, dp(3).toFloat()) },
            LinearLayout.LayoutParams(0, dp(6), done.toFloat()))
        bar.addView(View(context), LinearLayout.LayoutParams(0, dp(6), (total - done).toFloat()))
        addView(bar, LinearLayout.LayoutParams(-1, dp(6)))
    }

    private fun profileCard(p: Profile, highlight: Boolean) = Ui.card(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        if (highlight) background = Ui.rounded(Ui.CARD, dp(20).toFloat(), Ui.ACCENT, dp(2))
        addView(Ui.iconBubble(context, p.mode.emoji, Ui.modeTint(p.mode)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, p.name, 17f, bold = true))
            addView(Ui.text(context, p.summary(), 13.5f, Ui.TEXT2))
            val tags = buildList {
                if (p.gamePkg.isNotEmpty() && p.reopen) add("🔄 reabre")
                if (p.dcOn) add("📡 reconecta")
            }
            if (tags.isNotEmpty()) addView(Ui.text(context, tags.joinToString("   "), 12.5f, Ui.ACCENT, bold = true).apply {
                setPadding(0, dp(3), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.text(context, "▶", 17f, Ui.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.GREEN, dp(23).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(8) }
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
                goHome()
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun templates() = listOf(
        Triple(Mode.GUARD, "Anti-AFK para juegos", "Mueve al personaje para que no lo saquen, y reconecta si se cae"),
        Triple(Mode.TAP, "Toque cada cierto tiempo", "Un toque en el punto que elijas"),
        Triple(Mode.SWIPE, "Deslizar", "Pasar videos, fotos o páginas"),
        Triple(Mode.RECORDED, "Grabar mis toques", "Repite exactamente lo que hagas"),
    )

    private fun templateCard(mode: Mode, title: String, desc: String) = Ui.card(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(Ui.iconBubble(context, mode.emoji, Ui.modeTint(mode)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, title, 16f, bold = true))
            addView(Ui.text(context, desc, 13.5f, Ui.TEXT2))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.text(context, "›", 26f, Ui.TEXT2).apply { setPadding(dp(10), 0, 0, 0) })
        setOnClickListener { edit(Profile.template(mode), true) }
    }

    private fun chooseTemplate() {
        val t = templates()
        AlertDialog.Builder(this).setTitle("¿Qué quieres crear?")
            .setItems(t.map { "${it.first.emoji}  ${it.second}" }.toTypedArray()) { _, i ->
                edit(Profile.template(t[i].first), true)
            }.show()
    }

    // =====================================================================
    // INICIAR (con permiso de captura en Android 10 si hace falta)
    // =====================================================================

    private fun startProfile(p: Profile) {
        val svc = ClickService.instance
        if (svc == null) {
            Toast.makeText(this, "Primero activa el permiso de AutoClic", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); return
        }
        Store.setLast(this, p.id)
        if (p.dcOn && Screen.needsProjection && KeepAliveService.projection == null) {
            pendingStart = p
            Toast.makeText(this, "Acepta para que AutoClic pueda mirar si te desconectan", Toast.LENGTH_LONG).show()
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION") startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE)
            return
        }
        KeepAliveService.start(this)
        launch(p)
    }

    private fun launch(p: Profile) {
        val svc = ClickService.instance ?: return
        svc.openProfile(p)
        if (p.gamePkg.isEmpty()) moveTaskToBack(true)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_CAPTURE -> {
                val p = pendingStart ?: return
                pendingStart = null
                if (resultCode == RESULT_OK && data != null) {
                    KeepAliveService.start(this, resultCode, data)
                    // Espera a que el servicio reciba el permiso antes de abrir el juego.
                    Handler(Looper.getMainLooper()).postDelayed({ launch(p) }, 500)
                } else {
                    Toast.makeText(this, "Sin ese permiso no podrá detectar la desconexión", Toast.LENGTH_LONG).show()
                    KeepAliveService.start(this)
                    launch(p)
                }
            }
            REQ_IMAGE -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) pickingBmp = loadBitmap(uri)
                if (resultCode == RESULT_OK && pickingBmp == null) Toast.makeText(this, "No pude abrir esa imagen", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadBitmap(uri: Uri): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > 1600) sample *= 2
        contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }.getOrNull()

    // =====================================================================
    // EDITOR
    // =====================================================================

    private fun edit(p: Profile, new: Boolean) {
        editing = p.copy(); isNew = new; showMore = false; screen = Page.EDITOR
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
        screen = Page.EDITOR
        commandsField = null; repeatsField = null
        page(keepScroll, bottom = {
            addView(Ui.secondaryButton(context, "Guardar") {
                collect(p); Store.save(context, p)
                Toast.makeText(context, "Guardado", Toast.LENGTH_SHORT).show()
                goHome()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
            addView(Ui.primaryButton(context, "▶  Guardar e iniciar", Ui.GREEN) {
                collect(p); Store.save(context, p); goHome(); startProfile(p)
            }, LinearLayout.LayoutParams(0, -2, 1.6f))
        }) {
            // Barra superior: volver + nombre editable
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(14))
                addView(Ui.text(context, "←", 22f, Ui.TEXT, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = Ui.rounded(Ui.CARD, dp(22).toFloat())
                    setOnClickListener { goHome() }
                }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(Ui.text(context, if (isNew) "Nuevo perfil" else "Editar perfil", 12.5f, Ui.TEXT2, bold = true))
                    nameField = EditText(context).apply {
                        setText(p.name); textSize = 22f; setSingleLine()
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(Ui.TEXT); background = null; setPadding(0, 0, 0, 0)
                        hint = "Nombre del perfil"
                    }
                    addView(nameField)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Ui.text(context, "✎", 18f, Ui.TEXT2).apply { setOnClickListener { nameField?.requestFocus() } })
            })

            // ① Qué hace
            addView(Ui.card(context).apply {
                addView(Ui.stepTitle(context, 1, "¿Qué hace?"))
                Mode.entries.chunked(3).forEach { row ->
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        row.forEach { m -> addView(modeTile(p, m), LinearLayout.LayoutParams(0, dp(80), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
                    })
                }
                gap(8)
                modeSection(this, p)
            })

            // ② Cada cuánto
            addView(Ui.card(context).apply {
                addView(Ui.stepTitle(context, 2, "¿Cada cuánto?"))
                val presets = listOf(30, 60, 180, 300, 600, 1800, 3600)
                val chips = presets.map { s -> Ui.chip(context, fmtInterval(s), p.intervalSec == s) { p.intervalSec = s; rerender() } } +
                    Ui.chip(context, if (p.intervalSec in presets) "Otro…" else "✎ ${fmtInterval(p.intervalSec)}", p.intervalSec !in presets) { customInterval(p) }
                addView(Ui.chipRow(context, chips))
                gap(4)
                addView(switchRow("Variar un poco el tiempo", "Como una persona: nunca exactamente igual", p.jitterPct > 0) {
                    p.jitterPct = if (it) 25 else 0; rerender()
                })
            })

            // ③ Juego
            addView(gameCard(p))

            // Avanzado
            addView(Ui.card(context).apply {
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(Ui.iconBubble(context, "⚙️", Ui.BG, 36))
                    addView(Ui.text(context, "Avanzado", 16f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(Ui.text(context, if (showMore) "▴" else "▾", 18f, Ui.TEXT2))
                    setOnClickListener { showMore = !showMore; rerender() }
                })
                if (showMore) moreOptions(this, p)
            })

            if (!isNew) {
                gap(10)
                addView(Ui.text(context, "Eliminar perfil", 15f, Ui.RED, bold = true).apply {
                    gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8)); setOnClickListener { confirmDelete(p) }
                })
            }
        }
    }

    private fun info(s: String) = Ui.text(this, s, 14f, Ui.TEXT2).apply { setPadding(0, dp(4), 0, dp(8)) }

    private fun modeTile(p: Profile, m: Mode) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        val sel = p.mode == m
        background = Ui.rounded(if (sel) Ui.ACCENT_BG else Ui.BG, dp(16).toFloat(), if (sel) Ui.ACCENT else null, dp(2))
        addView(Ui.text(context, m.emoji, 24f).apply { gravity = Gravity.CENTER })
        addView(Ui.text(context, m.title, 13f, if (sel) Ui.ACCENT else Ui.TEXT, bold = sel).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) })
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
                box.addView(info("En cada ciclo hace 1 o 2 de estas acciones al azar. Al iniciar colocas cada círculo sobre su control del juego."))
                box.addView(toggleBlock("🚶", "Dar pasos y volver", "Camina un poco con el joystick y regresa", p.gSteps,
                    { p.gSteps = it }) { b ->
                    b.addView(Ui.chipRow(this, listOf(500 to "Cortos", 900 to "Medianos", 1500 to "Largos").map { (v, l) ->
                        Ui.chip(this, l, p.gStepMs == v) { p.gStepMs = v; rerender() }
                    }))
                })
                box.addView(toggleBlock("🎥", "Girar la cámara", "Desliza suave sobre la zona de la cámara", p.gCamera, { p.gCamera = it }))
                box.addView(toggleBlock("🔘", "Tocar un botón", "Ej. agacharse: lo toca y luego lo vuelve a tocar", p.gButton, { p.gButton = it }))
                box.addView(toggleBlock("💬", "Escribir comandos", "Abre el chat y escribe uno de tus comandos", p.gCommands,
                    { p.gCommands = it }) { b ->
                    commandsField = EditText(this).apply {
                        setText(p.commands); hint = "/anim 1\n/fumar\n/me mira alrededor"
                        textSize = 15f; minLines = 3; gravity = Gravity.TOP
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        background = Ui.rounded(Ui.CARD, dp(12).toFloat())
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                    }
                    b.addView(Ui.text(this, "Un comando por línea:", 13.5f, Ui.TEXT2).apply { setPadding(0, 0, 0, dp(6)) })
                    b.addView(commandsField)
                    b.addView(switchRow("Tocar un botón Enviar", "Actívalo si el comando no se envía solo", p.needSend) { p.needSend = it; rerender() })
                })
                box.addView(toggleBlock("📍", "Volver a la esquina", "Al final camina contra una pared para no alejarse", p.gAnchor,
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
                box.addView(info(if (n == 0) "Aún no grabas nada." else "✓ Tienes $n pasos grabados."))
                box.addView(info("Toca \"Guardar e iniciar\" y luego ⏺ Grabar en el panel. Haz tus toques en el juego: puedes usar varios dedos a la vez. También se guardan las pausas."))
                if (n > 0) box.addView(Ui.secondaryButton(this, "Borrar grabación") { p.recording = emptyList(); rerender() })
            }
        }
    }

    private fun sub(s: String) = Ui.text(this, s, 14f, Ui.TEXT, bold = true).apply { setPadding(0, dp(10), 0, dp(6)) }

    private fun gameCard(p: Profile) = Ui.card(this).apply {
        addView(Ui.stepTitle(context, 3, "¿En qué juego?"))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(Ui.BG, dp(16).toFloat())
            setPadding(dp(10), dp(10), dp(14), dp(10))
            addView(Ui.iconBubble(context, if (p.gamePkg.isEmpty()) "📱" else "🎮", Ui.CARD, 40))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(context, if (p.gamePkg.isEmpty()) "Cualquier app" else p.gameLabel, 16f, bold = true))
                addView(Ui.text(context, if (p.gamePkg.isEmpty()) "Toca para elegir tu juego" else "Se pausa sola si sales del juego", 12.5f, Ui.TEXT2))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Ui.text(context, "Cambiar ›", 14f, Ui.ACCENT, bold = true))
            setOnClickListener { pickApp(p) }
        })
        if (p.gamePkg.isEmpty()) return@apply

        addView(Ui.text(context, "Si algo falla", 15f, bold = true).apply { setPadding(dp(2), dp(16), 0, dp(8)) })

        addView(toggleBlock("🔄", "Reabrir el juego si se cierra", "Si se cae o se cierra, lo vuelve a abrir solo", p.reopen,
            { p.reopen = it }) { b ->
            b.addView(sub("Reabrir después de"))
            b.addView(Ui.chipRow(this@MainActivity, listOf(1, 3, 5, 10).map { m -> Ui.chip(this@MainActivity, "$m min", p.reopenAfterMin == m) { p.reopenAfterMin = m; rerender() } }))
        })

        addView(toggleBlock("📡", "Reconectar si el servidor me saca", "Reconoce la pantalla de desconexión y vuelve a entrar", p.dcOn,
            { p.dcOn = it }) { b -> disconnectOptions(b, p) })

        if (p.reopen || p.dcOn) {
            val n = p.reconnect.size
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(if (n > 0) Ui.GREEN_BG else Ui.ORANGE_BG, dp(14).toFloat())
                setPadding(dp(12), dp(10), dp(12), dp(10))
                addView(Ui.text(context, if (n > 0) "✓" else "!", 18f, if (n > 0) Ui.GREEN else Ui.ORANGE, bold = true).apply {
                    setPadding(0, 0, dp(10), 0)
                })
                addView(Ui.text(context, if (n > 0) "Toques para volver a entrar: $n pasos grabados. Se cambian en el panel con 🔁."
                else "Falta grabar cómo volver a entrar al servidor (tocar \"Conectar\", escribir la clave…). Se hace en el panel con 🔁.",
                    13.5f, Ui.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(sub("Esperar a que cargue"))
            addView(Ui.chipRow(context, listOf(10, 20, 40, 60).map { s -> Ui.chip(context, "$s s", p.reconnectWaitSec == s) { p.reconnectWaitSec = s; rerender() } }))
        }
    }

    private fun disconnectOptions(b: LinearLayout, p: Profile) {
        b.addView(Ui.text(this, if (p.hasDcRef) "✓ Pantalla de desconexión marcada" else "Falta mostrarle cómo se ve la desconexión",
            14f, if (p.hasDcRef) Ui.GREEN else Ui.ORANGE, bold = true).apply { setPadding(0, dp(2), 0, dp(6)) })
        b.addView(Ui.text(this, "Dos formas: en el juego, cuando salga el mensaje, toca 📸 en el panel. O elige aquí una captura que ya tengas.",
            13.5f, Ui.TEXT2).apply { setPadding(0, 0, 0, dp(10)) })
        b.addView(Ui.secondaryButton(this, "🖼  Elegir captura de la galería") {
            collect(p)
            val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
            @Suppress("DEPRECATION") runCatching { startActivityForResult(Intent.createChooser(i, "Elige la captura"), REQ_IMAGE) }
        })
        b.addView(sub("Revisar cada"))
        b.addView(Ui.chipRow(this, listOf(10, 20, 40, 60).map { s -> Ui.chip(this, "$s s", p.dcEverySec == s) { p.dcEverySec = s; rerender() } }))
        b.addView(sub("Qué tan parecido debe ser"))
        b.addView(Ui.chipRow(this, listOf(90 to "Muy exacto", 80 to "Normal", 70 to "Flexible").map { (v, l) ->
            Ui.chip(this, l, p.dcMin == v) { p.dcMin = v; rerender() }
        }))
        if (Screen.needsProjection) b.addView(Ui.text(this,
            "En este teléfono (Android 10 o menor) aparecerá un aviso de \"grabar pantalla\" al iniciar. Acéptalo: solo mira la pantalla, no guarda ni envía nada.",
            12.5f, Ui.TEXT2).apply { setPadding(0, dp(10), 0, 0) })
    }

    /** Marcar la zona sobre una captura elegida de la galería. */
    private fun renderPicker(p: Profile, bmp: Bitmap) {
        val v = RegionPickerView.screen(this, bmp, if (p.hasDcRef) p.dcRectF() else null, onSave = { r ->
            Vision.applyTo(p, bmp, r)
            pickingBmp = null
            Toast.makeText(this, "Listo. Toca Guardar para conservarlo.", Toast.LENGTH_SHORT).show()
            renderEditor(p, keepScroll = true)
        }, onCancel = { pickingBmp = null; renderEditor(p, keepScroll = true) })
        setContentView(FrameLayout(this).apply { fitsSystemWindows = true; setBackgroundColor(android.graphics.Color.BLACK); addView(v) })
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

    /** Opción activable con ícono; su contenido extra solo se ve cuando está activa. */
    private fun toggleBlock(emoji: String, title: String, subtitle: String, on: Boolean, set: (Boolean) -> Unit,
                            extra: ((LinearLayout) -> Unit)? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(if (on) Ui.ACCENT_BG else Ui.BG, dp(16).toFloat())
        setPadding(dp(12), dp(4), dp(12), dp(if (on && extra != null) 14 else 4))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(Ui.iconBubble(context, emoji, if (on) Ui.CARD else Ui.CARD, 36).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
            })
            addView(switchRow(title, subtitle, on) { set(it); rerender() }, LinearLayout.LayoutParams(0, -2, 1f))
        })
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

    // =====================================================================
    // PREPARAR EL TELÉFONO
    // =====================================================================

    private fun renderSetup() {
        screen = Page.SETUP
        val steps = Phone.steps()
        val done = steps.count { Phone.isDone(this, it) }
        page(bottom = {
            addView(Ui.primaryButton(context, if (done == steps.size) "✓  Todo listo" else "Listo por ahora", Ui.ACCENT) { goHome() },
                LinearLayout.LayoutParams(0, -2, 1f))
        }) {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(14))
                addView(Ui.text(context, "←", 22f, Ui.TEXT, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = Ui.rounded(Ui.CARD, dp(22).toFloat())
                    setOnClickListener { goHome() }
                }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(Ui.text(context, "Prepara tu ${Phone.brandName}", 22f, bold = true))
                    addView(Ui.text(context, "$done de ${steps.size} listos · se hace una sola vez", 13.5f, Ui.TEXT2))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(Ui.text(context, "${Phone.brandName} cierra las apps que trabajan en segundo plano para ahorrar batería. Estos pasos evitan que apague AutoClic mientras cuida a tu personaje.",
                14f, Ui.TEXT2).apply { setPadding(dp(2), 0, dp(2), dp(14)) })
            steps.forEachIndexed { i, s -> addView(setupStepCard(i + 1, s)) }
        }
    }

    private fun setupStepCard(n: Int, s: Phone.Step) = Ui.card(this).apply {
        val ok = Phone.isDone(context, s)
        if (ok) background = Ui.rounded(Ui.CARD, dp(20).toFloat(), Ui.GREEN_LIGHT, dp(2))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(Ui.iconBubble(context, s.emoji, if (ok) Ui.GREEN_BG else Ui.BG, 42))
            addView(Ui.text(context, "$n. ${s.title}", 16f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(if (ok) Ui.badge(context, "✓ Listo", Ui.GREEN, Ui.GREEN_BG) else Ui.badge(context, "Pendiente", Ui.ORANGE, Ui.ORANGE_BG))
        })
        addView(Ui.text(context, s.how, 14f, Ui.TEXT2).apply { setPadding(0, dp(10), 0, dp(4)) })
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        if (s.button != null && s.open != null && !(ok && s.auto != null && s.key != "battery")) {
            row.addView(Ui.secondaryButton(context, s.button) { s.open.invoke(this@MainActivity) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        }
        if (s.auto == null) {
            row.addView(Ui.chip(context, if (ok) "Desmarcar" else "Ya lo hice ✓", !ok) {
                Store.setMark(context, s.key, !ok); renderSetup()
            }.apply { setPadding(dp(16), dp(13), dp(16), dp(13)) })
        }
        if (row.childCount > 0) addView(row)
    }
}
