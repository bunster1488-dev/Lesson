package app.lesson.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercises malicious input at the public parser boundary, before a transaction may delete rows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class BackupSecurityTest {
    private fun empty() = JSONObject().put("format", "lesson-backup").put("version", 1).apply {
        listOf("subjects", "lessons", "homework", "grades", "notes", "books").forEach { put(it, JSONArray()) }
    }
    private fun subject(id: Any = 1L, name: Any = "Mathematics") = JSONObject().put("id", id).put("name", name).put("color", -4395633)
    private fun rejects(value: String) {
        try { LessonRepository.parseBackup(value); fail("Malformed backup accepted") }
        catch (expected: Exception) { /* No database has been touched. */ }
    }
    @Test fun emptyVersionedBackupIsValid() {
        assertTrue(LessonRepository.parseBackup(empty().toString()).subjects.isEmpty())
    }
    @Test fun temporaryBellOverrideRequiresValidDurationsAndUniqueDates() {
        val root = empty().put("version", 6).put("lessCardsDecks", JSONArray()).put("lessCardsCards", JSONArray())
            .put("temporaryBellOverrides", JSONArray().put(JSONObject().put("date", 20787).put("lessonMinutes", 30).put("breakMinutes", 5)))
        assertEquals(TemporaryBellOverrideEntity(20787, 30, 5), LessonRepository.parseBackup(root.toString()).temporaryBellOverrides.single())
        root.put("temporaryBellOverrides", JSONArray()
            .put(JSONObject().put("date", 20787).put("lessonMinutes", 30).put("breakMinutes", 5))
            .put(JSONObject().put("date", 20787).put("lessonMinutes", 35).put("breakMinutes", 5)))
        rejects(root.toString())
    }
    @Test fun validUnicodeAndQuotedBracketsSurvive() {
        val title = "Învățământ [\"формула\"] \\ {text}"
        val root = empty().put("subjects", JSONArray().put(subject(name = title)))
        assertEquals(title, LessonRepository.parseBackup(root.toString()).subjects.single().name)
    }
    @Test fun numericStringsCannotBecomeIds() {
        rejects(empty().put("subjects", JSONArray().put(subject("1"))).toString())
    }
    @Test fun fractionalIdsCannotBeTruncated() {
        rejects(empty().put("subjects", JSONArray().put(subject(1.5))).toString())
    }
    @Test fun numericNamesCannotBeCoercedIntoText() {
        rejects(empty().put("subjects", JSONArray().put(subject(name = 123))).toString())
    }
    @Test fun overflowingIdsAreRejected() {
        rejects(empty().put("subjects", JSONArray().put(subject(Long.MAX_VALUE))).toString())
    }
    @Test fun duplicateIdsAreRejected() {
        rejects(empty().put("subjects", JSONArray().put(subject()).put(subject())).toString())
    }
    @Test fun orphanHomeworkIsRejected() {
        val task = JSONObject().put("id", 1).put("subjectId", 2).put("text", "Read")
            .put("due", 0).put("completed", false)
        rejects(empty().put("homework", JSONArray().put(task)).toString())
    }
    @Test fun stringBooleanIsRejected() {
        val task = JSONObject().put("id", 1).put("subjectId", 1).put("text", "Read")
            .put("due", 0).put("completed", "false")
        rejects(empty().put("subjects", JSONArray().put(subject())).put("homework", JSONArray().put(task)).toString())
    }
    @Test fun deeplyNestedUnknownFieldIsRejectedBeforeJsonRecursion() {
        val raw = empty().toString().dropLast(1) + ",\"nested\":" + "[".repeat(10000) + "0" + "]".repeat(10000) + "}"
        rejects(raw)
    }
    @Test fun archiveDetectionAndDecryptionEnforceTheSameNestingLimit() {
        val nested = (1..16).fold("0") { value, _ -> "[$value]" }
        val envelope = """{"format":"lesson-encrypted-backup","extra":$nested}"""
        assertThrows(IllegalArgumentException::class.java) { PortableLessonBackup.isEncrypted(envelope) }
        assertThrows(IllegalArgumentException::class.java) { PortableLessonBackup.open(envelope, "test passphrase") }

        val payload = """{"extra":$nested}"""
        val encrypted = PortableLessonBackup.seal(payload, "test passphrase")
        assertTrue(PortableLessonBackup.isEncrypted(encrypted))
        val failure = assertThrows(IllegalArgumentException::class.java) {
            PortableLessonBackup.open(encrypted, "test passphrase")
        }
        assertEquals("Backup nesting too deep", failure.message)
    }

    @Test fun backupStructureDoesNotAcceptJsonComments() {
        val raw = "{/* exported backups contain standard JSON */" + empty().toString().drop(1)
        assertThrows(IllegalArgumentException::class.java) { LessonRepository.parseBackup(raw) }
        assertThrows(IllegalArgumentException::class.java) { PortableLessonBackup.isEncrypted(raw) }
    }

    @Test fun protectedArchiveRejectsCorruptSettingsDuringPreview() {
        val payload = JSONObject().put("school", empty().toString())
            .put("settings", JSONObject().put("grade-scale", "10"))
        val archive = PortableLessonBackup.seal(payload.toString(), "test passphrase")

        val failure = assertThrows(IllegalArgumentException::class.java) {
            PortableLessonBackup.open(archive, "test passphrase")
        }
        assertEquals("Invalid backup setting type: grade-scale", failure.message)
    }
    @Test fun v3RejectsMissingDuplicateAndInvalidClosureDates() {
        fun closure(date: Any) = JSONObject().put("date", date)
        val v3 = empty().put("version", 3)
        rejects(v3.toString())
        for (closures in listOf(
            JSONArray().put(closure(20_000)).put(closure(20_000)),
            JSONArray().put(closure("20000")),
            JSONArray().put(closure(20_000.5)),
            JSONArray().put(closure(2_932_897))
        )) {
            rejects(v3.put("lessonDayClosures", closures).toString())
        }
    }

    @Test fun futureFormatCannotReplaceData() {
        rejects(empty().put("version", 6).toString())
    }
    @Test fun oversizedInputRejectedBeforeParsing() {
        rejects("x".repeat(LessonRepository.MAX_BACKUP_BYTES + 1))
    }
}
