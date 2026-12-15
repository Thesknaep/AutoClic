package com.autoclic.app

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Actualizaciones desde las versiones publicadas en GitHub.
 * Solo se conecta a api.github.com y a la descarga del APK de esa versión; no envía datos tuyos.
 */
object Updater {
    private const val API = "https://api.github.com/repos/Thesknaep/AutoClic/releases/latest"
    const val PAGE = "https://github.com/Thesknaep/AutoClic/releases/latest"
    private const val JOB_ID = 7701
    private const val NOTIF_ID = 31

    class Release(val tag: String, val notes: String, val apkUrl: String) {
        val version get() = tag.removePrefix("v")
    }

    fun current(c: Context): String =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "0"

    /** "2.10" es mayor que "2.9"; "2.4" es mayor que "2.3.1". */
    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** Hay una versión nueva conocida (de la última revisión). */
    fun pending(c: Context): String? =
        Store.updLatest(c).takeIf { it.isNotEmpty() && newer(it, current(c)) }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 30_000
        setRequestProperty("User-Agent", "AutoClic-Android")
        setRequestProperty("Accept", "application/vnd.github+json")
    }

    /** Consulta GitHub. Bloquea: llamar fuera del hilo principal. */
    fun fetch(): Release? = runCatching {
        val con = open(API)
        try {
            if (con.responseCode != 200) return null
            val o = JSONObject(con.inputStream.bufferedReader().readText())
            val assets = o.optJSONArray("assets")
            var apk = ""
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break }
            }
            if (apk.isEmpty() || !apk.startsWith("https://github.com/Thesknaep/AutoClic/")) null
            else Release(o.optString("tag_name"), o.optString("body"), apk)
        } finally { con.disconnect() }
    }.getOrNull()

    /**
     * Revisa y, si hay versión nueva, avisa (y la instala si así se eligió y no hay nada funcionando).
     * [manual]: el usuario tocó "Buscar ahora"; el resultado se devuelve siempre.
     */
    fun check(c: Context, manual: Boolean, done: (Release?, String) -> Unit = { _, _ -> }) {
        val app = c.applicationContext
        Thread {
            val r = fetch()
            Store.setUpdChecked(app, System.currentTimeMillis())
            if (r == null) { done(null, "No pude revisar (¿hay internet?)"); return@Thread }
            Store.setUpdLatest(app, r.version)
            if (!newer(r.version, current(app))) { done(r, "Tienes la última versión (${current(app)})"); return@Thread }
            val running = Store.runningId(app).isNotEmpty() && ClickService.instance?.isRunning == true
            if (!manual && Store.updAuto(app) && !running) {
                Journal.add(app, "🔄 Versión ${r.version} disponible: descargando")
                install(app, r) { ok, msg -> if (!ok) notifyNew(app, r) ; done(r, msg) }
            } else {
                if (!manual && Store.updNotified(app) != r.version) {
                    Store.setUpdNotified(app, r.version)
                    Journal.add(app, "🔄 Hay una versión nueva: ${r.version}")
                    notifyNew(app, r)
                }
                done(r, "Hay una versión nueva: ${r.version}")
            }
        }.start()
    }

    private fun notifyNew(c: Context, r: Release) =
        Alerts.notify(c, "AutoClic ${r.version} disponible", "Abre AutoClic y toca \"Actualizar\". Tus perfiles se mantienen.", NOTIF_ID)

    /** SHA-256 de los certificados que firman un paquete (instalado o archivo). */
    private fun certs(c: Context, apk: File?): Set<String> {
        val pm = c.packageManager
        val md = { b: ByteArray -> MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) } }
        return runCatching {
            if (Build.VERSION.SDK_INT >= 28) {
                val info = if (apk == null) pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                else pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
                val s = info?.signingInfo ?: return emptySet()
                (if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory).map { md(it.toByteArray()) }.toSet()
            } else {
                @Suppress("DEPRECATION")
                val info = if (apk == null) pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES)
                else pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION") (info?.signatures ?: emptyArray()).map { md(it.toByteArray()) }.toSet()
            }
        }.getOrDefault(emptySet())
    }

    /** Descarga el APK, comprueba que esté firmado con la MISMA llave y pide a Android instalarlo. */
    fun install(c: Context, r: Release, done: (Boolean, String) -> Unit) {
        val app = c.applicationContext
        Thread {
            val file = File(app.cacheDir, "update.apk")
            val ok = runCatching {
                file.delete()
                var con = open(r.apkUrl); con.instanceFollowRedirects = true
                con.inputStream.use { inp -> file.outputStream().use { inp.copyTo(it) } }
                con.disconnect()
                file.length() > 100_000
            }.getOrDefault(false)
            if (!ok) { done(false, "No pude descargar la actualización"); return@Thread }

            val apkInfo = app.packageManager.getPackageArchiveInfo(file.path, 0)
            if (apkInfo?.packageName != app.packageName) { file.delete(); done(false, "El archivo descargado no es AutoClic"); return@Thread }
            val mine = certs(app, null); val theirs = certs(app, file)
            if (mine.isEmpty() || theirs.isEmpty() || mine.intersect(theirs).isEmpty()) {
                file.delete()
                Journal.add(app, "⚠ La versión ${r.version} tiene otra firma: no se instaló")
                done(false, "La versión ${r.version} está firmada con otra llave. Exporta tus perfiles, desinstala e instala desde GitHub.")
                return@Thread
            }

            runCatching {
                val pi = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName)
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val cb = PendingIntent.getBroadcast(app, id, Intent(app, UpdateReceiver::class.java).putExtra("version", r.version), flags)
                    s.commit(cb.intentSender)
                }
                Journal.add(app, "🔄 Instalando la versión ${r.version}…")
                done(true, "Instalando ${r.version}…")
            }.onFailure { done(false, "Android no dejó instalar: ${it.message}") }
        }.start()
    }

    // ---------------- Revisión automática cada 12 horas ----------------

    fun schedule(c: Context) {
        val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        if (!Store.updCheck(c)) { js.cancel(JOB_ID); return }
        if (js.allPendingJobs.any { it.id == JOB_ID }) return
        js.schedule(JobInfo.Builder(JOB_ID, ComponentName(c, UpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(12 * 60 * 60 * 1000L)
            .setPersisted(true)
            .build())
    }
}

class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!Store.updCheck(this)) return false
        Updater.check(this, manual = false) { _, _ -> jobFinished(params, false) }
        return true
    }
    override fun onStopJob(params: JobParameters) = true
}

/** Respuesta de Android a la instalación. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val v = i.getStringExtra("version") ?: ""
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android pide confirmar: se abre su ventana (o un aviso para tocarla).
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else i.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val shown = MainActivity.visible && runCatching { c.startActivity(confirm) }.isSuccess
                if (!shown) {
                    val pi = PendingIntent.getActivity(c, 32, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    Alerts.notify(c, "AutoClic $v listo para instalar", "Toca aquí y confirma la actualización. Tus perfiles se mantienen.", 31, pi)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Journal.add(c, "✓ Actualizado a la versión $v")
                java.io.File(c.cacheDir, "update.apk").delete()
            }
            else -> {
                val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "cancelada"
                Journal.add(c, "⚠ Actualización a $v no instalada: $msg")
            }
        }
    }
}

/** Tras reiniciar el teléfono o actualizar la app, vuelve a programar la revisión. */
class UpdateBoot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { Updater.schedule(c) }
}
