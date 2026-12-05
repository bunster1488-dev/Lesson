package app.lesson.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Local-only resumable lesson AI transcript; deliberately omitted from user backup export. */
@Entity(tableName = "lesson_ai_sessions", indices = [Index("updatedAt")])
data class LessonAiSessionEntity(
    @PrimaryKey val sessionKey: String,
    val subjectId: Long,
    val updatedAt: Long,
    val payload: String
) {
    init {
        require(sessionKey.isNotBlank() && sessionKey.length <= 200)
        require(subjectId > 0 && updatedAt >= 0 && payload.length <= 200_000)
    }
}

@Entity(tableName = "subjects")
data class SubjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int = 0xFFE7E7E9.toInt()
) : java.io.Serializable {
    init { require(id >= 0); require(name.isNotBlank() && name.length <= 200) }
}

@Entity(tableName = "lessons", foreignKeys = [ForeignKey(entity = SubjectEntity::class,
    parentColumns = ["id"], childColumns = ["subjectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("subjectId")])
data class LessonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subjectId: Long,
    val dayOfWeek: Int,
    val startMinute: Int,
    val durationMinutes: Int = 45,
    val room: String = "",
    @ColumnInfo(defaultValue = "WEEKLY") val recurrence: LessonRecurrence = LessonRecurrence.WEEKLY,
    val teacher: String? = null
) : java.io.Serializable {
    init {
        require(id >= 0 && subjectId > 0)
        require(dayOfWeek in 1..7 && startMinute in 0..1439)
        require(durationMinutes in 1..1440 && startMinute + durationMinutes <= 1440)
        require(room.length <= 200)
        require(teacher == null || (teacher.isNotBlank() && teacher.length <= 200))
    }
}

@Entity(tableName = "lesson_day_closures")
data class LessonDayClosureEntity(@PrimaryKey val epochDay: Long) {
    init {
        require(epochDay in -719162L..2932896L)
    }
}

@Entity(tableName = "temporary_bell_overrides")
data class TemporaryBellOverrideEntity(
    @PrimaryKey val epochDay: Long,
    val lessonMinutes: Int,
    val breakMinutes: Int
) {
    init {
        require(epochDay in -719162L..2932896L)
        require(lessonMinutes in 1..180 && breakMinutes in 0..120)
    }
}

/** One class- and date-specific change to a recurring timetable. */
@Entity(
    tableName = "schedule_changes",
    indices = [Index(value = ["epochDay", "className", "lessonNumber"], unique = true)]
)
data class ScheduleChangeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val className: String,
    val lessonNumber: Int,
    val throughLessonNumber: Int = lessonNumber,
    val kind: String,
    val replacementSubject: String = "",
    val room: String = "",
    val teacher: String = "",
    val note: String = "",
    val sourceText: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    init {
        require(id >= 0 && epochDay in -719162L..2932896L)
        require(className.isNotBlank() && className.length <= 30)
        require(lessonNumber in 1..30 && throughLessonNumber in lessonNumber..30)
        require(kind in setOf("REPLACEMENT", "CANCELLED", "HOME", "ROOM_CHANGE"))
        require(replacementSubject.length <= 200 && room.length <= 100 && teacher.length <= 200)
        require(note.length <= 1000 && sourceText.length <= 12000 && createdAt >= 0)
    }
}

/** Stored only in homework.dueEpochDay when the task has no deadline. */
const val NO_HOMEWORK_DEADLINE = Long.MAX_VALUE
internal const val MIN_HOMEWORK_DUE_DAY = -719162L
internal const val MAX_HOMEWORK_DUE_DAY = 2932896L

@Entity(tableName = "homework", foreignKeys = [ForeignKey(entity = SubjectEntity::class,
    parentColumns = ["id"], childColumns = ["subjectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("subjectId")])
data class HomeworkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subjectId: Long,
    val text: String,
    val dueEpochDay: Long,
    val completed: Boolean = false,
    @ColumnInfo(defaultValue = "'HOMEWORK'") val kind: String = "HOMEWORK",
    @ColumnInfo(defaultValue = "1") val importance: Int = 1,
    @ColumnInfo(defaultValue = "'[]'") val stepsJson: String = "[]"
) : java.io.Serializable {
    init {
        require(id >= 0 && subjectId > 0)
        require(text.isNotBlank() && text.length <= 20000)
        require(dueEpochDay == NO_HOMEWORK_DEADLINE || dueEpochDay in MIN_HOMEWORK_DUE_DAY..MAX_HOMEWORK_DUE_DAY)
        require(kind in setOf("HOMEWORK", "EXAM"))
        require(importance in 1..3)
    }
}

val HomeworkEntity.hasDeadline: Boolean get() = dueEpochDay != NO_HOMEWORK_DEADLINE

@Entity(tableName = "grades", foreignKeys = [ForeignKey(entity = SubjectEntity::class,
    parentColumns = ["id"], childColumns = ["subjectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("subjectId")])
data class GradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subjectId: Long,
    val value: Double,
    val maxValue: Double = 10.0,
    val weight: Double = 1.0,
    val dateEpochDay: Long,
    val label: String = ""
) : java.io.Serializable {
    init {
        require(id >= 0 && subjectId > 0)
        require(value.isFinite() && maxValue.isFinite() && weight.isFinite())
        require(maxValue > 0 && value >= 0 && value <= maxValue && weight > 0 && weight <= 10000)
        require(dateEpochDay in -719162L..2932896L && label.length <= 500)
    }
}

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val text: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val imageUri: String? = null
) : java.io.Serializable {
    init {
        require(id >= 0 && title.isNotBlank() && title.length <= 500 && (imageUri == null || imageUri.length <= 4096))
        require(text.length <= 200000 && updatedAt >= 0)
    }
}

@Entity(
    tableName = "books",
    foreignKeys = [ForeignKey(
        entity = SubjectEntity::class, parentColumns = ["id"], childColumns = ["subjectId"],
        onDelete = ForeignKey.SET_NULL
    )],
    indices = [Index("subjectId")]
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val uri: String,
    val mimeType: String = "application/pdf",
    val subjectId: Long? = null
) : java.io.Serializable {
    init {
        require(id >= 0 && title.isNotBlank() && title.length <= 500)
        require(uri.startsWith("content://") && uri.length <= 8192)
        require(mimeType.length <= 200 && mimeType.isNotBlank())
        require(subjectId == null || subjectId > 0)
    }
}


enum class BookTextIndexStatus { READY, NO_TEXT, UNSUPPORTED, FAILED }

@Entity(
    tableName = "book_text_indexes",
    foreignKeys = [ForeignKey(
        entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class BookTextIndexEntity(
    @PrimaryKey val bookId: Long,
    val sourceUri: String,
    val sourceMimeType: String,
    val status: BookTextIndexStatus,
    val pageCount: Int,
    val truncated: Boolean = false
)

@Entity(
    tableName = "book_text_pages",
    primaryKeys = ["bookId", "pageNumber"],
    foreignKeys = [ForeignKey(
        entity = BookTextIndexEntity::class, parentColumns = ["bookId"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class BookTextPageEntity(
    val bookId: Long,
    val pageNumber: Int,
    val text: String,
    val normalizedText: String
)

data class BookTextPage(val pageNumber: Int, val text: String) {
    companion object {
        const val MAX_PAGE_CHARACTERS = 16_000
    }
}

data class BookTextMatch(val bookId: Long, val title: String, val pageNumber: Int, val text: String)

data class IndexedBookTextPage(val bookId: Long, val title: String, val pageNumber: Int, val text: String)
