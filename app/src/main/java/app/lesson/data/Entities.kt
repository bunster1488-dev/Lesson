package app.lesson.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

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

@Entity(tableName = "homework", foreignKeys = [ForeignKey(entity = SubjectEntity::class,
    parentColumns = ["id"], childColumns = ["subjectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("subjectId")])
data class HomeworkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subjectId: Long,
    val text: String,
    val dueEpochDay: Long,
    val completed: Boolean = false
) : java.io.Serializable {
    init {
        require(id >= 0 && subjectId > 0)
        require(text.isNotBlank() && text.length <= 20000)
        require(dueEpochDay in -719162L..2932896L)
    }
}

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
    val updatedAt: Long = System.currentTimeMillis()
) : java.io.Serializable {
    init {
        require(id >= 0 && title.isNotBlank() && title.length <= 500)
        require(text.length <= 200000 && updatedAt >= 0)
    }
}

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val uri: String,
    val mimeType: String = "application/pdf"
) : java.io.Serializable {
    init {
        require(id >= 0 && title.isNotBlank() && title.length <= 500)
        require(uri.startsWith("content://") && uri.length <= 8192)
        require(mimeType.length <= 200 && mimeType.isNotBlank())
    }
}
