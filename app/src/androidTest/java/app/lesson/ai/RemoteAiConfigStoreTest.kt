package app.lesson.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class RemoteAiConfigStoreTest {
    @Test fun apiKeyIsEncryptedAndRequiresHttps() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        RemoteAiConfigStore.clear(context)
        val prefs = context.getSharedPreferences("remote_ai_provider", 0)
        val namedBefore = prefs.getString("named-providers", null)
        try {
            assertFalse(runCatching { RemoteAiConfigStore.save(context, "http://example.org/v1", "model", "dummy-secret-123") }.isSuccess)
            RemoteAiConfigStore.save(context, "https://example.org/v1", "model", "dummy-secret-123")
            val saved = prefs.getString("secret", null)
            assertNotNull(saved)
            assertFalse(saved!!.contains("dummy-secret-123"))
            assertEquals("dummy-secret-123", RemoteAiConfigStore.load(context)?.apiKey)
            assertEquals(RemoteAiPublicConfig("https://example.org/v1", "model"), RemoteAiConfigStore.loadPublic(context))
            assertFalse(RemoteAiConfigStore.loadPublic(context).toString().contains("dummy-secret-123"))
            assertTrue(runCatching { RemoteAiConfigStore.setEnabled(context, true) }.isSuccess)
            assertTrue(RemoteAiConfigStore.isEnabled(context))
            RemoteAiConfigStore.save(context, "https://api.llmfaucet.dev/v1", "auto", "free")
            assertEquals("free", RemoteAiConfigStore.load(context)?.apiKey)
        } finally {
            RemoteAiConfigStore.clear(context)
            prefs.edit().putString("named-providers", namedBefore).commit()
        }
    }

    @Test fun savedMetadataSurvivesUnreadableKeysAndBadRows() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("remote_ai_provider", 0)
        val before = prefs.getString("named-providers", null)
        val named = "QA unavailable provider"
        val endpoint = "https://example.org/v1"
        try {
            val entries = JSONArray().put("Invalid row").put(JSONObject()
                .put("name", named).put("endpoint", endpoint).put("model", "qa-model")
                .put("secret", "damaged-secret"))
            prefs.edit().putString("named-providers", entries.toString()).commit()
            RemoteAiConfigStore.saveNamed(context, "QA usable provider", endpoint, "qa-other-model", "qa-synthetic-key")
            val profiles = RemoteAiConfigStore.namedProviders(context)
            assertEquals(2, profiles.size)
            assertEquals(RemoteAiNamedProvider(named, endpoint, "qa-model"), profiles.first { it.name == named })
            assertNull(RemoteAiConfigStore.savedKeyForEndpoint(context, endpoint, name = named))
            assertEquals("qa-synthetic-key",
                RemoteAiConfigStore.savedKeyForEndpoint(context, "$endpoint/", name = "QA usable provider"))
            assertNull(RemoteAiConfigStore.savedKeyForEndpoint(context, "https://example.net/v1", name = "QA usable provider"))
            assertEquals("Invalid row", JSONArray(prefs.getString("named-providers", null)).getString(0))
            assertFalse(runCatching {
                RemoteAiConfigStore.saveNamed(context, "qa usable provider", "https://example.net/v1",
                    "qa-overwrite", "qa-another-key", replaceExisting = false)
            }.isSuccess)
            assertEquals("qa-synthetic-key",
                RemoteAiConfigStore.savedKeyForEndpoint(context, endpoint, name = "QA usable provider"))
        } finally {
            prefs.edit().putString("named-providers", before).commit()
        }
    }

    @Test fun legacyDiaryProviderIsVisibleAndKeepsItsOwnKey() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("remote_ai_provider_diary", 0)
        val keys = listOf("endpoint", "model", "secret")
        val before = keys.associateWith { prefs.getString(it, null) }
        val activeBefore = RemoteAiConfigStore.storedIdentity(context)
        try {
            val endpoint = "https://diary.example.org/v1"
            RemoteAiConfigStore.save(context, endpoint, "qa-vision", "qa-diary-key", diary = true)
            assertEquals(RemoteAiPublicConfig(endpoint, "qa-vision"), RemoteAiConfigStore.catalog(context).diary)
            assertEquals("qa-diary-key", RemoteAiConfigStore.savedKeyForEndpoint(context, endpoint, diary = true))
            assertEquals(activeBefore, RemoteAiConfigStore.storedIdentity(context))
        } finally {
            prefs.edit().also { editor -> before.forEach { (key, old) -> editor.putString(key, old) } }.commit()
        }
    }

    @Test fun switchingServicesPreservesTheFormerActiveProvider() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("remote_ai_provider", 0)
        val keys = listOf("endpoint", "model", "secret", "named-providers")
        val before = keys.associateWith { prefs.getString(it, null) }
        try {
            prefs.edit().also { editor -> keys.forEach(editor::remove) }.commit()
            val oldEndpoint = "https://example.org/v1"
            RemoteAiConfigStore.save(context, oldEndpoint, "first-model", "qa-synthetic-old")
            RemoteAiConfigStore.save(context, "https://example.net/v1", "second-model", "qa-synthetic-new")
            val saved = RemoteAiConfigStore.namedProviders(context).single()
            assertEquals(oldEndpoint, saved.endpoint)
            assertEquals("first-model", saved.model)
            assertEquals("qa-synthetic-old", RemoteAiConfigStore.loadNamed(context, saved.name)?.apiKey)
            assertEquals("qa-synthetic-new", RemoteAiConfigStore.load(context)?.apiKey)
            RemoteAiConfigStore.save(context, "https://example.net/v1", "second-model", "qa-synthetic-third",
                preserveReplacedKey = true)
            val second = RemoteAiConfigStore.namedProviders(context).single { it.model == "second-model" }
            assertEquals("qa-synthetic-new", RemoteAiConfigStore.loadNamed(context, second.name)?.apiKey)
        } finally {
            prefs.edit().also { editor -> before.forEach { (key, old) -> editor.putString(key, old) } }.commit()
        }
    }
}
