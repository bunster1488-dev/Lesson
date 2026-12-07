package app.lesson.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import app.lesson.data.*
import app.lesson.system.LessonWidget
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException

class UndoAction(val id:Long,val restore:suspend()->Unit)
class LessonViewModel(application:Application):AndroidViewModel(application) {
    val database = LessonDatabase.get(application)
    val dao = database.dao()
    val repository = LessonRepository(database,application.noBackupFilesDir)
    val errors=MutableSharedFlow<Unit>(extraBufferCapacity=4)
    private val prefs = PreferencesStore(application)
    init {
        viewModelScope.launch(Dispatchers.IO) {
            // A new install starts with an empty timetable. Users may import or add one
            // through the normal schedule editor when they are ready.
        }
    }
    private fun <T> safe(flow:Flow<T>)=flow.catch{error->if(error is CancellationException)throw error;errors.tryEmit(Unit)}
    // The initial null prevents a screen composed with default colors and language on a cold start.
    val preferences = prefs.flow.catch { error ->
        if (error is CancellationException) throw error
        errors.tryEmit(Unit)
        emit(Preferences())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val subjects = safe(dao.observeSubjects()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val lessons = safe(dao.observeLessons()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val closedLessonDays = safe(dao.observeClosedLessonDays()).map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    val temporaryBellOverrides = safe(dao.observeTemporaryBellOverrides())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val scheduleChanges = safe(dao.observeScheduleChanges())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val homework = safe(dao.observeHomework()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val grades = safe(dao.observeGrades()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val notes = safe(dao.observeNotes()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val books = safe(dao.observeBooks()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val calculatorHistory = safe(prefs.calculatorHistory)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setLessonDayClosed(epochDay: Long, closed: Boolean) {
        viewModelScope.launch {
            try {
                if (closed) dao.closeLessonDay(LessonDayClosureEntity(epochDay))
                else dao.reopenLessonDay(epochDay)
                LessonWidget.refresh(getApplication())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errors.emit(Unit)
            }
        }
    }

    suspend fun swapLessonSlots(first: LessonEntity, second: LessonEntity) = database.withTransaction {
        val current = dao.allLessons().associateBy { it.id }
        check(current[first.id] == first && current[second.id] == second)
        require(first.dayOfWeek == second.dayOfWeek && first.recurrence == second.recurrence)
        dao.upsertLesson(first.copy(startMinute = second.startMinute, durationMinutes = second.durationMinutes))
        dao.upsertLesson(second.copy(startMinute = first.startMinute, durationMinutes = first.durationMinutes))
    }

    fun updateHolidayDays(
        add: LongRange?,
        release: Set<Long>,
        onSaved: (Set<Long>) -> Unit,
        onFinished: () -> Unit,
    ) {
        viewModelScope.launch {
            try {
                val acquired = database.withTransaction {
                    val newDays = mutableSetOf<Long>()
                    for (day in release) dao.reopenLessonDay(day)
                    if (add != null) for (day in add) if (!dao.isLessonDayClosed(day)) {
                        dao.closeLessonDay(LessonDayClosureEntity(day))
                        newDays += day
                    }
                    newDays
                }
                onSaved(acquired)
                LessonWidget.refresh(getApplication())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errors.emit(Unit)
            } finally {
                onFinished()
            }
        }
    }

    fun saveCalculation(entry: String) {
        viewModelScope.launch {
            try {
                prefs.saveCalculation(entry)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errors.emit(Unit)
            }
        }
    }

    val undo=MutableStateFlow<UndoAction?>(null)
    fun saveProfile(name: String, schoolClass: String) {
        viewModelScope.launch {
            try {
                prefs.saveProfile(name, schoolClass)
                LessonWidget.refresh(getApplication())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errors.emit(Unit)
            }
        }
    }

    fun saveAssignmentView(view: String) = viewModelScope.launch {
        try {
            prefs.saveAssignmentView(view)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            errors.emit(Unit)
        }
    }

    fun preferences(p:Preferences) = viewModelScope.launch {try{
        val previous = prefs.flow.first()
        prefs.save(p)
        if (previous.schoolClass != p.schoolClass || previous.awayDays != p.awayDays) LessonWidget.refresh(getApplication())
    }catch(e:Exception){if(e is CancellationException)throw e;errors.emit(Unit)}}
    fun setTemporaryBellOverrideRange(startEpochDay: Long, dayCount: Int, lessonMinutes: Int, breakMinutes: Int) = viewModelScope.launch {
        try {
            require(dayCount in listOf(1, 7, 14))
            val values = (0 until dayCount).map { offset -> TemporaryBellOverrideEntity(startEpochDay + offset, lessonMinutes, breakMinutes) }
            dao.upsertTemporaryBellOverrides(values)
            LessonWidget.refresh(getApplication())
        } catch (e: Exception) { if (e is CancellationException) throw e; errors.emit(Unit) }
    }
    fun clearTemporaryBellOverride(epochDay: Long) = viewModelScope.launch {
        try { dao.deleteTemporaryBellOverride(epochDay); LessonWidget.refresh(getApplication()) }
        catch (e: Exception) { if (e is CancellationException) throw e; errors.emit(Unit) }
    }
    fun saveScheduleChange(change: ScheduleChangeEntity) = viewModelScope.launch {
        try { dao.upsertScheduleChange(change); LessonWidget.refresh(getApplication()) }
        catch (e: Exception) { if (e is CancellationException) throw e; errors.emit(Unit) }
    }
    fun deleteScheduleChange(id: Long) = viewModelScope.launch {
        try { dao.deleteScheduleChange(id); LessonWidget.refresh(getApplication()) }
        catch (e: Exception) { if (e is CancellationException) throw e; errors.emit(Unit) }
    }
    fun remove(entity:Any)=viewModelScope.launch {
        try {
            var linkedBooks = emptyList<Long>()
            val linked=if(entity is SubjectEntity)database.withTransaction {
                linkedBooks = dao.allBooks().filter { it.subjectId == entity.id }.map { it.id }
                Triple(dao.allLessons().filter{it.subjectId==entity.id},dao.allHomework().filter{it.subjectId==entity.id},dao.allGrades().filter{it.subjectId==entity.id}).also{dao.deleteSubject(entity)}
            }else null
            when(entity){is LessonEntity->dao.deleteLesson(entity);is HomeworkEntity->dao.deleteHomework(entity);is GradeEntity->dao.deleteGrade(entity);is NoteEntity->dao.deleteNote(entity);is BookEntity->dao.deleteBook(entity)}
            undo.value=UndoAction(System.nanoTime()){
                when(entity){
                    is SubjectEntity->database.withTransaction{dao.upsertSubject(entity);linked?.first?.forEach{dao.upsertLesson(it)};linked?.second?.forEach{dao.upsertHomework(it)};linked?.third?.forEach{dao.upsertGrade(it)}; linkedBooks.forEach { id -> if (dao.allBooks().any { it.id == id && it.subjectId == null }) dao.setBookSubject(id, entity.id) }}
                    is LessonEntity->dao.upsertLesson(entity);is HomeworkEntity->dao.upsertHomework(entity);is GradeEntity->dao.upsertGrade(entity);is NoteEntity->dao.upsertNote(entity);is BookEntity->dao.upsertBook(entity)
                }
            }
            if (entity is SubjectEntity || entity is LessonEntity) LessonWidget.refresh(getApplication())
        }catch(e:Exception){if(e is CancellationException)throw e;errors.emit(Unit)}
    }
    fun dismissUndo(action:UndoAction){if(undo.value?.id==action.id)undo.value=null}
    fun restore(action:UndoAction)=viewModelScope.launch {try{action.restore();dismissUndo(action);LessonWidget.refresh(getApplication())}catch(e:Exception){if(e is CancellationException)throw e;errors.emit(Unit)}}
}
