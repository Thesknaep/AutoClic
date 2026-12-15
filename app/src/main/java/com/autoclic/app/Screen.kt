package com.autoclic.app

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import android.annotation.TargetApi

/**
 * Captura de pantalla para detectar la desconexión.
 *  - Android 11+ (Xiaomi 15T): el servicio de accesibilidad saca la captura solo, sin pedir nada.
 *  - Android 8–10 (Huawei P40 Lite): se usa "grabación de pantalla" (MediaProjection);
 *    Android pide permiso una vez cada vez que inicias un perfil con detección.
 */
object Screen {
    val needsProjection get() = Build.VERSION.SDK_INT < 30

    fun canGrab() = !needsProjection || KeepAliveService.projection != null

    fun grab(svc: AccessibilityService, cb: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT >= 30) grabA11y(svc, cb) else KeepAliveService.grab(svc, cb)
    }

    @TargetApi(30)
    private fun grabA11y(svc: AccessibilityService, cb: (Bitmap?) -> Unit) {
        runCatching {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, svc.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    val hb = r.hardwareBuffer
                    val bmp = runCatching {
                        Bitmap.wrapHardwareBuffer(hb, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    }.getOrNull()
                    hb.close()
                    cb(bmp)
                }
                override fun onFailure(errorCode: Int) = cb(null)
            })
        }.onFailure { cb(null) }
    }
}

/**
 * Servicio en primer plano (notificación fija) mientras un perfil funciona.
 * Hace que Xiaomi/Huawei no cierren la app, y en Android 10 guarda el permiso de captura.
 */
class KeepAliveService : Service() {

    companion object {
        var projection: MediaProjection? = null
            private set
        private const val CH = "autoclic_run"
        private val handler = Handler(Looper.getMainLooper())
        private var running: KeepAliveService? = null
        private var lastText = "Cuidando tu perfil."
        private var lastPaused = false

        /** Cambia el texto de la notificación fija (y el botón Pausar/Reanudar). */
        fun update(text: String, paused: Boolean) {
            if (text == lastText && paused == lastPaused) return
            lastText = text; lastPaused = paused
            val s = running ?: return
            runCatching {
                (s.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, s.buildNotification())
            }
        }

        fun start(ctx: Context, resultCode: Int = 0, data: Intent? = null) {
            val i = Intent(ctx, KeepAliveService::class.java)
            if (data != null) i.putExtra("code", resultCode).putExtra("data", data)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, KeepAliveService::class.java)) }
        }

        /** Captura con MediaProjection (solo Android 8–10). */
        fun grab(ctx: Context, cb: (Bitmap?) -> Unit) {
            val mp = projection ?: return cb(null)
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val real = Point()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(real)
            val w = real.x / 2; val h = real.y / 2
            val dpi = ctx.resources.displayMetrics.densityDpi / 2
            val reader = runCatching { ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2) }.getOrNull() ?: return cb(null)
            val vd = runCatching {
                mp.createVirtualDisplay("autoclic", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface, null, handler)
            }.getOrNull()
            if (vd == null) { reader.close(); return cb(null) }

            var finished = false
            fun finish(bmp: Bitmap?) {
                if (finished) return
                finished = true
                runCatching { vd.release() }; runCatching { reader.close() }
                cb(bmp)
            }
            fun take(): Boolean {
                val img = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return false
                val bmp = runCatching { toBitmap(img, w, h) }.getOrNull()
                img.close(); finish(bmp); return true
            }
            // Espera un momento para no quedarse con un primer cuadro vacío.
            handler.postDelayed({
                if (finished) return@postDelayed
                if (!take()) reader.setOnImageAvailableListener({ take() }, handler)
            }, 400)
            handler.postDelayed({ finish(null) }, 2500)
        }

        private fun toBitmap(img: Image, w: Int, h: Int): Bitmap {
            val plane = img.planes[0]
            val ps = plane.pixelStride; val rs = plane.rowStride
            val padded = Bitmap.createBitmap(w + (rs - ps * w) / ps, h, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(plane.buffer)
            return if (padded.width == w) padded else Bitmap.createBitmap(padded, 0, 0, w, h)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Botones de la notificación: pausar / reanudar / detener.
        val action = intent?.getStringExtra("action")
        if (action != null) {
            ClickService.instance?.remote(action)
            if (action == "stop") stopSelf()
            return START_NOT_STICKY
        }
        running = this
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("data", Intent::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra("data")
        val n = buildNotification()
        runCatching {
            when {
                Build.VERSION.SDK_INT >= 34 -> startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                Build.VERSION.SDK_INT >= 29 -> startForeground(1, n,
                    if (data != null) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
                else -> startForeground(1, n)
            }
        }
        if (data != null && Build.VERSION.SDK_INT < 30) {
            projection?.stop()
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = runCatching { mpm.getMediaProjection(intent!!.getIntExtra("code", 0), data) }.getOrNull()
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { projection = null }
            }, handler)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = null
        runCatching { projection?.stop() }
        projection = null
        super.onDestroy()
    }

    private fun actionIntent(action: String, code: Int) = PendingIntent.getService(this, code,
        Intent(this, KeepAliveService::class.java).putExtra("action", action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
            nm.createNotificationChannel(NotificationChannel(CH, "AutoClic en marcha", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("AutoClic está funcionando")
            .setContentText(lastText)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, if (lastPaused) "▶ Reanudar" else "⏸ Pausar",
                actionIntent(if (lastPaused) "resume" else "pause", 10)).build())
            .addAction(Notification.Action.Builder(null, "■ Detener", actionIntent("stop", 11)).build())
            .build()
    }
}
