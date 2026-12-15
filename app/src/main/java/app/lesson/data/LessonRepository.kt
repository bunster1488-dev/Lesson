package app.lesson.data

import androidx.room.withTransaction
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import android.util.AtomicFile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Backups are versioned, bounded and parsed completely before any live data is changed. */
class LessonRepository(private val db:LessonDatabase, private val recoveryDirectory:File?=null) {
    private val recoveryFile get() = recoveryDirectory?.let{File(it,"lesson-before-restore.json")}
    fun hasRecoverySnapshot(): Boolean = recoveryFile?.let {
        it.isFile || File(it.path + ".bak").isFile || File(it.path + ".pending").isFile
    } == true
    private val dao = db.dao()
    private val cardsDao = db.lessCardsDao()
    /** Replaces a complete result. A deleted book or a changed source rejects late extraction. */
    suspend fun replaceBookTextIndex(
        book: BookEntity,
        status: BookTextIndexStatus,
        pages: List<BookTextPage> = emptyList(),
        truncated: Boolean = false
    ): Boolean {
        require(book.id > 0)
        require((status == BookTextIndexStatus.READY) == pages.isNotEmpty())
        require(pages.size <= MAX_INDEXED_PAGES)
        require(pages.all { it.pageNumber > 0 && it.text.isNotBlank() && it.text.length <= BookTextPage.MAX_PAGE_CHARACTERS })
        require(pages.sumOf { it.text.length } <= MAX_BOOK_INDEX_CHARACTERS)
        require(pages.map { it.pageNumber }.toSet().size == pages.size) { "Duplicate indexed pages" }
        val rows = withContext(Dispatchers.Default) {
            pages.map { BookTextPageEntity(book.id, it.pageNumber, it.text, normalizeSearchText(it.text)) }
        }
        return db.withTransaction {
            val current = dao.book(book.id)
            if (current == null || current.uri != book.uri || current.mimeType != book.mimeType) return@withTransaction false
            dao.clearBookTextIndex(book.id)
            dao.insertBookTextIndex(BookTextIndexEntity(book.id, book.uri, book.mimeType, status, rows.size, truncated))
            if (rows.isNotEmpty()) dao.insertBookTextPages(rows)
            true
        }
    }

    suspend fun searchBookText(
        query: String,
        bookId: Long? = null,
        subjectId: Long? = null,
        limit: Int = 20
    ): List<BookTextMatch> {
        val literal = query.trim()
        if (literal.isEmpty() || literal.length > MAX_INDEX_QUERY_CHARACTERS) return emptyList()
        return dao.findBookText(normalizeSearchText(literal), bookId, subjectId, limit.coerceIn(1, 50))
    }

    suspend fun bookTextPage(bookId: Long, pageNumber: Int): BookTextPage? =
        dao.bookTextPage(bookId, pageNumber)

