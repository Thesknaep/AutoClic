package com.autoclic.app

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Arranque de la app: guarda en el historial si la app se cae por un error. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { Journal.add(this, "💥 La app tuvo un error y se cerró: ${e.javaClass.simpleName} ${e.message ?: ""}".trim()) }
            prev?.uncaughtException(t, e)
        }
    }
}

/**
 * Historial de lo que pasó (en el teléfono, archivo historial.txt). Nada sale del teléfono.
 * Cada línea: "aaaa-mm-dd hh:mm:ss|mensaje".
 */
object Journal {
    private const val FILE = "historial.txt"
    private const val KEEP = 400
    private val fmt get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    class Entry(val day: String, val time: String, val text: String)

    @Synchronized
    fun add(c: Context, msg: String) {
        runCatching {
            val f = File(c.filesDir, FILE)
            f.appendText("${fmt.format(Date())}|${msg.replace('\n', ' ')}\n")
            if (f.length() > 64_000) {
                val lines = f.readLines().takeLast(KEEP)
                f.writeText(lines.joinToString("\n", postfix = "\n"))
            }
        }
    }

    /** Lo más nuevo primero. */
    fun all(c: Context): List<Entry> = runCatching {
        File(c.filesDir, FILE).readLines().mapNotNull { line ->
            val i = line.indexOf('|'); if (i < 19) return@mapNotNull null
            Entry(line.substring(0, 10), line.substring(11, 16), line.substring(i + 1))
        }.asReversed()
    }.getOrDefault(emptyList())

    fun clear(c: Context) { runCatching { File(c.filesDir, FILE).delete() } }
}

/** Avisos importantes como notificación (si AutoClic se detuvo, no pudo reconectar, etc.). */
object Alerts {
    private const val CH = "autoclic_alerts"

    fun notify(c: Context, title: String, text: String, id: Int = 2, tap: PendingIntent? = null) {
        runCatching {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
                nm.createNotificationChannel(NotificationChannel(CH, "Avisos de AutoClic", NotificationManager.IMPORTANCE_HIGH))
            }
            val open = PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CH) else @Suppress("DEPRECATION") Notification.Builder(c)
            nm.notify(id, b.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(title).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(tap ?: open).setAutoCancel(true).build())
        }
    }
}
