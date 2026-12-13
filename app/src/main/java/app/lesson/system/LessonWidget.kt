package app.lesson.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.os.Bundle
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.widget.RemoteViews
import android.view.View
import app.lesson.data.LessonContextState
import app.lesson.data.LessonEntity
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
class LessonTimerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        LessonWidget.refresh(context)
    }
}

class LessonCustomWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = LessonWidget.refresh(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        LessonWidget.refresh(context)

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { LauncherWidgetStyle.delete(context, it) }
    }
}

class LessonWidgetWorker(context:Context,parameters:WorkerParameters):CoroutineWorker(context,parameters) {
    override suspend fun doWork():Result {
        val manager=AppWidgetManager.getInstance(applicationContext)
        val ids=manager.getAppWidgetIds(ComponentName(applicationContext,LessonWidget::class.java))
        val timerIds = manager.getAppWidgetIds(ComponentName(applicationContext, LessonTimerWidget::class.java))
        val customIds = manager.getAppWidgetIds(ComponentName(applicationContext, LessonCustomWidget::class.java))
        if (ids.isEmpty() && timerIds.isEmpty() && customIds.isEmpty()) return Result.success()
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
            val w = Words(if (prefs.language == "system") Locale.getDefault().language else prefs.language)
            val active = lessonState as? LessonContextState.Active
            val upcoming = lessonState as? LessonContextState.Upcoming
            val focus = active?.lesson ?: upcoming?.lesson
            fun name(lesson: LessonEntity) = effective.replacementSubjectsByLessonId[lesson.id]?.name
                ?: subjects[lesson.subjectId]?.name ?: w.subject
            val subject = when {
                today.toEpochDay() in prefs.awayDays -> w.t("Away today", "Сегодня вас нет в школе", "Azi nu ești la școală")
                focus != null -> name(focus)
                todayLessons.isEmpty() -> w.noClasses
                else -> w.t("Lessons finished", "Уроки закончились", "Lecțiile s-au încheiat")
            }
            val summary = launcherLessonSummary(todayLessons, lessonState)
            val remaining = summary.remaining
            val position = summary.position?.let { "$it/${todayLessons.size}" }.orEmpty()
            val remainingLabel = w.t("Lessons left: $remaining", "Осталось уроков: $remaining", "Lecții rămase: $remaining")
            val counters = listOf(position, remainingLabel).filter(String::isNotEmpty).joinToString(" · ")
            val following = summary.following
            fun upcomingLabel(limit: Int): String {
                if (following.isEmpty()) return ""
                val names = following.take(limit).joinToString(", ", transform = ::name)
                return w.t("Then: $names", "Дальше: $names", "Urmează: $names")
            }
            val isBreak = upcoming != null && todayLessons.any {
                it.startMinute + it.durationMinutes <= minute
            }
            val status = when {
                active != null -> w.t("In class", "Сейчас урок", "Lecție în curs")
                isBreak -> w.t("Break", "Перемена", "Pauză")
                upcoming != null -> w.t("Next lesson", "Следующий урок", "Lecția următoare")
                else -> "Lesson"
            }
            val countdownTitle = if (active != null) w.t("Until the end", "До конца урока", "Până la final")
                else if (upcoming != null) w.t("Until the start", "До начала урока", "Până la început")
                else w.t("Lesson timer", "Таймер урока", "Cronometru")
            val endMinute = when {
                active != null -> active.lesson.startMinute + active.lesson.durationMinutes
                upcoming != null -> upcoming.lesson.startMinute
                else -> null
            }
            val open = PendingIntent.getActivity(applicationContext, 4110, Intent(applicationContext, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            fun countdown(views: RemoteViews, format: String?) {
                if (endMinute == null) {
                    views.setChronometer(R.id.widget_time, SystemClock.elapsedRealtime(), null, false)
                    views.setTextViewText(R.id.widget_time, "—")
                } else {
                    val remaining = ((endMinute - minute) * 60 - now.second).coerceAtLeast(0)
                    views.setChronometerCountDown(R.id.widget_time, true)
                    views.setChronometer(R.id.widget_time, SystemClock.elapsedRealtime() + remaining * 1000L, format, true)
                }
            }
            val font = applicationContext.resources.getFont(R.font.lesson_fold_display)
            val widgetTypeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(font, 650, false)
                else Typeface.create(font, Typeface.BOLD)
            fun title(views: RemoteViews, id: Int, text: String, maxWidthDp: Int) {
                val density = applicationContext.resources.displayMetrics.density
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = widgetTypeface
                    color = 0xFFF2F2F4.toInt()
                    textSize = 20f * density
                }
                val rendered = TextUtils.ellipsize(text, paint, maxWidthDp * density, TextUtils.TruncateAt.END).toString()
                val height = kotlin.math.ceil(paint.descent() - paint.ascent()).toInt()
                val width = kotlin.math.ceil(paint.measureText(rendered)).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawText(rendered, 0f, -paint.ascent(), paint)
                views.setImageViewBitmap(id, bitmap)
                views.setContentDescription(id, text)
            }
            fun timetable(id: Int, style: LauncherWidgetStyle?, height: Int): RemoteViews {
                val views = RemoteViews(applicationContext.packageName, R.layout.widget_lesson)
                val date = today.format(DateTimeFormatter.ofPattern("d MMM", w.locale))
                val details = focus?.let {
                    fun time(value: Int) = String.format(Locale.ROOT, "%02d:%02d", value / 60, value % 60)
                    listOfNotNull("${time(it.startMinute)}–${time(it.startMinute + it.durationMinutes)}",
                        it.room.takeIf(String::isNotBlank), it.teacher?.takeIf(String::isNotBlank)).joinToString(" · ")
                }.orEmpty()
                val compact = style?.compact == true || height in 1..155
                val footer = if (style?.upcoming != false) upcomingLabel(if (compact) 1 else 3) else ""
                val showTime = endMinute != null && style?.timer != false
                views.setTextViewText(R.id.widget_header, style?.title?.ifBlank { null } ?: "$status · $date")
                title(views, R.id.widget_lesson, subject, 220)
                views.setTextViewText(R.id.widget_details, details)
                views.setViewVisibility(R.id.widget_details, if (details.isNotEmpty() && !compact) View.VISIBLE else View.GONE)
                views.setTextViewText(R.id.widget_count, counters)
                views.setViewVisibility(R.id.widget_count, if (style?.remaining != false) View.VISIBLE else View.GONE)
                views.setTextViewText(R.id.widget_next, footer)
                views.setViewVisibility(R.id.widget_next, if (footer.isEmpty()) View.GONE else View.VISIBLE)
                views.setViewVisibility(R.id.widget_time, if (showTime) View.VISIBLE else View.GONE)
                countdown(views, "$countdownTitle · %s")
                val control = if (style == null) LessonWidget.refreshIntent(applicationContext) else {
                    views.setImageViewResource(R.id.widget_refresh, R.drawable.ic_widget_settings)
                    views.renderLauncherBlocks(applicationContext, style, compact, details, counters,
                        upcomingLabel(style.subjectLimit), endMinute != null) { child ->
                        countdown(child, "$countdownTitle · %s")
                    }
                    PendingIntent.getActivity(applicationContext, id,
                        Intent(applicationContext, LauncherWidgetSettingsActivity::class.java)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                }
                views.setContentDescription(R.id.widget_refresh, if (style == null)
                    w.t("Refresh timetable", "Обновить расписание", "Reîmprospătează orarul")
                    else w.t("Configure widget", "Настроить виджет", "Configurează widgetul"))
                views.setOnClickPendingIntent(R.id.widget_refresh, control)
                views.setOnClickPendingIntent(R.id.widget_root, open)
                return views
            }
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, timetable(0, null, 0))
            for (id in customIds) {
                val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                manager.updateAppWidget(id, timetable(id, LauncherWidgetStyle.load(applicationContext, id), height))
            }
            if (timerIds.isNotEmpty()) {
                val views = RemoteViews(applicationContext.packageName, R.layout.widget_lesson_timer)
                title(views, R.id.widget_header, subject, 145)
                views.setTextViewText(R.id.widget_lesson, counters)
                views.setTextViewText(R.id.widget_next, upcomingLabel(2))
                views.setViewVisibility(R.id.widget_next, if (following.isEmpty()) View.GONE else View.VISIBLE)
                countdown(views, null)
                views.setOnClickPendingIntent(R.id.widget_root, open)
                manager.updateAppWidget(timerIds, views)
            }
            Result.success()
        } catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
        catch(_:Exception){if(runAttemptCount<3)Result.retry() else Result.failure()}
    }
}

