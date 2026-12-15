package com.autoclic.app

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

/**
 * Ajustes del teléfono para que Xiaomi (HyperOS/MIUI) y Huawei (EMUI) no cierren AutoClic.
 * Cada paso sabe comprobarse (si el sistema lo permite) y abrir su pantalla de ajustes.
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

    /** OK = activado · MISSING = el sistema dice que NO está activado · UNKNOWN = no se puede comprobar. */
    enum class Status { OK, MISSING, UNKNOWN }

    /**
     * Un paso de la lista "Prepara tu teléfono".
     * [check] devuelve el estado real. [fix] explica qué revisar si no quedó activado.
     */
    class Step(
        val key: String,
        val emoji: String,
        val title: String,
        val how: String,
        val fix: String,
        val button: String?,
        val check: (Context) -> Status,
        val open: ((Activity) -> Unit)?,
    )

    fun steps(): List<Step> = buildList {
        add(Step("acc", "🧩", "Permiso de accesibilidad",
            "Es lo que deja a AutoClic tocar la pantalla y ver si el juego sigue abierto.",
            "Busca AutoClic en la lista (a veces está en \"Apps instaladas\" o \"Servicios descargados\") y enciéndelo. Si sale en gris, vuelve a la app y toca \"¿El interruptor sale en gris?\".",
            "Activar", { if (ClickService.instance != null) Status.OK else Status.MISSING }) { a ->
            a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        if (Build.VERSION.SDK_INT >= 33) add(Step("notif", "🔔", "Notificaciones",
            "Para avisarte si AutoClic se detiene o no puede reconectar.",
            "En los ajustes de notificaciones de AutoClic, enciende \"Permitir notificaciones\".",
            "Permitir", { c -> if (notificationsOn(c)) Status.OK else Status.MISSING }) { a -> requestNotifications(a) })
        add(Step("battery", "🔋", "Batería sin restricciones",
            if (isXiaomi) "Toca Permitir. Luego en Info de la app → Ahorro de batería elige \"Sin restricciones\"."
            else "Toca Permitir para que Android no la duerma.",
            "Debes elegir \"Permitir\" (o \"Sin restricciones\"). Si elegiste \"Optimizar\" o \"Restringido\", el sistema puede cerrar AutoClic.",
            "Permitir", { c -> if (ignoringBattery(c)) Status.OK else Status.MISSING }) { a -> requestBattery(a) })
        add(Step("autostart", "🚀", "Inicio automático",
            when {
                isXiaomi -> "Busca AutoClic y activa el interruptor."
                isHuawei -> "Busca AutoClic, apaga \"Administrar automáticamente\" y deja encendidas las 3 opciones: inicio automático, inicio secundario y ejecutar en segundo plano."
                else -> "Si tu teléfono tiene esta opción, actívala para AutoClic."
            },
            if (isXiaomi) "En la lista de Inicio automático, el interruptor de AutoClic debe quedar encendido (azul)."
            else "Revisa que AutoClic tenga activado el inicio automático y el uso en segundo plano.",
            "Abrir ajustes", { c -> if (isXiaomi) miuiOp(c, 10008) else Status.UNKNOWN }) { a -> openAutostart(a) })
        if (isXiaomi) add(Step("popup", "🪟", "Abrir ventanas en segundo plano",
            "Permisos → Otros permisos: activa \"Mostrar ventanas emergentes mientras se ejecuta en segundo plano\". Sin esto no puede reabrir el juego.",
            "En Otros permisos, \"Mostrar ventanas emergentes mientras se ejecuta en segundo plano\" debe decir \"Permitir siempre\".",
            "Abrir ajustes", { c -> miuiOp(c, 10021) }) { a -> openMiuiPerms(a) })
        add(Step("lock", "📌", "Fijar AutoClic en Recientes",
            when {
                isXiaomi -> "Abre Recientes, mantén presionada la tarjeta de AutoClic y toca el candado 🔒."
                isHuawei -> "Abre Recientes y desliza hacia abajo la tarjeta de AutoClic hasta que salga el candado 🔒."
                else -> "Abre Recientes y bloquea la tarjeta de AutoClic si tu teléfono lo permite."
            }, "", null, { Status.UNKNOWN }, null))
        add(Step("screenlock", "🔓", "Pantalla sin bloqueo con clave",
            "Con la pantalla bloqueada nadie puede tocar el juego. En Ajustes → Pantalla de bloqueo pon \"Ninguno\" o \"Deslizar\" (solo en el teléfono que dejas jugando).",
            "Este teléfono todavía tiene PIN, patrón, clave o huella para desbloquear. Cámbialo a \"Ninguno\" o \"Deslizar\".",
            "Abrir ajustes", { c -> if (screenLockSecure(c)) Status.MISSING else Status.OK }) { a ->
            tryStart(a, Intent(Settings.ACTION_SECURITY_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        })
    }

    /** Estado de un paso: lo comprueba el sistema o, si no se puede, lo que marcó el usuario. */
    fun status(c: Context, s: Step): Status {
        val st = s.check(c)
        if (st != Status.UNKNOWN) return st
        return if (Store.mark(c, s.key)) Status.OK else Status.UNKNOWN
    }

    fun isDone(c: Context, s: Step) = status(c, s) == Status.OK

    /** Pasos que el sistema confirma que NO están activados. */
    fun missing(c: Context) = steps().filter { it.check(c) == Status.MISSING }

    // ---------------- Comprobaciones ----------------

    fun ignoringBattery(c: Context) =
        (c.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(c.packageName)

    fun notificationsOn(c: Context): Boolean {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < 33 ||
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun screenLockSecure(c: Context) = (c.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure

    fun screenLocked(c: Context) = (c.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    /** Batería: nivel (%), temperatura (°C) y si está cargando. */
    data class Battery(val level: Int, val tempC: Float, val plugged: Boolean)

    fun battery(c: Context): Battery? = runCatching {
        val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        Battery(if (lvl < 0) -1 else lvl * 100 / scale.coerceAtLeast(1),
            i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f,
            i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }.getOrNull()

    /**
     * Permisos propios de MIUI/HyperOS (10008 = inicio automático, 10021 = abrir ventanas en
     * segundo plano). No es una API oficial: si el sistema no responde, queda "sin comprobar".
     */
    private fun miuiOp(c: Context, op: Int): Status = runCatching {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val m = AppOpsManager::class.java.getMethod("checkOpNoThrow",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
        when (m.invoke(ops, op, Process.myUid(), c.packageName) as Int) {
            AppOpsManager.MODE_ALLOWED -> Status.OK
            AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> Status.MISSING
            else -> Status.UNKNOWN
        }
    }.getOrDefault(Status.UNKNOWN)

    // ---------------- Abrir ajustes ----------------

    private fun tryStart(a: Activity, vararg intents: Intent): Boolean {
        for (i in intents) if (runCatching { a.startActivity(i) }.isSuccess) return true
        return false
    }

    private fun appDetails(a: Activity) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}"))

    private fun requestNotifications(a: Activity) {
        if (Build.VERSION.SDK_INT >= 33 &&
            a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !Store.mark(a, "notif_asked")) {
            Store.setMark(a, "notif_asked", true)
            a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
            return
        }
        tryStart(a, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName), appDetails(a))
    }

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
