package com.autoclic.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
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

    private enum class Page { HOME, EDITOR, SETUP, HISTORY, WELCOME, PRIVATE }

    private var screen = Page.HOME
    private var editing: Profile? = null
    private var isNew = false
    private var showMore = false
    private var scroll: ScrollView? = null
    private var pickingBmp: Bitmap? = null
    private var pendingStart: Profile? = null
    private var checkingKey: String? = null   // paso que el usuario fue a activar en Ajustes

    // Campos de texto del editor (se leen antes de redibujar o guardar).
    private var nameField: EditText? = null
    private var commandsField: EditText? = null
    private var repeatsField: EditText? = null

    companion object {
        private const val REQ_CAPTURE = 41
        private const val REQ_IMAGE = 42
        private const val REQ_EXPORT = 43
        private const val REQ_IMPORT = 44
        /** Para saber si se puede abrir la ventana de instalación directamente. */
        @Volatile var visible = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.CARD
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Ui.dark) 0
        else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        if (!Store.mark(this, "welcome")) screen = Page.WELCOME
        Updater.schedule(this)
        Lock.migrate(this)
        // Al abrir la app, revisa si pasaron más de 6 horas desde la última vez.
        if (Store.updCheck(this) && System.currentTimeMillis() - Store.updChecked(this) > 6 * 3600_000L) {
            Updater.check(this, manual = false) { _, _ -> runOnUiThread { if (screen == Page.HOME) render() } }
        }
    }

    override fun onPause() { visible = false; super.onPause() }

    override fun onStop() { Lock.left(); super.onStop() }

    override fun onStart() {
        super.onStart()
        // Si saliste más de 1 minuto, la zona privada se cierra y vuelves al inicio.
        if (Lock.back() && (screen == Page.PRIVATE || editing?.priv == true)) { editing = null; pickingBmp = null; screen = Page.HOME }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        render()
        // Volviste de Ajustes: comprueba si quedó activado lo que fuiste a cambiar.
        val key = checkingKey ?: return
        checkingKey = null
        Handler(Looper.getMainLooper()).postDelayed({ verifyStep(key) }, 700)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    private fun render() {
        val bmp = pickingBmp
        val e = editing
        when {
            bmp != null && e != null -> renderPicker(e, bmp)
            screen == Page.EDITOR && e != null -> renderEditor(e)
            screen == Page.SETUP -> renderSetup()
            screen == Page.HISTORY -> renderHistory()
            screen == Page.WELCOME -> renderWelcome()
            screen == Page.PRIVATE && Lock.unlocked -> renderPrivate()
            else -> renderHome()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            pickingBmp != null -> { pickingBmp = null; render() }
            screen == Page.WELCOME -> @Suppress("DEPRECATION") super.onBackPressed()
            screen != Page.HOME -> goHome()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun goHome() {
        val wasPrivate = editing?.priv == true
        editing = null
        if (wasPrivate && Lock.unlocked) renderPrivate() else { screen = Page.HOME; renderHome() }
    }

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
            Updater.pending(context)?.let { v -> addView(updateCard(v)) }
            if (ClickService.instance != null && (done < steps.size || Phone.missing(context).isNotEmpty())) addView(setupCard(done, steps.size))
            if (Lock.enabled) addView(privateCard())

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
                addView(Ui.text(context, "📥  ¿Ya tenías perfiles? Impórtalos desde un archivo", 14f, Ui.ACCENT, bold = true).apply {
                    gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(4)); setOnClickListener { askImport() }
                })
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
            gap(22)
            addView(footer())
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
            addView(heroIcon("🕘") { renderHistory() })
            addView(heroIcon("⚙️") { settingsMenu() })
        })
        addView(Ui.badge(context, if (active) "●  Activo" else "Sin permiso",
            if (active) Ui.GREEN else Ui.ORANGE, if (active) Ui.GREEN_BG else Ui.ORANGE_BG).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) }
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

    private fun heroIcon(emoji: String, onClick: () -> Unit) = Ui.text(this, emoji, 17f).apply {
        gravity = Gravity.CENTER
        background = Ui.rounded(Ui.WHITE_GLASS, dp(19).toFloat())
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun settingsMenu() {
        val themes = arrayOf("Como el sistema", "Claro", "Oscuro")
        AlertDialog.Builder(this).setTitle("Ajustes")
            .setItems(arrayOf("🌓  Tema: ${themes[Store.theme(this)]}", "🕘  Historial", "📱  Prepara tu ${Phone.brandName}",
                "📤  Exportar perfiles", "📥  Importar perfiles", "🔄  Actualizaciones", "ℹ️  Acerca de AutoClic")) { _, i ->
                when (i) {
                    6 -> renderWelcome(aboutOnly = true)
                    5 -> updatesDialog()
                    3 -> askExport()
                    4 -> askImport()
                    0 -> AlertDialog.Builder(this).setTitle("Tema")
                        .setSingleChoiceItems(themes, Store.theme(this)) { d, t -> Store.setTheme(this, t); d.dismiss(); recreate() }
                        .show()
                    1 -> renderHistory()
                    2 -> renderSetup()
                }
            }.show()
    }

    // =====================================================================
    // ZONA PRIVADA (usuario y contraseña)
    // =====================================================================

    /** Tarjeta grande en el inicio para entrar a la zona privada. */
    private fun privateCard() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = Ui.gradient(android.graphics.Color.rgb(55, 71, 79), android.graphics.Color.rgb(33, 33, 33), dp(22).toFloat())
        setPadding(dp(18), dp(18), dp(18), dp(18))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        addView(Ui.text(context, "🔒", 34f).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.WHITE_GLASS, dp(30).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(60), dp(60)).apply { marginEnd = dp(14) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, "Zona privada", 19f, Ui.WHITE, bold = true))
            addView(Ui.text(context, if (Lock.unlocked || Lock.isRemembered(context)) "Toca para entrar" else "Con usuario y contraseña", 13.5f, Ui.WHITE_SOFT))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.text(context, "›", 28f, Ui.WHITE))
        setOnClickListener { openPrivate() }
    }

    /** Entrada oculta (mantener presionada la firma THESKNAEP). Solo existe si esta versión trae la cuenta del autor. */
    private fun openPrivate() {
        if (!Lock.enabled) return
        if (Lock.unlocked || Lock.tryRemembered(this)) renderPrivate() else loginDialog()
    }

    private fun loginDialog() {
        val wait = Lock.waitSec(this)
        if (wait > 0) { Toast.makeText(this, "Demasiados intentos. Espera ${fmtInterval(wait)}.", Toast.LENGTH_LONG).show(); return }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), 0) }
        val user = EditText(this).apply { hint = "Usuario"; setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD }
        val pass = EditText(this).apply { hint = "Contraseña"; setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        box.addView(user); box.addView(pass)
        val keep = android.widget.CheckBox(this).apply {
            text = "Mantener la sesión en este teléfono"; isChecked = false
            setPadding(0, dp(6), 0, 0)
        }
        box.addView(keep)
        box.addView(Ui.text(this, "Si la marcas, este teléfono entra sin contraseña (mantén presionada la firma). Cualquiera con tu teléfono desbloqueado podría entrar.",
            12f, Ui.TEXT2).apply { setPadding(0, dp(2), 0, 0) })
        val d = AlertDialog.Builder(this).setTitle("🔒").setView(box)
            .setPositiveButton("Entrar", null).setNegativeButton("Cancelar", null).create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val u = user.text.toString(); val pw = pass.text.toString()
                d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                Thread {
                    val ok = Lock.verify(this, u, pw)
                    runOnUiThread {
                        if (ok) {
                            if (keep.isChecked) Lock.remember(this) else Lock.forget(this)
                            d.dismiss()
                            renderPrivate()
                        } else {
                            pass.setText("")
                            val w = Lock.waitSec(this)
                            if (w > 0) { d.dismiss(); Toast.makeText(this, "Demasiados intentos. Espera ${fmtInterval(w)}.", Toast.LENGTH_LONG).show() }
                            else { pass.error = "Datos incorrectos"; d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true }
                        }
                    }
                }.start()
            }
        }
        d.show()
    }

    /** Agrega cada perfil de la zona privada una sola vez (si lo borras, no vuelve solo). */
    private fun addPresetsOnce() {
        val mine = Store.private(this)
        // Perfiles de versiones anteriores: se actualizan sus pasos una vez.
        if (Store.presetVersion(this) < Profile.PRESET_VERSION) {
            mine.firstOrNull { it.name == Profile.SAMP_CIRCLES_NAME }?.let { old ->
                old.routine = Profile.sampCirclesSteps(); old.firstNow = true; Store.save(this, old)
            }
            Store.setPresetVersion(this, Profile.PRESET_VERSION)
        }
        Profile.privatePresets().forEach { pr ->
            val key = "preset_" + pr.name
            if (!Store.mark(this, key)) {
                if (mine.none { it.name == pr.name }) Store.save(this, withSamp(pr))
                Store.setMark(this, key, true)
            }
        }
    }

    /** Si SA-MP está instalado, lo deja elegido como juego del perfil. */
    private fun withSamp(p: Profile): Profile {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        runCatching { packageManager.queryIntentActivities(launcher, 0) }.getOrDefault(emptyList())
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .firstOrNull { (label, pkg) ->
                val l = label.lowercase(); val k = pkg.lowercase()
                "sa-mp" in l || "samp" in l || "samp" in k || "san andreas" in l
            }?.let { (label, pkg) -> p.gamePkg = pkg; p.gameLabel = label }
        return p
    }

    private fun renderPrivate() {
        if (!Lock.unlocked) { screen = Page.HOME; renderHome(); return }
        screen = Page.PRIVATE
        addPresetsOnce()
        editing = null
        val profiles = Store.private(this)
        page {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.gradient(android.graphics.Color.rgb(55, 71, 79), android.graphics.Color.rgb(38, 50, 56), dp(24).toFloat())
                setPadding(dp(20), dp(18), dp(20), dp(18))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(Ui.text(context, "‹", 30f, Ui.WHITE).apply { setPadding(0, 0, dp(12), 0); setOnClickListener { Lock.lock(); screen = Page.HOME; renderHome() } })
                    addView(Ui.text(context, "🔒 Zona privada", 24f, Ui.WHITE, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                })
                addView(Ui.text(context, "Solo para THESKNAEP. Se cierra sola si sales de la app más de 1 minuto.", 13.5f, Ui.WHITE_SOFT)
                    .apply { setPadding(0, dp(6), 0, 0) })
            })
            gap(14)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(6), 0, dp(10))
                addView(Ui.text(context, "Perfiles privados", 19f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(Ui.badge(context, "＋  Nuevo", Ui.ACCENT, Ui.ACCENT_BG).apply {
                    textSize = 14f; setPadding(dp(14), dp(8), dp(14), dp(8))
                    setOnClickListener { chooseTemplate() }
                })
            })
            if (profiles.isEmpty()) addView(Ui.text(context, "No hay perfiles privados.", 15f, Ui.TEXT2).apply { setPadding(dp(4), 0, 0, dp(10)) })
            profiles.forEach { addView(profileCard(it, false)) }
            Profile.privatePresets().filter { pr -> profiles.none { it.name == pr.name } }.forEach { pr ->
                addView(Ui.secondaryButton(context, "＋  Agregar \"${pr.name}\"") {
                    Store.save(context, withSamp(pr)); renderPrivate()
                })
                gap(6)
            }
            gap(18)
            if (Lock.isRemembered(context)) {
                addView(Ui.text(context, "✓ Este teléfono recuerda tu sesión", 13.5f, Ui.GREEN, bold = true).apply {
                    gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(8))
                })
                addView(Ui.secondaryButton(context, "🔐  Olvidar este teléfono (pedir contraseña)") {
                    Lock.forget(this@MainActivity); Toast.makeText(context, "Listo: la próxima vez pedirá contraseña", Toast.LENGTH_SHORT).show(); renderPrivate()
                })
                gap(8)
            }
            addView(Ui.secondaryButton(context, "🚪  Cerrar sesión") { Lock.lock(); screen = Page.HOME; renderHome() })
            gap(8)
            addView(Ui.text(context, "Los perfiles privados no aparecen en el inicio ni se incluyen al exportar.", 12.5f, Ui.TEXT2).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
            })
        }
    }

    // ---------------- Pie: actualización y firma ----------------

    private fun footer() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        val pending = Updater.pending(context)
        addView(Ui.card(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(Ui.iconBubble(context, "🔄", Ui.BG, 40).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(Ui.text(context, if (pending != null) "Versión $pending disponible" else "AutoClic ${Updater.current(context)}", 16f, bold = true))
                    addView(Ui.text(context, if (pending != null) "Tienes la ${Updater.current(context)}" else "Estás en la última versión conocida", 13f, Ui.TEXT2))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            gap(10)
            addView(if (pending != null) Ui.primaryButton(context, "⬇  Actualizar ahora", Ui.ACCENT) { startUpdate() }
            else Ui.secondaryButton(context, "🔄  Buscar actualizaciones") {
                Toast.makeText(context, "Revisando…", Toast.LENGTH_SHORT).show()
                Updater.check(this@MainActivity, manual = true) { r, msg ->
                    runOnUiThread {
                        render()
                        if (r != null && Updater.newer(r.version, Updater.current(this@MainActivity))) startUpdate()
                        else Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                }
            })
            gap(6)
            addView(switchRow("Mantener siempre actualizada", "Descarga e instala sola cada versión nueva (cuando no hay un perfil funcionando)",
                Store.updAuto(context) && Store.updCheck(context)) { on ->
                Store.setUpdAuto(this@MainActivity, on)
                if (on) Store.setUpdCheck(this@MainActivity, true)
                Updater.schedule(this@MainActivity)
                if (on && Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                    Toast.makeText(this@MainActivity, "Permite a AutoClic instalar apps para que pueda actualizarse sola", Toast.LENGTH_LONG).show()
                    runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
                }
            })
        })
        gap(16)
        addView(Ui.text(context, "THESKNAEP", 15f, Ui.ACCENT, bold = true).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.25f
            // Entrada oculta a la zona privada.
            if (Lock.enabled) setOnLongClickListener { openPrivate(); true }
        })
        addView(Ui.text(context, "AutoClic ${Updater.current(context)} · creado por THESKNAEP", 12f, Ui.TEXT2).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(2), 0, dp(8))
            setOnClickListener { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.PAGE))) } }
        })
    }

    // ---------------- Actualizaciones ----------------

    private fun updateCard(v: String) = Ui.card(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(Ui.iconBubble(context, "🔄", Ui.BG, 42).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, "Versión $v disponible", 16f, bold = true))
            addView(Ui.text(context, "Tienes la ${Updater.current(context)}. Tus perfiles se mantienen.", 13f, Ui.TEXT2))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.pillButton(context, "Actualizar", Ui.ACCENT, small = true) { startUpdate() })
    }

    private fun startUpdate() {
        if (Store.runningId(this).isNotEmpty() && ClickService.instance?.isRunning == true) {
            Toast.makeText(this, "Detén el perfil que está funcionando antes de actualizar", Toast.LENGTH_LONG).show(); return
        }
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this).setTitle("Permite instalar actualizaciones")
                .setMessage("Android pide que permitas a AutoClic instalar apps. Solo lo usa para instalar sus propias versiones nuevas, firmadas con la misma llave.\n\nActiva \"Permitir de esta fuente\" y vuelve.")
                .setPositiveButton("Abrir ajustes") { _, _ ->
                    runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
                }.setNegativeButton("Cancelar", null).show()
            return
        }
        Toast.makeText(this, "Descargando la actualización…", Toast.LENGTH_SHORT).show()
        Thread {
            val r = Updater.fetch()
            if (r == null) { runOnUiThread { Toast.makeText(this, "No pude revisar (¿hay internet?)", Toast.LENGTH_LONG).show() }; return@Thread }
            Updater.install(this, r) { ok, msg ->
                runOnUiThread {
                    if (ok) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    else AlertDialog.Builder(this).setTitle("No se pudo actualizar").setMessage(msg)
                        .setPositiveButton("Ver en GitHub") { _, _ -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.PAGE))) } }
                        .setNegativeButton("Cerrar", null).show()
                }
            }
        }.start()
    }

    private fun updatesDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), 0) }
        box.addView(Ui.text(this, "Tienes la versión ${Updater.current(this)}" +
            (Updater.pending(this)?.let { " · hay una nueva: $it" } ?: ""), 15f, bold = true))
        val last = Store.updChecked(this)
        box.addView(Ui.text(this, if (last == 0L) "Nunca revisado" else "Última revisión: " +
            java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(last)), 13f, Ui.TEXT2)
            .apply { setPadding(0, dp(2), 0, dp(10)) })
        box.addView(switchRow("Avisarme de versiones nuevas", "Revisa GitHub cada 12 horas", Store.updCheck(this)) {
            Store.setUpdCheck(this, it); Updater.schedule(this)
        })
        box.addView(switchRow("Instalar solas", "Descarga e instala cuando no hay un perfil funcionando", Store.updAuto(this)) {
            Store.setUpdAuto(this, it)
        })
        box.addView(Ui.text(this, "Solo se conecta a GitHub para ver si hay versión nueva y descargarla. Antes de instalar comprueba que venga firmada con la misma llave. Android puede pedirte que confirmes.",
            12.5f, Ui.TEXT2).apply { setPadding(0, dp(10), 0, 0) })
        val d = AlertDialog.Builder(this).setTitle("Actualizaciones").setView(box)
            .setPositiveButton("Buscar ahora", null)
            .setNegativeButton("Cerrar", null).create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                Toast.makeText(this, "Revisando…", Toast.LENGTH_SHORT).show()
                Updater.check(this, manual = true) { r, msg ->
                    runOnUiThread {
                        d.dismiss(); render()
                        if (r != null && Updater.newer(r.version, Updater.current(this)))
                            AlertDialog.Builder(this).setTitle("Versión ${r.version} disponible")
                                .setMessage(r.notes.take(900))
                                .setPositiveButton("Actualizar") { _, _ -> startUpdate() }
                                .setNegativeButton("Después", null).show()
                        else Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        d.show()
    }

    private fun setupCard(done: Int, total: Int) = Ui.card(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        val bad = Phone.missing(context).size
        addView(Ui.iconBubble(context, if (bad > 0) "⚠️" else "📱", if (bad > 0) Ui.ORANGE_BG else Ui.ORANGE_BG, 44))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, "Prepara tu ${Phone.brandName}", 16f, bold = true))
            addView(Ui.text(context, if (bad > 0) "$bad ${if (bad == 1) "ajuste no está activado" else "ajustes no están activados"} · revisa"
                else "$done de $total listos · para que no cierre AutoClic", 13f, if (bad > 0) Ui.RED else Ui.TEXT2, bold = bad > 0))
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
                    1 -> { val c = p.copy(); c.id = java.util.UUID.randomUUID().toString(); c.name = "${p.name} (copia)"; Store.save(this, c); render() }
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
                render()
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
        setOnClickListener { edit(Profile.template(mode).also { it.priv = screen == Page.PRIVATE }, true) }
    }

    private fun chooseTemplate() {
        val t = templates()
        AlertDialog.Builder(this).setTitle("¿Qué quieres crear?")
            .setItems(t.map { "${it.first.emoji}  ${it.second}" }.toTypedArray()) { _, i ->
                edit(Profile.template(t[i].first).also { it.priv = screen == Page.PRIVATE }, true)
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
        if (!preStartCheck(p)) return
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

    private var skipCheckFor: String? = null

    /** Antes de iniciar: avisa de lo que el sistema dice que NO está activado. Devuelve true si puede seguir. */
    private fun preStartCheck(p: Profile): Boolean {
        if (skipCheckFor == p.id) { skipCheckFor = null; return true }
        val problems = mutableListOf<String>()
        Phone.missing(this).filter { it.key != "acc" }.forEach { problems += "• ${it.title}: no está activado" }
        Phone.steps().filter { it.check(this) == Phone.Status.UNKNOWN && !Store.mark(this, it.key) }
            .forEach { problems += "• ${it.title}: sin confirmar" }
        val b = Phone.battery(this)
        if (b != null && !b.plugged) problems += "• El teléfono no está cargando"
        if (p.gamePkg.isNotEmpty() && (p.reopen || p.dcOn) && p.reconnect.isEmpty()) problems += "• Falta grabar cómo reconectar (🔁 en el panel)"
        if (problems.isEmpty()) return true
        AlertDialog.Builder(this).setTitle("Revisa antes de dejarlo solo")
            .setMessage(problems.joinToString("\n") + "\n\nPuedes iniciar igual, pero podría detenerse sin que te enteres.")
            .setPositiveButton("Revisar") { _, _ -> renderSetup() }
            .setNegativeButton("Iniciar igual") { _, _ -> skipCheckFor = p.id; startProfile(p) }
            .show()
        return false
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
            REQ_EXPORT -> data?.data?.takeIf { resultCode == RESULT_OK }?.let { exportTo(it) }
            REQ_IMPORT -> data?.data?.takeIf { resultCode == RESULT_OK }?.let { importFrom(it) }
            REQ_IMAGE -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) pickingBmp = loadBitmap(uri)
                if (resultCode == RESULT_OK && pickingBmp == null) Toast.makeText(this, "No pude abrir esa imagen", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---------------- Exportar / importar ----------------

    private fun askExport() {
        if (Store.all(this).isEmpty()) { Toast.makeText(this, "No tienes perfiles para exportar", Toast.LENGTH_SHORT).show(); return }
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "autoclic-perfiles-$day.json")
        @Suppress("DEPRECATION") runCatching { startActivityForResult(i, REQ_EXPORT) }
    }

    private fun askImport() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        @Suppress("DEPRECATION") runCatching { startActivityForResult(i, REQ_IMPORT) }
    }

    private fun exportTo(uri: Uri) {
        val list = Store.all(this)
        val ok = runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Store.exportJson(list).toByteArray()) }
        }.isSuccess
        if (ok) Journal.add(this, "📤 Exportados ${list.size} perfiles")
        Toast.makeText(this, if (ok) "✓ ${list.size} perfiles guardados en el archivo" else "No pude guardar el archivo", Toast.LENGTH_LONG).show()
    }

    private fun importFrom(uri: Uri) {
        val incoming = runCatching {
            Store.parseExport(contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) })
        }.getOrNull()
        if (incoming.isNullOrEmpty()) {
            Toast.makeText(this, "Ese archivo no tiene perfiles de AutoClic", Toast.LENGTH_LONG).show(); return
        }
        val mine = Store.all(this).map { it.id }.toSet()
        val repeated = incoming.count { it.id in mine }
        fun save(replace: Boolean) {
            incoming.forEach { pr ->
                if (pr.id in mine && !replace) { pr.id = java.util.UUID.randomUUID().toString(); pr.name = "${pr.name} (importado)" }
                Store.save(this, pr)
            }
            Journal.add(this, "📥 Importados ${incoming.size} perfiles")
            Toast.makeText(this, "✓ ${incoming.size} perfiles importados", Toast.LENGTH_LONG).show()
            goHome()
        }
        if (repeated == 0) { save(false); return }
        AlertDialog.Builder(this).setTitle("Importar ${incoming.size} perfiles")
            .setMessage("$repeated ya existen en este teléfono. ¿Qué hago con ellos?")
            .setPositiveButton("Reemplazarlos") { _, _ -> save(true) }
            .setNegativeButton("Guardar como copia") { _, _ -> save(false) }
            .setNeutralButton("Cancelar", null).show()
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
                        repeat(3 - row.size) { addView(View(context), LinearLayout.LayoutParams(0, dp(80), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
                    })
                }
                gap(8)
                modeSection(this, p)
            })

            // ② Cada cuánto (la rutina usa la espera de cada paso)
            if (p.mode != Mode.ROUTINE) addView(Ui.card(context).apply {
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
            Mode.ROUTINE -> routineSection(box, p)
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

        addView(toggleBlock("🕐", "Horario", "Solo funciona en las horas y días que elijas; fuera de ellas descansa", p.schedOn,
            { p.schedOn = it }) { b -> scheduleOptions(b, p) })

        addView(Ui.text(context, "Si algo falla", 15f, bold = true).apply { setPadding(dp(2), dp(16), 0, dp(8)) })

        addView(toggleBlock("🔄", "Reabrir el juego si se cierra", "Si se cae o se cierra, lo vuelve a abrir solo", p.reopen,
            { p.reopen = it }) { b ->
            b.addView(sub("Reabrir después de"))
            b.addView(Ui.chipRow(this@MainActivity, listOf(1, 3, 5, 10).map { m -> Ui.chip(this@MainActivity, "$m min", p.reopenAfterMin == m) { p.reopenAfterMin = m; rerender() } }))
        })

        addView(toggleBlock("📡", "Reconocer pantallas (desconexión, expulsión…)", "Al ver una pantalla marcada: reconecta, se detiene o te avisa", p.dcOn,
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
        if (!p.hasDcRef) b.addView(Ui.text(this, "Falta mostrarle cómo se ve la desconexión", 14f, Ui.ORANGE, bold = true)
            .apply { setPadding(0, dp(2), 0, dp(6)) })
        b.addView(Ui.text(this, "Marca cada pantalla que quieras que reconozca y qué hacer al verla. Ej.: \"Server closed the connection\" → Reconectar; \"You are banned\" → Detener y avisar.",
            13.5f, Ui.TEXT2).apply { setPadding(0, 0, 0, dp(10)) })
        p.dcScreens.forEach { sc -> b.addView(screenRow(p, sc)) }
        b.addView(Ui.text(this, "Para agregar: en el juego, cuando salga la pantalla, toca 📸 en el panel. O elige una captura que ya tengas:",
            13f, Ui.TEXT2).apply { setPadding(0, dp(6), 0, dp(8)) })
        b.addView(Ui.secondaryButton(this, "🖼  Agregar desde la galería") {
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

    /** Una pantalla marcada: nombre, acción (tocar para cambiar) y borrar. */
    private fun screenRow(p: Profile, sc: DcScreen) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = Ui.rounded(Ui.CARD, dp(14).toFloat())
        setPadding(dp(10), dp(8), dp(6), dp(8))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
        addView(Ui.iconBubble(context, sc.action.emoji, Ui.BG, 34).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, sc.name, 15f, bold = true))
            addView(Ui.text(context, "Al verla: ${sc.action.label} · tocar para cambiar", 12.5f, Ui.TEXT2))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.text(context, "🗑", 18f).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("¿Borrar \"${sc.name}\"?")
                    .setPositiveButton("Borrar") { _, _ -> p.dcScreens.remove(sc); rerender() }
                    .setNegativeButton("Cancelar", null).show()
            }
        })
        setOnClickListener { editScreen(sc) }
    }

    private fun editScreen(sc: DcScreen) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), 0) }
        val name = EditText(this).apply { setText(sc.name); setSingleLine(); hint = "Nombre (ej. Baneo)" }
        box.addView(name)
        var chosen = sc.action
        val acts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        fun draw() {
            acts.removeAllViews()
            DcAction.entries.forEach { a ->
                acts.addView(Ui.chip(this, "${a.emoji}  ${a.label} — ${a.desc}", a == chosen) { chosen = a; draw() }.apply {
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
                })
            }
        }
        draw(); box.addView(acts)
        AlertDialog.Builder(this).setTitle("Pantalla marcada").setView(box)
            .setPositiveButton("Listo") { _, _ ->
                sc.name = name.text.toString().trim().ifEmpty { sc.name }; sc.action = chosen; rerender()
            }.setNegativeButton("Cancelar", null).show()
    }

    /** Marcar la zona sobre una captura elegida de la galería. */
    private fun renderPicker(p: Profile, bmp: Bitmap) {
        val v = RegionPickerView.screen(this, bmp, null, onSave = { r, action ->
            val sc = Vision.addTo(p, bmp, r, action)
            pickingBmp = null
            Toast.makeText(this, "Listo: \"${sc.name}\". Toca Guardar para conservarlo.", Toast.LENGTH_SHORT).show()
            renderEditor(p, keepScroll = true)
        }, onCancel = { pickingBmp = null; renderEditor(p, keepScroll = true) })
        setContentView(FrameLayout(this).apply { fitsSystemWindows = true; setBackgroundColor(android.graphics.Color.BLACK); addView(v) })
    }

    private fun scheduleOptions(b: LinearLayout, p: Profile) {
        fun pick(min: Int, set: (Int) -> Unit) {
            android.app.TimePickerDialog(this, { _, h, m -> set(h * 60 + m); rerender() }, min / 60, min % 60, true).show()
        }
        b.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
            addView(Ui.text(context, "Desde", 14f, Ui.TEXT2).apply { setPadding(0, 0, dp(8), 0) })
            addView(Ui.chip(context, "🕐 ${hhmm(p.schedFrom)}", true) { pick(p.schedFrom) { p.schedFrom = it } })
            addView(Ui.text(context, "hasta", 14f, Ui.TEXT2).apply { setPadding(dp(12), 0, dp(8), 0) })
            addView(Ui.chip(context, "🕐 ${hhmm(p.schedTo)}", true) { pick(p.schedTo) { p.schedTo = it } })
        })
        b.addView(sub("Días"))
        val names = listOf("L", "M", "X", "J", "V", "S", "D")
        b.addView(Ui.chipRow(this, names.mapIndexed { i, n ->
            Ui.chip(this, n, p.schedDays and (1 shl i) != 0) {
                val next = p.schedDays xor (1 shl i)
                if (next != 0) { p.schedDays = next; rerender() }
            }
        }))
        val cross = if (p.schedFrom > p.schedTo) " Cruza la medianoche: cuenta el día en que empieza." else ""
        b.addView(Ui.text(this, "Ahora: ${p.schedText()}.$cross Fuera de horario no toca nada y baja el brillo; vuelve solo a la hora indicada.",
            12.5f, Ui.TEXT2).apply { setPadding(0, dp(10), 0, 0) })
    }

    // ---------------- Rutina ----------------

    private fun routineSection(box: LinearLayout, p: Profile) {
        box.addView(info("Una lista de pasos en orden. Cada paso espera el tiempo que elijas y luego hace su acción. Al terminar el último, vuelve a empezar."))
        p.routine.forEachIndexed { i, st -> box.addView(stepRow(p, i, st)) }
        if (p.routine.isEmpty()) box.addView(Ui.text(this, "Aún no hay pasos.", 14f, Ui.ORANGE, bold = true).apply { setPadding(0, dp(4), 0, dp(8)) })
        box.addView(Ui.secondaryButton(this, "＋  Agregar paso") { addStep(p) })

        if (p.routine.any { it.kind == StepKind.CHAT })
            box.addView(switchRow("Tocar un botón Enviar", "Actívalo si el mensaje no se envía solo", p.needSend) { p.needSend = it; rerender() })

        box.addView(sub("Repetir la rutina"))
        box.addView(Ui.chipRow(this, listOf(1, 3, 10, 0).map { n ->
            Ui.chip(this, if (n == 0) "Sin fin ∞" else "$n ${if (n == 1) "vez" else "veces"}", p.routineLoops == n) { p.routineLoops = n; rerender() }
        }))
        box.addView(sub("Detener después de"))
        val limits = listOf(0, 60, 180, 480)
        box.addView(Ui.chipRow(this, limits.map { mn ->
            Ui.chip(this, if (mn == 0) "Sin límite" else fmtInterval(mn * 60), p.routineMaxMin == mn) { p.routineMaxMin = mn; rerender() }
        } + Ui.chip(this, if (p.routineMaxMin in limits) "Otro…" else "✎ ${fmtInterval(p.routineMaxMin * 60)}", p.routineMaxMin !in limits) {
            numberDialog("Detener después de (minutos)", p.routineMaxMin) { p.routineMaxMin = it; rerender() }
        }))
        if (p.routine.isNotEmpty()) box.addView(Ui.text(this,
            "Una vuelta dura unos ${fmtInterval(p.routineLapSec())}. Lo que ocurra primero (vueltas o tiempo) la detiene. Mientras espera sigue revisando desconexiones.",
            12.5f, Ui.TEXT2).apply { setPadding(0, dp(10), 0, 0) })
    }

    private fun stepRow(p: Profile, i: Int, st: RStep) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = Ui.rounded(Ui.BG, dp(14).toFloat())
        setPadding(dp(10), dp(8), dp(4), dp(8))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
        addView(Ui.text(context, "${i + 1}", 14f, Ui.ACCENT, bold = true).apply { setPadding(0, 0, dp(10), 0) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val after = if (i == 0) "de tocar Iniciar" else "del paso $i"
            addView(Ui.text(context, "⏳ ${st.waitText()} después $after", 12.5f, Ui.TEXT2))
            addView(Ui.text(context, "${st.kind.emoji} ${st.label()}", 15f, bold = true))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        fun icon(t: String, enabled: Boolean = true, on: () -> Unit) = Ui.text(context, t, 17f, if (enabled) Ui.TEXT else Ui.TEXT2).apply {
            setPadding(dp(7), dp(6), dp(7), dp(6)); alpha = if (enabled) 1f else 0.3f
            if (enabled) setOnClickListener { on() }
        }
        addView(icon("↑", i > 0) { p.routine.add(i - 1, p.routine.removeAt(i)); rerender() })
        addView(icon("↓", i < p.routine.size - 1) { p.routine.add(i + 1, p.routine.removeAt(i)); rerender() })
        addView(icon("🗑") {
            AlertDialog.Builder(this@MainActivity).setTitle("¿Borrar el paso ${i + 1}?")
                .setPositiveButton("Borrar") { _, _ -> p.routine.removeAt(i); rerender() }
                .setNegativeButton("Cancelar", null).show()
        })
        setOnClickListener { editStep(p, st, isNew = false) }
    }

    private fun addStep(p: Profile) {
        val kinds = StepKind.entries
        AlertDialog.Builder(this).setTitle("¿Qué hace este paso?")
            .setItems(kinds.map { "${it.emoji}  ${it.title}" }.toTypedArray()) { _, i ->
                val st = RStep(kind = kinds[i])
                when (st.kind) {
                    StepKind.TAP -> { st.marker = p.newTapMarker(); st.ms = 0 }
                    StepKind.MOVE -> st.ms = 2000
                    StepKind.CIRCLE -> { st.ms = 8000; st.circle = 0 }
                    else -> {}
                }
                if (p.routine.isEmpty()) st.waitSec = 60
                editStep(p, st, isNew = true)
            }.show()
    }

    private fun editStep(p: Profile, st: RStep, isNew: Boolean) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(6), dp(22), 0) }
        fun num(v: Int, hint: String) = EditText(this).apply {
            setText(if (v == 0) "" else v.toString()); this.hint = hint
            inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine(); textSize = 16f
        }
        fun row(vararg pairs: Pair<View, String>) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            pairs.forEach { (v, unit) ->
                addView(v, LinearLayout.LayoutParams(dp(70), -2))
                addView(Ui.text(context, unit, 14f, Ui.TEXT2).apply { setPadding(dp(4), 0, dp(14), 0) })
            }
        }
        val idx = if (isNew) p.routine.size else p.routine.indexOf(st)
        box.addView(sub("¿Cuándo?"))
        box.addView(Ui.text(this, if (idx <= 0) "Cuánto esperar después de tocar ▶ Iniciar:" else "Cuánto esperar después de terminar el paso $idx:",
            13.5f, Ui.TEXT2).apply { setPadding(0, 0, 0, dp(4)) })
        val wMin = num(st.waitSec / 60, "0"); val wSec = num(st.waitSec % 60, "0")
        box.addView(row(wMin to "min", wSec to "s"))
        box.addView(Ui.text(this, "Al azar hasta (opcional, para que no sea predecible):", 13.5f, Ui.TEXT2).apply { setPadding(0, dp(8), 0, dp(4)) })
        val xMin = num(if (st.randomWait) st.waitMaxSec / 60 else 0, "—"); val xSec = num(if (st.randomWait) st.waitMaxSec % 60 else 0, "—")
        box.addView(row(xMin to "min", xSec to "s"))
        box.addView(Ui.text(this, "Ej.: 30 min y al azar hasta 60 min → cada vez espera un tiempo distinto entre 30 y 60 minutos.",
            12f, Ui.TEXT2).apply { setPadding(0, dp(4), 0, 0) })

        var text: EditText? = null
        var durSec: EditText? = null
        var durMax: EditText? = null
        var chosenCircle = st.circle
        var dir = st.dir
        when (st.kind) {
            StepKind.CHAT -> {
                box.addView(sub("Qué escribir"))
                text = EditText(this).apply { setText(st.text); hint = "Ej.: /anim 3  o  tu código"; setSingleLine(); textSize = 16f }
                box.addView(text)
                box.addView(Ui.text(this, "Toca el círculo \"Chat\" para abrirlo, escribe y envía. En SA-MP el chat se cierra solo al enviar.", 12.5f, Ui.TEXT2)
                    .apply { setPadding(0, dp(6), 0, 0) })
            }
            StepKind.MOVE -> {
                box.addView(sub("Hacia dónde"))
                val dirs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                fun drawDirs() {
                    dirs.removeAllViews()
                    listOf(Dir.LEFT, Dir.UP, Dir.DOWN, Dir.RIGHT).forEach { d ->
                        dirs.addView(Ui.chip(this, d.arrow, d == dir) { dir = d; drawDirs() }.apply {
                            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
                        })
                    }
                }
                drawDirs(); box.addView(dirs)
                box.addView(sub("Durante"))
                durSec = num(st.ms / 1000, "2"); box.addView(row(durSec to "segundos"))
                box.addView(Ui.text(this, "Al azar hasta (opcional):", 13.5f, Ui.TEXT2).apply { setPadding(0, dp(8), 0, dp(4)) })
                durMax = num(if (st.randomDur) st.msMax / 1000 else 0, "—"); box.addView(row(durMax!! to "segundos"))
                box.addView(Ui.text(this, "Usa el círculo \"Joystick\" del juego.", 12.5f, Ui.TEXT2).apply { setPadding(0, dp(6), 0, 0) })
            }
            StepKind.CIRCLE -> {
                box.addView(sub("Durante"))
                durSec = num(st.ms / 1000, "8"); box.addView(row(durSec to "segundos"))
                box.addView(Ui.text(this, "Al azar hasta (opcional):", 13.5f, Ui.TEXT2).apply { setPadding(0, dp(8), 0, dp(4)) })
                durMax = num(if (st.randomDur) st.msMax / 1000 else 0, "—"); box.addView(row(durMax!! to "segundos"))
                box.addView(sub("Tamaño de la vuelta"))
                val sizes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                fun drawSizes() {
                    sizes.removeAllViews()
                    RStep.CIRCLE_NAMES.forEachIndexed { i, n ->
                        sizes.addView(Ui.chip(this, n, chosenCircle == i) { chosenCircle = i; drawSizes() }.apply {
                            gravity = Gravity.START or Gravity.CENTER_VERTICAL
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
                        })
                    }
                }
                drawSizes(); box.addView(sizes)
                box.addView(Ui.text(this, "\"Vuelta en el lugar\": da una vuelta rápida en lo que dure el paso (2 s = una vuelta) y queda casi donde estaba. Si dura más, da más vueltas. Cada vez gira hacia un lado distinto. Usa el círculo \"Joystick\": ponlo justo en el centro del joystick del juego.",
                    12.5f, Ui.TEXT2).apply { setPadding(0, dp(6), 0, 0) })
            }
            StepKind.TAP -> {
                box.addView(Ui.text(this, "Toca el círculo \"${RStep.markerTitle(st.marker)}\". Lo colocas sobre el botón del juego al iniciar.", 13.5f, Ui.TEXT2)
                    .apply { setPadding(0, dp(10), 0, 0) })
                box.addView(sub("Mantener presionado (0 = toque normal)"))
                durSec = num(st.ms / 1000, "0"); box.addView(row(durSec to "segundos"))
            }
            StepKind.REC -> box.addView(Ui.text(this,
                "Reproduce la grabación de este perfil (⏺ Grabar en el panel). Sirve para animaciones o combinaciones de botones.",
                13.5f, Ui.TEXT2).apply { setPadding(0, dp(10), 0, 0) })
        }

        AlertDialog.Builder(this).setTitle("${st.kind.emoji} ${st.kind.title}").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(if (isNew) "Agregar" else "Listo") { _, _ ->
                val w = (wMin.text.toString().toIntOrNull() ?: 0) * 60 + (wSec.text.toString().toIntOrNull() ?: 0)
                st.waitSec = w.coerceIn(0, 24 * 3600)
                val x = (xMin.text.toString().toIntOrNull() ?: 0) * 60 + (xSec.text.toString().toIntOrNull() ?: 0)
                st.waitMaxSec = if (x > st.waitSec) x.coerceAtMost(24 * 3600) else 0
                text?.let { st.text = it.text.toString().trim() }
                durSec?.let {
                    val sec = it.text.toString().toIntOrNull() ?: 0
                    st.ms = when (st.kind) {
                        StepKind.MOVE, StepKind.CIRCLE -> sec.coerceIn(1, 600) * 1000
                        else -> sec.coerceIn(0, 60) * 1000
                    }
                }
                st.dir = dir
                st.circle = chosenCircle
                durMax?.let {
                    val mx = (it.text.toString().toIntOrNull() ?: 0).coerceAtMost(600) * 1000
                    st.msMax = if (mx > st.ms) mx else 0
                }
                if (st.kind == StepKind.CHAT && st.text.isEmpty()) {
                    Toast.makeText(this, "Escribe qué mandar al chat", Toast.LENGTH_SHORT).show(); return@setPositiveButton
                }
                if (isNew) p.routine.add(st)
                rerender()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun numberDialog(title: String, value: Int, onSet: (Int) -> Unit) {
        val f = EditText(this).apply {
            setText(value.toString()); inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine()
        }
        AlertDialog.Builder(this).setTitle(title)
            .setView(FrameLayout(this).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(f) })
            .setPositiveButton("Listo") { _, _ -> onSet((f.text.toString().toIntOrNull() ?: 0).coerceIn(0, 7 * 24 * 60)) }
            .setNegativeButton("Cancelar", null).show()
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
        if (p.mode == Mode.ROUTINE) return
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
        val statuses = steps.map { Phone.status(this, it) }
        val done = statuses.count { it == Phone.Status.OK }
        val bad = statuses.count { it == Phone.Status.MISSING }
        page(keepScroll = true, bottom = {
            addView(Ui.primaryButton(context, if (done == steps.size) "✓  Todo listo" else "Listo por ahora", Ui.ACCENT) { goHome() },
                LinearLayout.LayoutParams(0, -2, 1f))
        }) {
            addView(topBar("Prepara tu ${Phone.brandName}", "$done de ${steps.size} listos · se hace una sola vez"))
            if (bad > 0) addView(Ui.text(context, "⚠  $bad ${if (bad == 1) "ajuste no está activado" else "ajustes no están activados"}. Toca \"Revisar\" en cada uno.",
                14f, Ui.RED, bold = true).apply {
                background = Ui.rounded(Ui.ORANGE_BG, dp(14).toFloat())
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
            })
            addView(Ui.text(context, "${Phone.brandName} cierra las apps que trabajan en segundo plano para ahorrar batería. Estos pasos evitan que apague AutoClic mientras cuida a tu personaje. La app revisa sola los que puede.",
                14f, Ui.TEXT2).apply { setPadding(dp(2), 0, dp(2), dp(14)) })
            steps.forEachIndexed { i, st -> addView(setupStepCard(i + 1, st, statuses[i])) }
        }
    }

    private fun setupStepCard(n: Int, s: Phone.Step, st: Phone.Status) = Ui.card(this).apply {
        val auto = s.check(context) != Phone.Status.UNKNOWN   // el sistema lo puede comprobar
        when (st) {
            Phone.Status.OK -> background = Ui.rounded(Ui.CARD, dp(20).toFloat(), Ui.GREEN_LIGHT, dp(2))
            Phone.Status.MISSING -> background = Ui.rounded(Ui.CARD, dp(20).toFloat(), Ui.RED, dp(2))
            else -> {}
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(Ui.iconBubble(context, s.emoji, if (st == Phone.Status.OK) Ui.GREEN_BG else Ui.BG, 42))
            addView(Ui.text(context, "$n. ${s.title}", 16f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(when (st) {
                Phone.Status.OK -> Ui.badge(context, if (auto) "✓ Activado" else "✓ Hecho", Ui.GREEN, Ui.GREEN_BG)
                Phone.Status.MISSING -> Ui.badge(context, "✗ No activado", Ui.RED, Ui.ORANGE_BG)
                else -> Ui.badge(context, "Pendiente", Ui.ORANGE, Ui.ORANGE_BG)
            })
        })
        addView(Ui.text(context, if (st == Phone.Status.MISSING && s.fix.isNotEmpty()) s.fix else s.how, 14f,
            if (st == Phone.Status.MISSING) Ui.TEXT else Ui.TEXT2).apply { setPadding(0, dp(10), 0, dp(4)) })
        if (auto) addView(Ui.text(context, if (st == Phone.Status.OK) "La app comprobó que está activado." else "La app comprueba este ajuste sola.",
            12.5f, Ui.TEXT2))
        else addView(Ui.text(context, "Este ajuste el teléfono no deja comprobarlo: confírmalo tú.", 12.5f, Ui.TEXT2))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        if (s.button != null && s.open != null && st != Phone.Status.OK || (s.key == "battery" && Phone.isXiaomi && s.open != null)) {
            val label = if (st == Phone.Status.MISSING) "Revisar" else s.button ?: "Abrir ajustes"
            row.addView(Ui.secondaryButton(context, label) {
                checkingKey = s.key
                s.open?.invoke(this@MainActivity)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        }
        if (!auto) {
            row.addView(Ui.chip(context, if (st == Phone.Status.OK) "Desmarcar" else "Ya lo hice ✓", st != Phone.Status.OK) {
                Store.setMark(context, s.key, st != Phone.Status.OK); renderSetup()
            }.apply { setPadding(dp(16), dp(13), dp(16), dp(13)) })
        }
        if (row.childCount > 0) addView(row)
    }

    /** Al volver de Ajustes: dice si quedó activado o qué revisar. */
    private fun verifyStep(key: String) {
        val s = Phone.steps().firstOrNull { it.key == key } ?: return
        when (s.check(this)) {
            Phone.Status.OK -> {
                Journal.add(this, "✓ Ajuste activado: ${s.title}")
                Toast.makeText(this, "✓ ${s.title}: activado", Toast.LENGTH_SHORT).show()
            }
            Phone.Status.MISSING -> AlertDialog.Builder(this)
                .setTitle("${s.title}: no está activado")
                .setMessage("Todavía no quedó activado. Revisa:\n\n${s.fix}")
                .setPositiveButton("Abrir otra vez") { _, _ -> checkingKey = s.key; s.open?.invoke(this) }
                .setNegativeButton("Después", null).show()
            Phone.Status.UNKNOWN -> if (!Store.mark(this, s.key)) AlertDialog.Builder(this)
                .setTitle("¿Lo activaste?")
                .setMessage("El teléfono no deja comprobar \"${s.title}\". ¿Quedó activado?\n\n${s.how}")
                .setPositiveButton("Sí, quedó") { _, _ -> Store.setMark(this, s.key, true); render() }
                .setNegativeButton("Todavía no", null).show()
        }
        render()
    }

    private fun topBar(title: String, subtitle: String?) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(14))
        addView(Ui.text(context, "←", 22f, Ui.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.CARD, dp(22).toFloat())
            setOnClickListener { goHome() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, title, 22f, bold = true))
            if (subtitle != null) addView(Ui.text(context, subtitle, 13.5f, Ui.TEXT2))
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    // =====================================================================
    // HISTORIAL
    // =====================================================================

    private fun renderHistory() {
        screen = Page.HISTORY
        val entries = Journal.all(this)
        page(bottom = {
            addView(Ui.secondaryButton(context, "Borrar historial") {
                AlertDialog.Builder(this@MainActivity).setTitle("¿Borrar el historial?")
                    .setPositiveButton("Borrar") { _, _ -> Journal.clear(this@MainActivity); renderHistory() }
                    .setNegativeButton("Cancelar", null).show()
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }) {
            addView(topBar("Historial", "Lo que hizo AutoClic mientras no mirabas"))
            if (entries.isEmpty()) {
                addView(Ui.text(context, "Todavía no hay nada. Aquí verás cuándo se inició, si reconectó, si reabrió el juego o si algo falló.",
                    15f, Ui.TEXT2).apply { setPadding(dp(4), dp(8), dp(4), 0) })
                return@page
            }
            entries.groupBy { it.day }.forEach { (day, list) ->
                addView(Ui.text(context, dayLabel(day), 14f, Ui.TEXT2, bold = true).apply { setPadding(dp(4), dp(10), 0, dp(6)) })
                addView(Ui.card(context).apply {
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                    list.forEachIndexed { i, e ->
                        addView(LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setPadding(0, dp(8), 0, dp(8))
                            addView(Ui.text(context, e.time, 13.5f, Ui.TEXT2).apply {
                                setTypeface(android.graphics.Typeface.MONOSPACE)
                            }, LinearLayout.LayoutParams(dp(52), -2))
                            val warn = e.text.startsWith("⚠") || e.text.startsWith("⛔") || e.text.startsWith("💥")
                            addView(Ui.text(context, e.text, 14.5f, if (warn) Ui.RED else Ui.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
                        })
                        if (i < list.size - 1) addView(View(context).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(-1, 1))
                    }
                })
            }
        }
    }

    private fun dayLabel(day: String): String {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val today = f.format(java.util.Date())
        val yesterday = f.format(java.util.Date(System.currentTimeMillis() - 86_400_000L))
        return when (day) { today -> "Hoy"; yesterday -> "Ayer"; else -> day.split("-").reversed().joinToString("/") }
    }

    // =====================================================================
    // BIENVENIDA / ACERCA DE (uso responsable)
    // =====================================================================

    private fun renderWelcome(aboutOnly: Boolean = false) {
        screen = Page.WELCOME
        page(bottom = {
            addView(Ui.primaryButton(context, if (aboutOnly) "Volver" else "Entendido, empezar") {
                Store.setMark(context, "welcome", true); goHome()
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }) {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.gradient(Ui.ACCENT, Ui.ACCENT_DARK, dp(24).toFloat())
                setPadding(dp(20), dp(22), dp(20), dp(22))
                addView(Ui.text(context, "Bienvenido a AutoClic", 26f, Ui.WHITE, bold = true))
                addView(Ui.text(context, "Toques automáticos para mantener activo a tu personaje.", 15f, Ui.WHITE_SOFT).apply { setPadding(0, dp(6), 0, 0) })
            })
            gap(14)
            fun point(emoji: String, title: String, body: String) = addView(Ui.card(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(Ui.iconBubble(context, emoji, Ui.ACCENT_BG, 40))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(Ui.text(context, title, 16f, bold = true))
                    addView(Ui.text(context, body, 14f, Ui.TEXT2).apply { setPadding(0, dp(3), 0, 0) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            point("🧩", "Usa el permiso de accesibilidad",
                "Lo necesita para tocar la pantalla donde tú elijas, saber si el juego sigue abierto, escribir tus comandos y reconocer la pantalla de desconexión.")
            point("🔒", "Tus datos no salen del teléfono",
                "Tus perfiles, grabaciones, capturas e historial se quedan solo aquí. Internet solo se usa para buscar actualizaciones en GitHub, y puedes apagarlo en ⚙️ → Actualizaciones.")
            point("✋", "Tú tienes el control",
                "Solo hace lo que configuras, y puedes pausarla o detenerla cuando quieras desde el panel o la notificación.")
            point("🤝", "Úsala con permiso",
                "Está pensada para tus propios servidores o donde el anti-AFK esté permitido. Respeta las reglas de cada servidor: AutoClic no intenta esconderse de ningún sistema anti-trampas.")
            gap(6)
            addView(Ui.text(context, "Versión ${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrDefault("")}",
                12.5f, Ui.TEXT2).apply { gravity = Gravity.CENTER })
        }
    }
}