internal fun RemoteViews.renderLauncherBlocks(
    context: Context,
    style: LauncherWidgetStyle,
    compact: Boolean,
    details: String,
    counters: String,
    upcoming: String,
    hasCountdown: Boolean,
    countdown: (RemoteViews) -> Unit,
) {
    val ink = Color.parseColor(style.accent.color)
    val unit = android.util.TypedValue.COMPLEX_UNIT_SP
    setTextColor(R.id.widget_header, ink)
    for (field in listOf(R.id.widget_details, R.id.widget_time, R.id.widget_count, R.id.widget_next)) {
        setViewVisibility(field, View.GONE)
    }
    setViewVisibility(R.id.widget_custom_blocks, View.VISIBLE)
    removeAllViews(R.id.widget_custom_blocks)
    for (block in style.order.filter(style::includes)) {
        val child = if (block == LauncherWidgetBlock.TIMER) {
            if (!hasCountdown) continue
            RemoteViews(context.packageName, R.layout.widget_timer_block).apply {
                setTextColor(R.id.widget_time, ink)
                setTextViewTextSize(R.id.widget_time, unit, if (style.largeText) 17f else 14f)
                countdown(this)
            }
        } else {
            val text = when (block) {
                LauncherWidgetBlock.DETAILS -> details
                LauncherWidgetBlock.COUNT -> counters
                LauncherWidgetBlock.UPCOMING -> upcoming
                LauncherWidgetBlock.TIMER -> ""
            }
            if (text.isEmpty()) continue
            val layout = if (compact) R.layout.widget_text_block_compact else R.layout.widget_text_block
            RemoteViews(context.packageName, layout).apply {
                setTextViewText(R.id.widget_block_text, text)
                setTextColor(R.id.widget_block_text, ink)
                setTextViewTextSize(R.id.widget_block_text, unit, if (style.largeText) 15f else 12f)
            }
        }
        addView(R.id.widget_custom_blocks, child)
    }
}

internal data class LauncherLessonSummary(val position: Int?, val remaining: Int, val following: List<LessonEntity>)

internal fun launcherLessonSummary(lessons: List<LessonEntity>, state: LessonContextState): LauncherLessonSummary {
    val focus = when (state) {
        is LessonContextState.Active -> state.lesson
        is LessonContextState.Upcoming -> state.lesson
        else -> return LauncherLessonSummary(null, 0, emptyList())
    }
    val index = lessons.indexOf(focus)
    val remaining = when (state) {
        is LessonContextState.Active -> state.laterLessons
        is LessonContextState.Upcoming -> state.laterLessons + 1
        else -> 0
    }
    return LauncherLessonSummary((index + 1).takeIf { it > 0 }, remaining,
        if (index >= 0) lessons.drop(index + 1) else emptyList())
}