    suspend fun exportJson():String=withContext(Dispatchers.IO) { db.withTransaction { encodeSnapshot() } }
    // Caller holds a Room transaction; avoid changing dispatchers/nesting export transactions here.
    private suspend fun encodeSnapshot(createdAt: Long = System.currentTimeMillis()): String {
        val lessons = dao.allLessons()
        val dayClosures = dao.allLessonDayClosures()
        val temporaryOverrides = dao.allTemporaryBellOverrides()
        val scheduleChanges = dao.allScheduleChanges()
        val scheduleHistory = dao.studySchedules(MIN_HOMEWORK_DUE_DAY, MAX_HOMEWORK_DUE_DAY)
        val decks = cardsDao.allDecks()
        val cards = cardsDao.allCards()
        val books = dao.allBooks()
        val version = when {
            cards.any { it.reviewCount > 0 } -> 8
            scheduleChanges.isNotEmpty() -> 7
            temporaryOverrides.isNotEmpty() -> 6
            books.any { it.subjectId != null } -> 5
            decks.isNotEmpty() -> 4
            dayClosures.isNotEmpty() -> 3
            lessons.any { it.recurrence != LessonRecurrence.WEEKLY || it.teacher != null } -> 2
            else -> 1
        }
        val snapshot = JSONObject().put("format", "lesson-backup").put("version", version).put("createdAt", createdAt)
            .put("subjects",array(dao.allSubjects()){s->JSONObject().put("id",s.id).put("name",s.name).put("color",s.color)})
            .put("lessons", array(lessons) { lesson ->
                JSONObject()
                    .put("id", lesson.id).put("subjectId", lesson.subjectId)
                    .put("day", lesson.dayOfWeek).put("start", lesson.startMinute)
                    .put("duration", lesson.durationMinutes).put("room", lesson.room)
                    .apply {
                        if (lesson.recurrence != LessonRecurrence.WEEKLY) put("recurrence", lesson.recurrence.name)
                        lesson.teacher?.let { put("teacher", it) }
                    }
            })
            .put("homework",array(dao.allHomework()){s->JSONObject().put("id",s.id).put("subjectId",s.subjectId).put("text",s.text).put("due",s.dueEpochDay).put("completed",s.completed).put("kind",s.kind).put("importance",s.importance).put("steps",JSONArray(s.stepsJson))})
            .put("grades",array(dao.allGrades()){s->JSONObject().put("id",s.id).put("subjectId",s.subjectId).put("value",s.value).put("max",s.maxValue).put("weight",s.weight).put("date",s.dateEpochDay).put("label",s.label)})
            .put("notes",array(dao.allNotes()){s->JSONObject().put("id",s.id).put("title",s.title).put("text",s.text).put("updatedAt",s.updatedAt).put("imageUri",s.imageUri ?: JSONObject.NULL)})
            .put("books", array(books) { book ->
                JSONObject().put("id", book.id).put("title", book.title)
                    .put("uri", book.uri).put("mimeType", book.mimeType)
                    .apply { book.subjectId?.let { put("subjectId", it) } }
            })
        if (dayClosures.isNotEmpty()) {
            snapshot.put("lessonDayClosures", array(dayClosures) { JSONObject().put("date", it.epochDay) })
        }
        if (temporaryOverrides.isNotEmpty()) {
            snapshot.put("temporaryBellOverrides", array(temporaryOverrides) { JSONObject().put("date", it.epochDay).put("lessonMinutes", it.lessonMinutes).put("breakMinutes", it.breakMinutes) })
        }
        if (scheduleChanges.isNotEmpty()) snapshot.put("scheduleChanges", array(scheduleChanges) { change ->
            JSONObject().put("id", change.id).put("date", change.epochDay).put("class", change.className)
                .put("lesson", change.lessonNumber).put("through", change.throughLessonNumber).put("kind", change.kind)
                .put("subject", change.replacementSubject).put("room", change.room).put("teacher", change.teacher)
                .put("note", change.note).put("sourceText", change.sourceText).put("createdAt", change.createdAt)
        })
        if (scheduleHistory.isNotEmpty()) snapshot.put("studyScheduleHistory", array(scheduleHistory) { day ->
            JSONObject().put("date", day.epochDay).put("schedule", JSONObject(day.schedule))
        })
        if (version >= 4) {
            snapshot.put("lessCardsDecks", array(decks) { deck ->
                JSONObject().put("id", deck.id).put("name", deck.name)
            }).put("lessCardsCards", array(cards) { card ->
                JSONObject().put("id", card.id).put("deckId", card.deckId)
                    .put("front", card.front).put("back", card.back)
                    .put("due", card.dueEpochDay).put("interval", card.intervalDays)
                    .put("reviews", card.reviewCount)
                    .put("stability", card.stability).put("difficulty", card.difficulty)
                    .put("lastReviewDay", card.lastReviewEpochDay).put("lapses", card.lapseCount)
            })
        }
        val encoded = snapshot.toString()
        require(encoded.toByteArray(Charsets.UTF_8).size <= MAX_BACKUP_BYTES) { "Backup exceeds 10 MiB" }
        return encoded
    }
    suspend fun importJson(text:String)=withContext(Dispatchers.IO) {
        restoreMutex.withLock { replaceWithSnapshot(parseBackup(text)) }
    }
    suspend fun restorePrevious()=withContext(Dispatchers.IO) {
        restoreMutex.withLock { replaceWithSnapshot(imported = null) }
    }

