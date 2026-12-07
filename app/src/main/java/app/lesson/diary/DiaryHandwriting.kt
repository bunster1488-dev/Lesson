package app.lesson.diary

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** Explicitly confirmed word substitutions shared by later scans on this device. */
internal object DiaryHandwriting {
    private val word = Regex("""[\p{L}\p{M}]{2,40}""")
    private const val LIMIT = 64

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "diary-handwriting.json"))

    @Synchronized
    fun load(context: Context): Map<String, String> {
        val text = try {
            file(context).readFully().decodeToString()
        } catch (_: FileNotFoundException) {
            return emptyMap()
        }
        val data = JSONObject(text)
        return data.keys().asSequence().associateWith(data::getString)
    }

    fun substitutions(before: String, after: String): Map<String, String> {
        val old = word.findAll(before).map { it.value }.toList()
        val new = word.findAll(after).map { it.value }.toList()
        if (old.size != new.size) return emptyMap()
        return old.zip(new).groupBy({ it.first }, { it.second }).mapNotNull { (original, replacements) ->
            val replacement = replacements.distinct().singleOrNull() ?: return@mapNotNull null
            val changed = original != replacement && DiaryLayout.filled(original) && DiaryLayout.filled(replacement)
            if (changed) original to replacement else null
        }.toMap()
    }

    fun apply(text: String, replacements: Map<String, String>): String = word.replace(text) {
        replacements[it.value] ?: it.value
    }

    private fun subjectAliasKey(text: String) = "subject:" + diarySubjectKey(text).trimEnd('.')

    fun applySubject(text: String, replacements: Map<String, String>): String =
        replacements[subjectAliasKey(text)] ?: apply(text, replacements)

    fun subjectSubstitution(before: String, after: String): Map<String, String> =
        if (DiaryLayout.filled(before) && DiaryLayout.filled(after) && diarySubjectKey(before) != diarySubjectKey(after)) {
            mapOf(subjectAliasKey(before) to after.trim())
        } else emptyMap()

    @Synchronized
    fun remember(context: Context, confirmed: Map<String, String>) {
        if (confirmed.isEmpty()) return
        val current = load(context).toMutableMap()
        confirmed.forEach { (old, new) ->
            current.remove(old)
            current[old] = new
        }
        val file = file(context)
        val stream = file.startWrite()
        try {
            stream.write(JSONObject(current.entries.takeLastEntries(LIMIT)).toString().encodeToByteArray())
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    @Synchronized
    fun clear(context: Context) = file(context).delete()

    private fun Set<Map.Entry<String, String>>.takeLastEntries(limit: Int) =
        toList().takeLast(limit).associate { it.key to it.value }
}
