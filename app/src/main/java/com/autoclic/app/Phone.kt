package com.autoclic.app

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Ajustes del teléfono para que Xiaomi (HyperOS/MIUI) y Huawei (EMUI) no cierren AutoClic.
 * Cada paso sabe abrir la pantalla de ajustes correcta según la marca.
 */
object Phone {
    private val maker = Build.MANUFACTURER.lowercase()
    val isXiaomi = listOf("xiaomi", "redmi", "poco").any { maker.contains(it) }
    val isHuawei = maker.contains("huawei") || maker.contains("honor")
    val brandName = when {
        isXiaomi -> "Xiaomi"
        isHuawei -> "Huawei"
        else -> Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
    }

    /** Un paso de la lista "Preparar el teléfono". [auto] = se comprueba solo; si es null el usuario lo marca. */
    class Step(
        val key: String,
        val emoji: String,
        val title: String,
        val how: String,
        val button: String?,
        val auto: ((Context) -> Boolean)?,
        val open: ((Activity) -> Unit)?,
    )

    fun steps(): List<Step> = buildList {
        add(Step("acc", "🧩", "Permiso de accesibilidad",
            "Es lo que deja a AutoClic tocar la pantalla y ver si el juego sigue abierto.",
            "Activar", { ClickService.instance != null }) { a ->
            a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        add(Step("battery", "🔋", "Batería sin restricciones",
            if (isXiaomi) "Toca Permitir. Luego en Info de la app → Ahorro de batería elige \"Sin restricciones\"."
            else if (isHuawei) "Toca Permitir para que Android no la duerma con la pantalla encendida."
            else "Toca Permitir para que Android no la duerma.",
            "Permitir", { c -> ignoringBattery(c) }) { a -> requestBattery(a) })
        add(Step("autostart", "🚀", "Inicio automático",
            when {
                isXiaomi -> "Busca AutoClic y activa el interruptor."
                isHuawei -> "Busca AutoClic, apaga \"Administrar automáticamente\" y deja encendidas las 3 opciones: inicio automático, inicio secundario y ejecutar en segundo plano."
                else -> "Si tu teléfono tiene esta opción, actívala para AutoClic."
            }, "Abrir ajustes", null) { a -> openAutostart(a) })
        if (isXiaomi) add(Step("popup", "🪟", "Abrir ventanas en segundo plano",
            "Permisos → Otros permisos: activa \"Mostrar ventanas emergentes mientras se ejecuta en segundo plano\". Sin esto no puede reabrir el juego.",
            "Abrir ajustes", null) { a -> openMiuiPerms(a) })
        add(Step("lock", "📌", "Fijar AutoClic en Recientes",
            when {
                isXiaomi -> "Abre Recientes, mantén presionada la tarjeta de AutoClic y toca el candado 🔒."
                isHuawei -> "Abre Recientes y desliza hacia abajo la tarjeta de AutoClic hasta que salga el candado 🔒."
                else -> "Abre Recientes y bloquea la tarjeta de AutoClic si tu teléfono lo permite."
            }, null, null, null))
        add(Step("power", "🔌", "Cargador y pantalla sin bloqueo",
            "Deja el teléfono enchufado. En Ajustes → Pantalla de bloqueo pon \"Ninguno\" o \"Deslizar\": con la pantalla bloqueada no se puede tocar el juego.",
            null, null, null))
    }

    fun isDone(c: Context, s: Step) = s.auto?.invoke(c) ?: Store.mark(c, s.key)

    fun ignoringBattery(c: Context) =
        (c.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(c.packageName)

    private fun tryStart(a: Activity, vararg intents: Intent): Boolean {
        for (i in intents) if (runCatching { a.startActivity(i) }.isSuccess) return true
        return false
    }

    private fun appDetails(a: Activity) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}"))

    @android.annotation.SuppressLint("BatteryLife")
    private fun requestBattery(a: Activity) {
        if (ignoringBattery(a) && isXiaomi) { tryStart(a, appDetails(a)); return }
        tryStart(a,
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${a.packageName}")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appDetails(a))
    }

    private fun comp(pkg: String, cls: String) = Intent().setComponent(ComponentName(pkg, cls))

    private fun openAutostart(a: Activity) {
        val ok = when {
            isXiaomi -> tryStart(a, comp("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
            isHuawei -> tryStart(a,
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"))
            else -> false
        }
        if (!ok) tryStart(a, appDetails(a))
    }

    private fun openMiuiPerms(a: Activity) {
        val ok = tryStart(a,
            Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", a.packageName),
            Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.AppPermissionsEditorActivity")
                .putExtra("extra_pkgname", a.packageName))
        if (!ok) tryStart(a, appDetails(a))
    }
}