    /** A null import swaps the live school records with the last committed recovery generation. */
    private suspend fun replaceWithSnapshot(imported: BackupData?) {
        val file = recoveryFile
        if (file == null) {
            checkNotNull(imported) { "No recovery directory" }
            db.withTransaction { replaceSchoolRows(imported) }
            return
        }
        val staging = File(file.path + ".staging")
        val pending = File(file.path + ".pending")
        val importTarget = File(file.path + ".target")
        try {
            val publish = db.withTransaction {
                val current = encodeSnapshot()
                // Resolve a legacy interrupted AtomicFile write before replacing the base path.
                val legacy = File(file.path + ".bak")
                if (legacy.isFile) {
                    readRecoverySnapshot(file)
                    check(!legacy.isFile) { "Cannot recover interrupted snapshot" }
                }
                if (pending.isFile) {
                    // Compare both sides of the interrupted swap. If records were edited since
                    // the interruption, do not guess and destroy the other recovery generation.
                    val live = parseBackup(current)
                    if (readBackup(pending) == live) {
                        Files.delete(pending.toPath())
                    } else {
                        val committed = if (importTarget.isFile) {
                            readRecoverySnapshot(importTarget).contentEquals(schoolFingerprint())
                        } else readBackup(file) == live
                        check(committed) { "School data changed during interrupted recovery" }
                        moveRecovery(pending, file)
                    }
                }
                AtomicFile(importTarget).delete()
                val parsed = imported ?: readBackup(file)
                val preserve = file.isFile
                // Never overwrite the only undo target before the Room transaction succeeds.
                writeRecoverySnapshot(if (preserve) staging else file, current.toByteArray(Charsets.UTF_8))
                replaceSchoolRows(parsed)
                if (preserve) {
                    // Undo's target is the existing recovery file. For another import keep only
                    // a fingerprint of the resulting rows, not a third copy of school data.
                    if (imported != null) writeRecoverySnapshot(importTarget, schoolFingerprint())
                    moveRecovery(staging, pending)
                }
                preserve
            }
            if (publish) {
                try {
                    moveRecovery(pending, file)
                } catch (failure: IOException) {
                    // Room has committed. The verified pending file is now the recovery copy;
                    // do not report a failed import and prompt a destructive duplicate retry.
                    if (!pending.isFile) throw failure
                }
            }
        } finally {
            AtomicFile(staging).delete()
            if (!pending.isFile) AtomicFile(importTarget).delete()
        }
    }

    private suspend fun schoolFingerprint(): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(encodeSnapshot(createdAt = 0L).toByteArray(Charsets.UTF_8))

    private fun moveRecovery(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun readBackup(file: File) = parseBackup(readRecoverySnapshot(file).toString(Charsets.UTF_8))

    private fun writeRecoverySnapshot(file: File, snapshot: ByteArray) {
        val directory = file.parentFile ?: error("No recovery directory")
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create recovery directory" }
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            output.write(snapshot)
            // AtomicFile.finishWrite can log fsync/rename errors without throwing.
            output.fd.sync()
        } catch (error: Throwable) {
            runCatching { atomic.failWrite(output) }
            throw error
        }
        atomic.finishWrite(output)
        check(readRecoverySnapshot(file).contentEquals(snapshot)) { "Recovery snapshot was not committed" }
    }

