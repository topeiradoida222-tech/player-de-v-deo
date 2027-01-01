package com.meuplayer.app

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object Prefs {
    private lateinit var sp: SharedPreferences
    private lateinit var rs: SharedPreferences

    fun init(c: Context) {
        sp = c.getSharedPreferences("main", Context.MODE_PRIVATE)
        rs = c.getSharedPreferences("resume", Context.MODE_PRIVATE)
    }

    // ---- Configurações ----
    var secureScreen: Boolean
        get() = sp.getBoolean("secure", true)
        set(v) { sp.edit().putBoolean("secure", v).apply() }

    var pinAsked: Boolean
        get() = sp.getBoolean("pin_asked", false)
        set(v) { sp.edit().putBoolean("pin_asked", v).apply() }

    /** Tempo fora do app antes de pedir a senha de novo. */
    var graceMs: Long
        get() = sp.getLong("grace", 30_000L)
        set(v) { sp.edit().putLong("grace", v).apply() }

    /** 0 nome A-Z, 1 nome Z-A, 2 mais novos, 3 mais antigos, 4 maiores, 5 menores */
    var sortMode: Int
        get() = sp.getInt("sort", 0)
        set(v) { sp.edit().putInt("sort", v).apply() }

    /** Volume do player (0 a 1), ajuste fino além das teclas de volume do tablet. */
    var playerVolume: Float
        get() = sp.getFloat("pvol", 1f)
        set(v) { sp.edit().putFloat("pvol", v).apply() }

    /** No navegador de pastas, mostrar também arquivos que não são vídeo/áudio/foto (para o gerenciador). */
    var showAllFiles: Boolean
        get() = sp.getBoolean("show_all", true)
        set(v) { sp.edit().putBoolean("show_all", v).apply() }

    // ---- Senha (guardada só como hash PBKDF2 com sal) ----
    val hasPin: Boolean get() = sp.contains("pin_hash")

    var failCount: Int
        get() = sp.getInt("fail", 0)
        set(v) { sp.edit().putInt("fail", v).apply() }

    var lockUntil: Long
        get() = sp.getLong("lock_until", 0L)
        set(v) { sp.edit().putLong("lock_until", v).apply() }

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit()
            .putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pin_hash", Base64.encodeToString(hash(pin, salt), Base64.NO_WRAP))
            .apply()
    }

    fun checkPin(pin: String): Boolean {
        val s = sp.getString("pin_salt", null) ?: return false
        val h = sp.getString("pin_hash", null) ?: return false
        val calc = hash(pin, Base64.decode(s, Base64.NO_WRAP))
        return MessageDigest.isEqual(calc, Base64.decode(h, Base64.NO_WRAP))
    }

    fun clearPin() {
        sp.edit().remove("pin_salt").remove("pin_hash").apply()
        failCount = 0
        lockUntil = 0L
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 60_000, 256))
            .encoded

    // ---- Pastas adicionadas ----
    fun sources(): List<String> {
        val a = JSONArray(sp.getString("sources", "[]"))
        return List(a.length()) { a.getString(it) }
    }

    fun setSources(l: List<String>) {
        val a = JSONArray()
        l.forEach { a.put(it) }
        sp.edit().putString("sources", a.toString()).apply()
    }

    fun addSource(u: String) {
        val l = sources().toMutableList()
        if (u !in l) { l.add(u); setSources(l) }
    }

    fun removeSource(u: String) {
        setSources(sources().filter { it != u })
    }

    // ---- Retomar de onde parou ----
    fun getResume(uri: Uri): Long = rs.getLong(uri.toString(), 0L)
    fun setResume(uri: Uri, pos: Long) {
        if (Storage.isExternal(uri)) return // nada de disco externo fica salvo
        rs.edit().putLong(uri.toString(), pos).apply()
    }

    fun purgeExternalResume() {
        val ed = rs.edit()
        for (k in rs.all.keys) {
            if (Storage.isExternal(Uri.parse(k))) ed.remove(k)
        }
        ed.apply()
    }
    fun clearResume(uri: Uri) { rs.edit().remove(uri.toString()).apply() }
}
