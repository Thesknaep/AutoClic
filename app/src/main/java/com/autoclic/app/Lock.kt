package com.autoclic.app

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Zona privada: un usuario y una contraseña que se crean EN ESTE TELÉFONO.
 * No se guardan tal cual: solo una "huella" (PBKDF2 con sal al azar), así no se pueden leer.
 * Nada de esto está en el código ni en GitHub.
 */
object Lock {
    private const val ITER = 60_000
    private fun prefs(c: Context) = c.getSharedPreferences("autoclic_lock", Context.MODE_PRIVATE)

    /** Abierta en esta sesión de la app (se cierra al salir un rato o con "Cerrar sesión"). */
    @Volatile var unlocked = false
        private set
    private var leftAt = 0L

    fun isSet(c: Context) = prefs(c).contains("hash")

    private fun derive(user: String, pass: String, salt: ByteArray): ByteArray {
        val chars = (user.trim().lowercase() + "\u0000" + pass).toCharArray()
        val spec = PBEKeySpec(chars, salt, ITER, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.also { spec.clearPassword() }
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    /** Crea (o cambia) el usuario y la contraseña. Lento a propósito: llamar fuera del hilo principal. */
    fun create(c: Context, user: String, pass: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(c).edit().putString("salt", b64(salt)).putString("hash", b64(derive(user, pass, salt)))
            .putInt("fails", 0).putLong("until", 0).apply()
        unlocked = true
    }

    /** Segundos que faltan para poder intentar de nuevo (tras varios errores), o 0. */
    fun waitSec(c: Context): Int {
        val until = prefs(c).getLong("until", 0)
        val now = System.currentTimeMillis()
        return if (until > now) ((until - now + 999) / 1000).toInt() else 0
    }

    /** Comprueba usuario y contraseña. Lento a propósito: llamar fuera del hilo principal. */
    fun verify(c: Context, user: String, pass: String): Boolean {
        if (waitSec(c) > 0) return false
        val pr = prefs(c)
        val salt = Base64.decode(pr.getString("salt", "") ?: "", Base64.NO_WRAP)
        val good = Base64.decode(pr.getString("hash", "") ?: "", Base64.NO_WRAP)
        val ok = good.isNotEmpty() && MessageDigest.isEqual(derive(user, pass, salt), good)
        if (ok) {
            pr.edit().putInt("fails", 0).putLong("until", 0).apply()
            unlocked = true
        } else {
            val f = pr.getInt("fails", 0) + 1
            // Desde el 5.º error: espera 30 s, luego 1 min, 2 min… (máx. 30 min).
            val wait = if (f >= 5) minOf(30_000L shl (f - 5).coerceAtMost(6), 30 * 60_000L) else 0L
            pr.edit().putInt("fails", f).putLong("until", if (wait > 0) System.currentTimeMillis() + wait else 0).apply()
        }
        return ok
    }

    fun lock() { unlocked = false }

    /** Se llama al salir de la app y al volver: si pasó más de 1 minuto fuera, se cierra. */
    fun left() { leftAt = SystemClock.elapsedRealtime() }
    fun back(): Boolean {
        val expired = unlocked && leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000
        if (expired) unlocked = false
        leftAt = 0
        return expired
    }

    /** "Olvidé mi contraseña": borra el usuario, la contraseña y TODOS los perfiles privados. */
    fun reset(c: Context) {
        Store.all(c, includePrivate = true).filter { it.priv }.forEach { Store.delete(c, it.id) }
        prefs(c).edit().clear().apply()
        unlocked = false
    }
}
