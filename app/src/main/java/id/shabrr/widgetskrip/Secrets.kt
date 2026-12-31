package id.shabrr.widgetskrip

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Secret terenkripsi Android Keystore (AES-GCM). Nilai tidak pernah masuk JavaScript. */
object Secrets {
    private const val ALIAS = "widget-skrip-secrets"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }

    fun put(ctx: Context, widgetId: Long, name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val stored = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ct, Base64.NO_WRAP)
        prefs(ctx).edit().putString("$widgetId:$name", stored).apply()
    }

    fun get(ctx: Context, widgetId: Long, name: String): String? {
        val stored = prefs(ctx).getString("$widgetId:$name", null) ?: return null
        val (ivB64, ctB64) = stored.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(),
            GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
    }

    fun has(ctx: Context, widgetId: Long, name: String) =
        prefs(ctx).contains("$widgetId:$name")

    fun deleteAll(ctx: Context, widgetId: Long) {
        val e = prefs(ctx).edit()
        prefs(ctx).all.keys.filter { it.startsWith("$widgetId:") }.forEach { e.remove(it) }
        e.apply()
    }
}

/** Penggantian {{secret:NAMA}} dan pencocokan host. Murni, teruji unit test. */
object SecretSubstitution {
    private val pattern = Regex("""\{\{secret:([A-Za-z0-9_]+)}}""")

    fun namesIn(text: String): List<String> = pattern.findAll(text).map { it.groupValues[1] }.toList()

    /**
     * Ganti placeholder hanya jika host request sama persis dengan host terdaftar secret itu.
     * @param declared nama -> host yang disetujui pengguna
     * @param values nama -> nilai (hanya dipanggil di Kotlin)
     */
    fun substitute(text: String, requestHost: String,
                   declared: Map<String, String>, values: Map<String, String>): String =
        pattern.replace(text) { m ->
            val name = m.groupValues[1]
            val host = declared[name]
            if (host != null && host.equals(requestHost, ignoreCase = true)) {
                values[name] ?: throw IllegalStateException("Secret $name belum diisi")
            } else {
                throw IllegalStateException("Secret $name tidak boleh dikirim ke host $requestHost")
            }
        }
}
