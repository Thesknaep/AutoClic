package com.autoclic.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Botón "AutoClic" en los ajustes rápidos (la cortina que bajas desde arriba).
 * - Si está funcionando: lo pausa o lo reanuda.
 * - Si no hay nada abierto: abre la app para elegir un perfil.
 */
class QuickTile : TileService() {

    override fun onStartListening() { draw() }

    override fun onClick() {
        val svc = ClickService.instance
        if (svc != null && svc.tileMode != 0) {
            svc.remote("toggle")
            draw()
            return
        }
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = android.app.PendingIntent.getActivity(this, 7, open,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(open)
        }
    }

    private fun draw() {
        val tile = qsTile ?: return
        val svc = ClickService.instance
        val mode = svc?.tileMode ?: 0
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.label = "AutoClic"
        tile.state = if (mode == 1) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = when (mode) {
            1 -> "Funcionando"
            2 -> "En pausa"
            else -> if (svc == null) "Sin accesibilidad" else "Toca para abrir"
        }
        tile.updateTile()
    }

    companion object {
        /** Pide a Android que vuelva a dibujar el botón (cuando cambia el estado). */
        fun refresh(ctx: Context) {
            runCatching { requestListeningState(ctx, ComponentName(ctx, QuickTile::class.java)) }
        }
    }
}
