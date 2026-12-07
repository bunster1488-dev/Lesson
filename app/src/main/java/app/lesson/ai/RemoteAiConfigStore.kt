package app.lesson.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.lesson.system.WearChatPhone
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

data class RemoteAiConfig(val endpoint: String, val model: String, val apiKey: String)
data class RemoteAiPublicConfig(val endpoint: String, val model: String)
data class RemoteAiNamedProvider(val name: String, val endpoint: String, val model: String)

/** BYOK settings. The API secret is encrypted with a non-exportable Android Keystore key. */
object RemoteAiConfigStore {
    private const val PREFS = "remote_ai_provider"
    private const val ALIAS = "lesson.remote_ai.aes"

    fun isConfigured(context: Context): Boolean = runCatching { load(context) != null }.getOrDefault(false)
    fun isEnabled(context: Context) = preferences(context).getBoolean("enabled", false)
    internal fun hasSavedChatProvider(context: Context) =
        loadPublic(context) != null || namedProviders(context).isNotEmpty()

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
        check(preferences(context, diary).edit()
            .putString("endpoint", endpoint)
            .putString("model", model)
            .putString("secret", encrypt(key))
            .commit()) { "Не удалось сохранить настройки API." }
    }

    /** Named profiles keep secrets encrypted and are shared by chat, diary OCR and other AI tools. */
    fun namedProviders(context: Context): List<RemoteAiNamedProvider> = runCatching {
        val json = JSONArray(preferences(context).getString("named-providers", "[]"))
        List(json.length()) { json.getJSONObject(it) }
            .map { RemoteAiNamedProvider(it.getString("name"), it.getString("endpoint"), it.getString("model")) }
            .sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    fun saveNamed(context: Context, nameInput: String, endpoint: String, model: String, apiKey: String) {
        val name = nameInput.trim().take(40)
        require(name.isNotBlank()) { "Укажите название провайдера." }
        val config = validate(endpoint, model, apiKey)
        val entries = JSONArray(preferences(context).getString("named-providers", "[]"))
        val next = JSONArray()
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            if (!entry.optString("name").equals(name, ignoreCase = true)) next.put(entry)
        }
        next.put(JSONObject().put("name", name).put("endpoint", config.endpoint).put("model", config.model).put("secret", encrypt(config.apiKey)))
        check(preferences(context).edit().putString("named-providers", next.toString()).commit()) { "Не удалось сохранить провайдера." }
    }

    fun loadNamed(context: Context, name: String): RemoteAiConfig? = runCatching {
        val entries = JSONArray(preferences(context).getString("named-providers", "[]"))
        (0 until entries.length()).asSequence().map { entries.getJSONObject(it) }
            .firstOrNull { it.optString("name").equals(name, ignoreCase = true) }
            ?.let { RemoteAiConfig(it.getString("endpoint"), it.getString("model"), decrypt(it.getString("secret"))) }
    }.getOrNull()

    fun deleteNamed(context: Context, name: String) {
        val entries = JSONArray(preferences(context).getString("named-providers", "[]"))
        val next = JSONArray()
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            if (!entry.optString("name").equals(name, ignoreCase = true)) next.put(entry)
        }
        preferences(context).edit().putString("named-providers", next.toString()).apply()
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
        check(!enabled || isConfigured(context) ||
            namedProviders(context).any { loadNamed(context, it.name) != null }) {
            "Сначала укажите адрес, модель и API-ключ."
        }
        if (isEnabled(context) == enabled) return
        preferences(context).edit().putBoolean("enabled", enabled).apply()
        WearChatPhone.globalCloudChanged(context)
    }

    fun clear(context: Context) {
        val wasEnabled = isEnabled(context)
        preferences(context).edit().remove("endpoint").remove("model").remove("secret").putBoolean("enabled", false).apply()
        if (wasEnabled) WearChatPhone.globalCloudChanged(context)
    }

    fun hasSearchKey(context: Context): Boolean = searchPreferences(context).contains("tavily")

    fun loadSearchKey(context: Context): String? =
        searchPreferences(context).getString("tavily", null)?.let(::decrypt)

    fun saveSearchKey(context: Context, input: String) {
        val key = input.trim()
        require(key.startsWith("tvly-") && key.length in 16..256 && key.none(Char::isWhitespace))
        check(searchPreferences(context).edit().putString("tavily", encrypt(key)).commit())
    }

    fun clearSearchKey(context: Context) {
        check(searchPreferences(context).edit().remove("tavily").commit())
    }

    private fun searchPreferences(context: Context) =
        context.getSharedPreferences("lesson-web-search", Context.MODE_PRIVATE)

    private fun decrypt(value: String): String {
        val data = Base64.decode(value, Base64.NO_WRAP)
        require(data.size > 12) { "Сохранённый API-ключ повреждён." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return cipher.doFinal(data.copyOfRange(12, data.size)).toString(Charsets.UTF_8)
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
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
