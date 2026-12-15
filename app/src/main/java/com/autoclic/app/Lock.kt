package com.autoclic.app

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Zona privada: UNA sola cuenta, la del autor (THESKNAEP).
 *
 * La app no guarda el usuario ni la contraseña: solo una "huella" (PBKDF2-HMAC-SHA256 con sal)
 * que se agrega al compilar desde %USERPROFILE%\.autoclic\owner.properties. Ese archivo NO está
 * en GitHub. Si se compila sin él, la zona privada no existe. Nadie puede crear otra cuenta.
 */
object Lock {
    private fun prefs(c: Context) = c.getSharedPreferences("autoclic_lock", Context.MODE_PRIVATE)

    private val salt: ByteArray = runCatching { Base64.decode(BuildConfig.OWNER_SALT, Base64.NO_WRAP) }.getOrDefault(ByteArray(0))
    private val hash: ByteArray = runCatching { Base64.decode(BuildConfig.OWNER_HASH, Base64.NO_WRAP) }.getOrDefault(ByteArray(0))

    /** ¿Esta versión trae la cuenta del autor? Si no, la zona privada no aparece. */
    val enabled get() = salt.size >= 16 && hash.size == 32 && BuildConfig.OWNER_ITER >= 100_000

    /** Abierta en esta sesión (se cierra al salir más de 1 minuto o con "Cerrar sesión"). */
    @Volatile var unlocked = false
        private set
    private var leftAt = 0L

    /**
     * Las versiones 2.7 y 2.8 dejaban crear una cuenta en cada teléfono.
     * Esas cuentas ya no valen: se borran (los perfiles privados quedan ocultos).
     */
    fun migrate(c: Context) {
        val p = prefs(c)
        if (p.contains("hash") || p.contains("salt")) p.edit().remove("hash").remove("salt").apply()
    }

    /** PBKDF2-HMAC-SHA256 sobre los bytes UTF-8 (igual que el programa que crea la huella). */
    private fun pbkdf2(password: ByteArray, salt: ByteArray, iter: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
        mac.update(salt); mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val out = u.copyOf()
        for (i in 1 until iter) {
            u = mac.doFinal(u)
            for (j in out.indices) out[j] = (out[j].toInt() xor u[j].toInt()).toByte()
        }
        return out
    }

    /** Segundos que faltan para poder intentar de nuevo (tras varios errores), o 0. */
    fun waitSec(c: Context): Int {
        val until = prefs(c).getLong("until", 0)
        val now = System.currentTimeMillis()
        return if (until > now) ((until - now + 999) / 1000).toInt() else 0
    }

    /** Comprueba usuario y contraseña. Lento a propósito: llamar fuera del hilo principal. */
    fun verify(c: Context, user: String, pass: String): Boolean {
        if (!enabled || waitSec(c) > 0) return false
        val secret = (user.trim().lowercase() + "\u0000" + pass).toByteArray(Charsets.UTF_8)
        val ok = MessageDigest.isEqual(pbkdf2(secret, salt, BuildConfig.OWNER_ITER), hash)
        val pr = prefs(c)
        if (ok) {
            pr.edit().putInt("fails", 0).putLong("until", 0).apply()
            unlocked = true
        } else {
            val f = pr.getInt("fails", 0) + 1
            // Desde el 3.er error: espera 1 min, luego 2, 4, 8… (máx. 1 hora).
            val wait = if (f >= 3) minOf(60_000L shl (f - 3).coerceAtMost(6), 60 * 60_000L) else 0L
            pr.edit().putInt("fails", f).putLong("until", if (wait > 0) System.currentTimeMillis() + wait else 0).apply()
        }
        return ok
    }

    fun lock() { unlocked = false }

    // ---------------- Recordar en este teléfono ----------------
    // Se guarda la huella de la cuenta cifrada con una llave del Android Keystore (no se puede
    // sacar del teléfono). Si en otra versión cambia la cuenta, deja de valer sola.

    private const val KEY_ALIAS = "autoclic_private_remember"

    private fun key(create: Boolean): javax.crypto.SecretKey? = runCatching {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? javax.crypto.SecretKey) ?: if (!create) null else {
            val g = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            g.init(android.security.keystore.KeyGenParameterSpec.Builder(KEY_ALIAS,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            g.generateKey()
        }
    }.getOrNull()

    fun isRemembered(c: Context) = prefs(c).contains("remember")

    /** Guarda la sesión en este teléfono (después de entrar con usuario y contraseña). */
    fun remember(c: Context) {
        val k = key(create = true) ?: return
        runCatching {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply { init(javax.crypto.Cipher.ENCRYPT_MODE, k) }
            val blob = cipher.iv + cipher.doFinal(hash)
            prefs(c).edit().putString("remember", Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
        }
    }

    /** Si este teléfono recuerda la sesión, entra sin contraseña. */
    fun tryRemembered(c: Context): Boolean {
        if (!enabled) return false
        val raw = prefs(c).getString("remember", null) ?: return false
        val ok = runCatching {
            val blob = Base64.decode(raw, Base64.NO_WRAP)
            val k = key(create = false) ?: return@runCatching false
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, k, javax.crypto.spec.GCMParameterSpec(128, blob, 0, 12))
            MessageDigest.isEqual(cipher.doFinal(blob, 12, blob.size - 12), hash)
        }.getOrDefault(false)
        if (ok) unlocked = true else forget(c)
        return ok
    }

    /** Olvida este teléfono: la próxima vez pide usuario y contraseña. */
    fun forget(c: Context) {
        prefs(c).edit().remove("remember").apply()
        runCatching { java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY_ALIAS) }
    }

    fun left() { leftAt = SystemClock.elapsedRealtime() }
    fun back(): Boolean {
        val expired = unlocked && leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000
        if (expired) unlocked = false
        leftAt = 0
        return expired
    }
}
