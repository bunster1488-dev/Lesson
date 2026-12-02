package app.lesson.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class RemoteAiConfig(val endpoint: String, val model: String, val apiKey: String)
data class RemoteAiPublicConfig(val endpoint: String, val model: String)

/** BYOK settings. The API secret is encrypted with a non-exportable Android Keystore key. */
object RemoteAiConfigStore {
    private const val PREFS = "remote_ai_provider"
    private const val ALIAS = "lesson.remote_ai.aes"

    fun isConfigured(context: Context): Boolean = runCatching { load(context) != null }.getOrDefault(false)
    fun isEnabled(context: Context) = preferences(context).getBoolean("enabled", false)

    fun load(context: Context, diary: Boolean = false): RemoteAiConfig? {
        val prefs = preferences(context, diary)
        val endpoint = prefs.getString("endpoint", null) ?: return null
        val model = prefs.getString("model", null) ?: return null
        val encoded = prefs.getString("secret", null) ?: return null
        return RemoteAiConfig(endpoint, model, decrypt(encoded))
    }

    /** Returns editable provider identity without decrypting or exposing the stored secret. */
    fun loadPublic(context: Context, diary: Boolean = false): RemoteAiPublicConfig? {
        val prefs = preferences(context, diary)
        val endpoint = prefs.getString("endpoint", null) ?: return null
        val model = prefs.getString("model", null) ?: return null
        if (prefs.getString("secret", null).isNullOrBlank()) return null
        return RemoteAiPublicConfig(endpoint, model)
    }

    fun save(context: Context, endpointInput: String, modelInput: String, apiKeyInput: String, diary: Boolean = false) {
        val (endpoint, model, key) = validate(endpointInput, modelInput, apiKeyInput)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.iv + cipher.doFinal(key.toByteArray(Charsets.UTF_8))
        check(preferences(context, diary).edit()
            .putString("endpoint", endpoint)
            .putString("model", model)
            .putString("secret", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .commit()) { "Не удалось сохранить настройки API." }
    }

    internal fun validate(endpointInput: String, modelInput: String, apiKeyInput: String): RemoteAiConfig {
        val endpoint = endpointInput.trim().trimEnd('/')
        val model = modelInput.trim()
        val key = apiKeyInput.trim()
        val uri = java.net.URI(endpoint)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
            "Укажите HTTPS-адрес провайдера без параметров и учётных данных."
        }
        require(endpoint.length <= 500 && model.length in 1..200 && (key == "free" || key.length in 8..512)) {
            "Проверьте адрес, модель и API-ключ."
        }
        return RemoteAiConfig(endpoint, model, key)
    }

    fun clearDiary(context: Context) {
        preferences(context, diary = true).edit().clear().apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        check(!enabled || isConfigured(context)) { "Сначала укажите адрес, модель и API-ключ." }
        preferences(context).edit().putBoolean("enabled", enabled).apply()
    }

    fun clear(context: Context) {
        preferences(context).edit().remove("endpoint").remove("model").remove("secret").putBoolean("enabled", false).apply()
    }

    private fun decrypt(value: String): String {
        val data = Base64.decode(value, Base64.NO_WRAP)
        require(data.size > 12) { "Сохранённый API-ключ повреждён." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return cipher.doFinal(data.copyOfRange(12, data.size)).toString(Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    private fun preferences(context: Context, diary: Boolean = false) =
        context.applicationContext.getSharedPreferences(if (diary) "${PREFS}_diary" else PREFS, Context.MODE_PRIVATE)
}
