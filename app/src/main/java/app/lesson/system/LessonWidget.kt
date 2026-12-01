package app.lesson.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.work.*
import app.lesson.MainActivity
import app.lesson.R
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonTimetable
import app.lesson.data.ScheduleChangeResolver
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class LessonWidget:AppWidgetProvider() {
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray) { refresh(context) }
    override fun onReceive(context:Context,intent:Intent) {
        super.onReceive(context,intent)
        if(intent.action==ACTION_REFRESH)refresh(context)
    }
    companion object {
        private const val ACTION_REFRESH="app.lesson.widget.REFRESH"
        fun refresh(context:Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("lesson-widget-update",ExistingWorkPolicy.REPLACE,OneTimeWorkRequestBuilder<LessonWidgetWorker>().build())
        }
        internal fun refreshIntent(context:Context)=PendingIntent.getBroadcast(context,4109,Intent(context,LessonWidget::class.java).setAction(ACTION_REFRESH),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
class LessonWidgetWorker(context:Context,parameters:WorkerParameters):CoroutineWorker(context,parameters) {
    override suspend fun doWork():Result {
        val manager=AppWidgetManager.getInstance(applicationContext)
        val ids=manager.getAppWidgetIds(ComponentName(applicationContext,LessonWidget::class.java))
        if(ids.isEmpty())return Result.success()
        return try {
            val dao=LessonDatabase.get(applicationContext).dao()
            val subjects=dao.allSubjects().associateBy{it.id}
            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            val minute = now.hour * 60 + now.minute
            val prefs=PreferencesStore(applicationContext).flow.first()
            val dayClosed = dao.isLessonDayClosed(today.toEpochDay()) || today.toEpochDay() in prefs.awayDays
            val temporaryOverride = dao.allTemporaryBellOverrides().firstOrNull { it.epochDay == today.toEpochDay() }
            val baseLessons = LessonTimetable.lessonsOn(dao.allLessons(), today, dayClosed, temporaryOverride)
            val effective = ScheduleChangeResolver.effective(
                baseLessons, subjects.values.toList(), today, prefs.schoolClass, dao.allScheduleChanges()
            )
            val todayLessons = effective.lessons
            val lessonState = LessonTimetable.contextState(todayLessons, minute)
            val next = when (lessonState) {
                is app.lesson.data.LessonContextState.Active -> lessonState.lesson
                is app.lesson.data.LessonContextState.Upcoming -> lessonState.lesson
                else -> null
            }
            val count=dao.dueHomeworkCount(today.toEpochDay()+1)
            val w=Words(if(prefs.language=="system")Locale.getDefault().language else prefs.language)
            val views=RemoteViews(applicationContext.packageName,R.layout.widget_lesson)
            val dateLabel = today.format(DateTimeFormatter.ofPattern("d MMM", w.locale))
            views.setTextViewText(R.id.widget_header, "Lesson · $dateLabel · ${w.lessonRecurrence(LessonTimetable.alternatingWeek(today))}")
            val lessonLabel = when {
                today.toEpochDay() in prefs.awayDays -> w.t("Away today", "Сегодня вас нет в школе", "Azi nu ești la școală")
                dayClosed -> w.noClasses
                else -> next?.let { effective.replacementSubjectsByLessonId[it.id]?.name ?: subjects[it.subjectId]?.name }
                ?: w.t("No more lessons today", "Уроков на сегодня больше нет", "Nicio lecție rămasă astăzi")
            }
            views.setTextViewText(R.id.widget_lesson, lessonLabel)
            val details = next?.let {
                val endMinute = it.startMinute + it.durationMinutes
                val timeRange = String.format(
                    Locale.ROOT, "%02d:%02d — %02d:%02d",
                    it.startMinute / 60, it.startMinute % 60, endMinute / 60, endMinute % 60
                )
                when (lessonState) {
                    is app.lesson.data.LessonContextState.Active -> {
                        val remaining = ((it.startMinute + it.durationMinutes - minute) * 60 - now.second).coerceAtLeast(0)
                        val ends = w.t("Ends in", "До конца", "Se termină în")
                        views.setChronometer(
                            R.id.widget_time,
                            SystemClock.elapsedRealtime() + remaining * 1_000L,
                            "$ends · %s",
                            true
                        )
                        views.setChronometerCountDown(R.id.widget_time, true)
                        listOfNotNull(timeRange, it.teacher?.takeIf { value -> value.isNotBlank() }, it.room.takeIf { value -> value.isNotBlank() }).joinToString(" · ")
                    }
                    is app.lesson.data.LessonContextState.Upcoming -> {
                        val remaining = (lessonState.minutesUntilStart * 60 - now.second).coerceAtLeast(0)
                        val prefix = if (todayLessons.any { it.startMinute + it.durationMinutes <= next.startMinute }) w.t("Break", "Перемена", "Pauză") else w.t("Starts in", "Начало через", "Începe în")
                        views.setChronometer(R.id.widget_time, SystemClock.elapsedRealtime() + remaining * 1_000L, "$prefix · %s", true)
                        views.setChronometerCountDown(R.id.widget_time, true)
                        listOfNotNull(timeRange, it.teacher, it.room.takeIf { value -> value.isNotBlank() }).joinToString(" · ")
                    }
                    else -> listOfNotNull(timeRange, it.teacher, it.room.takeIf { value -> value.isNotBlank() }).joinToString(" · ")
                }
            }
            if (lessonState !is app.lesson.data.LessonContextState.Active && lessonState !is app.lesson.data.LessonContextState.Upcoming) {
                views.setTextViewText(R.id.widget_time, if (dayClosed) "" else details ?: w.t(
                "Open Lesson to plan your day", "Откройте Lesson и спланируйте день", "Deschide Lesson și planifică ziua"
                ))
            }
            views.setTextViewText(R.id.widget_tasks,w.t("$count assignments due by tomorrow","Заданий к завтра: $count","$count teme până mâine"))
            views.setTextViewText(R.id.widget_updated,w.t("Updated ","Обновлено ","Actualizat ")+now.format(DateTimeFormatter.ofPattern("HH:mm")))
            views.setContentDescription(R.id.widget_refresh,w.t("Refresh timetable","Обновить расписание","Reîmprospătează orarul"))
            views.setOnClickPendingIntent(R.id.widget_refresh,LessonWidget.refreshIntent(applicationContext))
            views.setOnClickPendingIntent(R.id.widget_root,PendingIntent.getActivity(applicationContext,4110,Intent(applicationContext,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(ids,views)
            Result.success()
        } catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
        catch(_:Exception){if(runAttemptCount<3)Result.retry() else Result.failure()}
    }
}
