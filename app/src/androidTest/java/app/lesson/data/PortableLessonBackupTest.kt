package app.lesson.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import javax.crypto.AEADBadTagException

@RunWith(AndroidJUnit4::class)
class PortableLessonBackupTest {
    @Test fun legacyBackupStillParses() {
        val json = legacySchool()
        assertFalse(PortableLessonBackup.isEncrypted(json))
        assertEquals(emptyList<SubjectEntity>(), LessonRepository.parseBackup(json).subjects)
    }

    @Test fun protectedBackupAuthenticatesAndRestoresProfileChatAndKey() {
        val secret = "sample-test-api-key"
        val turns = JSONArray().put(JSONObject().put("id", "turn")
            .put("question", "First question").put("answer", "First answer"))
        val providers = JSONArray().put(JSONObject().put("slot", "named").put("name", "Test")
            .put("endpoint", "https://example.com/v1").put("model", "test").put("key", secret))
        val payload = JSONObject().put("school", legacySchool())
            .put("settings", JSONObject().put("student-name", "Анна").put("school-class", "9Б"))
            .put("chats", JSONArray().put(JSONObject().put("id", "chat").put("turns", turns)))
            .put("studySessions", JSONArray()).put("providers", providers).put("remoteEnabled", false)
        val archive = PortableLessonBackup.seal(payload.toString(), "test password")
        assertFalse(archive.contains(secret))
        assertFalse(archive.contains("First question"))
        assertThrows(AEADBadTagException::class.java) { PortableLessonBackup.open(archive, "wrong password") }
        val restored = PortableLessonBackup.open(archive, "test password")
        assertEquals("Анна", restored.settings.getString("student-name"))
        assertEquals("9Б", restored.settings.getString("school-class"))
        assertEquals(secret, restored.providers.single().config.apiKey)
        assertEquals("First answer", restored.chats.getJSONObject(0).getJSONArray("turns")
            .getJSONObject(0).getString("answer"))
        assertEquals(emptyList<SubjectEntity>(), LessonRepository.parseBackup(restored.school).subjects)
    }

    private fun legacySchool() = JSONObject().put("format", "lesson-backup").put("version", 1).apply {
        listOf("subjects", "lessons", "homework", "grades", "notes", "books")
            .forEach { put(it, JSONArray()) }
    }.toString()
}