    private suspend fun replaceSchoolRows(parsed: BackupData) {
        cardsDao.clearCards()
        cardsDao.clearDecks()
        dao.clearLessonDayClosures()
        dao.clearTemporaryBellOverrides()
        dao.clearScheduleChanges()
        dao.clearStudyScheduleHistory()
        dao.clearBooks()
        dao.clearLessons()
        dao.clearHomework()
        dao.clearGrades()
        dao.clearSubjects()
        dao.clearNotes()
        parsed.subjects.forEach { dao.upsertSubject(it) }
        parsed.lessons.forEach { dao.upsertLesson(it) }
        parsed.homework.forEach { dao.upsertHomework(it) }
        parsed.grades.forEach { dao.upsertGrade(it) }
        parsed.notes.forEach { dao.upsertNote(it) }
        parsed.books.forEach { dao.upsertBook(it) }
        parsed.lessonDayClosures.forEach { dao.closeLessonDay(it) }
        dao.upsertTemporaryBellOverrides(parsed.temporaryBellOverrides)
        dao.upsertScheduleChanges(parsed.scheduleChanges)
        dao.restoreStudySchedules(parsed.studyScheduleHistory)
        parsed.lessCardsDecks.forEach { cardsDao.upsertDeck(it) }
        parsed.lessCardsCards.forEach { cardsDao.upsertCard(it) }
    }
    private fun readRecoverySnapshot(file: File): ByteArray = AtomicFile(file).openRead().use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var count = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            count += read
            require(count <= MAX_BACKUP_BYTES) { "Recovery snapshot exceeds 10 MiB" }
            output.write(buffer, 0, read)
        }
        output.toByteArray()
    }
    companion object {
        // Publication follows Room commit, so different repository instances must not race it.
        private val restoreMutex = Mutex()
        const val MAX_BACKUP_BYTES = 10 * 1024 * 1024
        const val MAX_INDEXED_PAGES = 1_000
        const val MAX_BOOK_INDEX_CHARACTERS = 4_000_000
        private const val MAX_INDEX_QUERY_CHARACTERS = 256
        private const val BACKUP_VERSION = 8

        private fun normalizeSearchText(value: String): String =
            Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFC)
        private const val MAX_ROWS = 20000
        private const val MAX_ID = 9_007_199_254_740_991L
        private fun<T> array(items:List<T>,block:(T)->JSONObject)=JSONArray().apply {
            require(items.size <= MAX_ROWS) { "Too many records for backup" }
            items.forEach { put(block(it)) }
        }
        // org.json accepts numeric strings and truncates fractional values in getLong/getInt.
        // Backups must preserve IDs exactly; never coerce a malformed foreign key.
        private fun JSONObject.number(key: String): Number = get(key).also {
            require(it is Number) { "Expected numeric field: $key" }
        } as Number
        private fun JSONObject.exactLong(key: String): Long = BigDecimal(number(key).toString()).longValueExact()
        private fun JSONObject.exactInt(key: String): Int = BigDecimal(number(key).toString()).intValueExact()
        private fun JSONObject.decimal(key: String): Double = number(key).toDouble().also { require(it.isFinite()) }
        private fun JSONObject.string(key: String): String = get(key).also {
            require(it is String) { "Expected text field: $key" }
        } as String
        private fun JSONObject.boolean(key: String): Boolean = get(key).also {
            require(it is Boolean) { "Expected boolean field: $key" }
        } as Boolean
        internal fun checkJsonDepth(text: String) {
            var depth = 0
            var quoted = false
            var escaped = false
            var quote = '"'
            for (c in text) {
                if (quoted) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == quote) quoted = false
                } else when (c) {
                    // Android's JSON parser also permits single-quoted strings.
                    '"', '\'' -> { quoted = true; quote = c }
                    // Android skips comments. Quotes in them would confuse this depth check.
                    '/', '#' -> throw IllegalArgumentException("Comments are not supported in backups")
                    '{', '[' -> { depth++; require(depth <= 16) { "Backup nesting too deep" } }
                    '}', ']' -> { depth--; require(depth >= 0) { "Unbalanced backup" } }
                }
            }
            require(depth == 0 && !quoted) { "Unbalanced backup" }
        }
        fun parseBackup(text:String):BackupData {
            require(text.length <= MAX_BACKUP_BYTES && text.toByteArray(Charsets.UTF_8).size <= MAX_BACKUP_BYTES){"Backup exceeds 10 MiB"}
            checkJsonDepth(text)
            val root=JSONObject(text)
            val version = root.exactInt("version")
            require(root.string("format") == "lesson-backup" && version in 1..BACKUP_VERSION) { "Unsupported backup format" }
            fun<T> rows(key:String,block:(JSONObject)->T):List<T>{val a=root.getJSONArray(key);require(a.length()<=MAX_ROWS);return (0 until a.length()).map{block(a.getJSONObject(it))}}
            val subjects=rows("subjects"){SubjectEntity(it.exactLong("id"),it.string("name"),it.exactInt("color"))}
            val lessons = rows("lessons") { row ->
                LessonEntity(
                    id = row.exactLong("id"),
                    subjectId = row.exactLong("subjectId"),
                    dayOfWeek = row.exactInt("day"),
                    startMinute = row.exactInt("start"),
                    durationMinutes = row.exactInt("duration"),
                    room = row.string("room"),
                    recurrence = if (version == 1 || !row.has("recurrence")) LessonRecurrence.WEEKLY
                        else LessonRecurrence.valueOf(row.string("recurrence")),
                    teacher = if (version == 1 || row.isNull("teacher")) null
                        else row.string("teacher")
                )
            }
            val homework=rows("homework"){HomeworkEntity(it.exactLong("id"),it.exactLong("subjectId"),it.string("text"),it.exactLong("due"),it.boolean("completed"),if(it.has("kind"))it.string("kind") else "HOMEWORK",if(it.has("importance"))it.exactInt("importance") else 1,
                if (it.has("steps")) it.getJSONArray("steps").toString().also { value -> HomeworkSteps.decode(value) } else "[]")}
            val grades=rows("grades"){GradeEntity(it.exactLong("id"),it.exactLong("subjectId"),it.decimal("value"),it.decimal("max"),it.decimal("weight"),it.exactLong("date"),it.string("label"))}
            val notes=rows("notes"){NoteEntity(it.exactLong("id"),it.string("title"),it.string("text"),it.exactLong("updatedAt"),it.optString("imageUri").takeIf { uri -> uri.isNotBlank() && uri != "null" })}
            val books = rows("books") { row ->
                BookEntity(
                    id = row.exactLong("id"), title = row.string("title"),
                    uri = row.string("uri"), mimeType = row.string("mimeType"),
                    subjectId = if (version < 5 || row.isNull("subjectId")) null else row.exactLong("subjectId")
                )
            }
            val lessonDayClosures = if (version == 3 || version >= 4 && root.has("lessonDayClosures")) {
                rows("lessonDayClosures") { LessonDayClosureEntity(it.exactLong("date")) }
            } else emptyList()
            require(lessonDayClosures.distinctBy { it.epochDay }.size == lessonDayClosures.size) { "Duplicate lesson day closures" }
            val temporaryBellOverrides = if (version >= 6 && root.has("temporaryBellOverrides")) rows("temporaryBellOverrides") {
                TemporaryBellOverrideEntity(it.exactLong("date"), it.exactInt("lessonMinutes"), it.exactInt("breakMinutes"))
            } else emptyList()
            require(temporaryBellOverrides.distinctBy { it.epochDay }.size == temporaryBellOverrides.size) { "Duplicate temporary bell overrides" }
            val scheduleChanges = if (version >= 7 && root.has("scheduleChanges")) rows("scheduleChanges") { row ->
                ScheduleChangeEntity(
                    id = row.exactLong("id"), epochDay = row.exactLong("date"), className = row.string("class"),
                    lessonNumber = row.exactInt("lesson"), throughLessonNumber = row.exactInt("through"), kind = row.string("kind"),
                    replacementSubject = row.string("subject"), room = row.string("room"), teacher = row.string("teacher"),
                    note = row.string("note"), sourceText = row.string("sourceText"), createdAt = row.exactLong("createdAt")
                )
            } else emptyList()
            require(scheduleChanges.map { Triple(it.epochDay, it.className.lowercase(Locale.ROOT), it.lessonNumber) }.distinct().size == scheduleChanges.size) { "Duplicate schedule changes" }
            val scheduleHistory = if (root.has("studyScheduleHistory")) rows("studyScheduleHistory") { row ->
                StudyScheduleHistoryEntity(row.exactLong("date"), row.getJSONObject("schedule").toString())
                    .also { StudyScheduleHistory.read(it) }
            } else emptyList()
            require(scheduleHistory.distinctBy { it.epochDay }.size == scheduleHistory.size) { "Duplicate schedule history dates" }
            fun unique(ids:List<Long>){require(ids.all{it in 1..MAX_ID}&&ids.size==ids.toSet().size){"Invalid or duplicate IDs"}}
            unique(subjects.map{it.id});unique(lessons.map{it.id});unique(homework.map{it.id});unique(grades.map{it.id});unique(notes.map{it.id});unique(books.map{it.id})
            val decks = if (version >= 4) rows("lessCardsDecks") { row ->
                LessCardsDeckEntity(row.exactLong("id"), row.string("name"))
            } else emptyList()
            val cards = if (version >= 4) rows("lessCardsCards") { row ->
                LessCardsCardEntity(
                    id = row.exactLong("id"), deckId = row.exactLong("deckId"),
                    front = row.string("front"), back = row.string("back"),
                    dueEpochDay = row.exactLong("due"), intervalDays = row.exactInt("interval"),
                    reviewCount = row.exactLong("reviews"),
                    stability = if (version >= 8) row.decimal("stability") else 0.0,
                    difficulty = if (version >= 8) row.decimal("difficulty") else 0.0,
                    lastReviewEpochDay = if (version >= 8) row.exactLong("lastReviewDay") else 0L,
                    lapseCount = if (version >= 8) row.exactLong("lapses") else 0L
                )
            } else emptyList()
            unique(decks.map { it.id })
            unique(cards.map { it.id })
            val deckIds = decks.map { it.id }.toSet()
            require(cards.all { it.deckId in deckIds }) { "Broken LessCards deck references" }
            val ids = subjects.map { it.id }.toSet()
            require((lessons.map { it.subjectId } + homework.map { it.subjectId } +
                grades.map { it.subjectId } + books.mapNotNull { it.subjectId }).all { it in ids }) {
                "Broken subject references"
            }
            return BackupData(subjects, lessons, homework, grades, notes, books, lessonDayClosures, decks, cards,
                temporaryBellOverrides, scheduleChanges, scheduleHistory)
        }
    }
}
data class BackupData(
    val subjects: List<SubjectEntity>,
    val lessons: List<LessonEntity>,
    val homework: List<HomeworkEntity>,
    val grades: List<GradeEntity>,
    val notes: List<NoteEntity>,
    val books: List<BookEntity>,
    val lessonDayClosures: List<LessonDayClosureEntity> = emptyList(),
    val lessCardsDecks: List<LessCardsDeckEntity> = emptyList(),
    val lessCardsCards: List<LessCardsCardEntity> = emptyList(),
    val temporaryBellOverrides: List<TemporaryBellOverrideEntity> = emptyList(),
    val scheduleChanges: List<ScheduleChangeEntity> = emptyList(),
    val studyScheduleHistory: List<StudyScheduleHistoryEntity> = emptyList(),
)

object LessonMath {
    fun weightedPercentage(grades:List<GradeEntity>):Double?=if(grades.isEmpty())null else grades.sumOf{it.value/it.maxValue*it.weight}/grades.sumOf{it.weight}*100.0
    fun activeLesson(lessons:List<LessonEntity>,day:Int,minute:Int)=lessons.filter{it.dayOfWeek==day&&minute>=it.startMinute&&minute<it.startMinute+it.durationMinutes}.minByOrNull{it.startMinute}
    fun nextLesson(lessons:List<LessonEntity>,day:Int,minute:Int)=lessons.filter{it.dayOfWeek==day&&it.startMinute>minute}.minByOrNull{it.startMinute}
}
