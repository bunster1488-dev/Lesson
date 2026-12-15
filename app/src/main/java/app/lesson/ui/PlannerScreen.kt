@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.lesson.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.core.content.ContextCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import app.lesson.data.*
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

internal fun plannerMarkerColor(argb: Int?, background: Color): Color {
    val original = argb?.let { Color(it).copy(alpha = 1f) } ?: SubjectColors.first()
    return accentAgainst(original, background, 3f)
}

@Composable
private fun plannerMarker(argb: Int?): Color {
    val background = MaterialTheme.colorScheme.background
    return remember(argb, background) { plannerMarkerColor(argb, background) }
}

internal object PlannerAssignmentProjection {
    data class Preview(val rows: List<HomeworkEntity>, val total: Int)

    private val todayOrder = compareBy<HomeworkEntity> { it.dueEpochDay }.thenByDescending { it.importance }

    fun today(homework: List<HomeworkEntity>, today: Long, filter: Int, widgetSize: Int): Preview {
        val limit = when (HomeWidgetSize.sanitize(widgetSize)) {
            HomeWidgetSize.COMPACT -> 1
            HomeWidgetSize.STANDARD -> 3
            else -> Int.MAX_VALUE
        }
        val rows = ArrayList<HomeworkEntity>()
        var total = 0
        for (task in homework) {
            val matches = when (filter) {
                1 -> task.completed
                2 -> true
                3 -> !task.completed && task.dueEpochDay == today + 1
                4 -> !task.completed && task.dueEpochDay < today
                5 -> !task.completed && task.kind == "EXAM" && task.dueEpochDay in today..today + 6
                else -> !task.completed
            }
            if (!matches) continue
            total++
            if (filter != 0 || limit == Int.MAX_VALUE) {
                if (rows.size < limit) rows.add(task)
                continue
            }
            // Only To do is sorted. Keep its first one or three rows, stable on equal keys.
            var at = rows.size
            while (at > 0 && todayOrder.compare(task, rows[at - 1]) < 0) at--
            if (at < limit) {
                if (rows.size == limit) rows.removeAt(rows.lastIndex)
                rows.add(at, task)
            }
        }
        if (filter == 0 && limit == Int.MAX_VALUE) rows.sortWith(todayOrder)
        return Preview(rows, total)
    }

    fun counts(homework: List<HomeworkEntity>, today: Long): Map<AssignmentList, Int> {
        val lists = AssignmentList.entries
        val counts = IntArray(lists.size)
        for (task in homework) {
            if (task.completed) continue
            for (index in lists.indices) if (lists[index].includes(task, today)) counts[index]++
        }
        return lists.associateWith { counts[it.ordinal] }
    }

    fun groups(
        homework: List<HomeworkEntity>, subjectMap: Map<Long, SubjectEntity>, smartList: AssignmentList,
        assignmentSort: AssignmentSort, groupSubjects: Boolean, search: String, taskKind: String,
        filteredSubject: Long, today: Long,
    ): Map<Long, Map<Long, List<HomeworkEntity>>> {
        val order = when (assignmentSort) {
            AssignmentSort.DUE -> compareBy<HomeworkEntity> { it.completed }.thenByDescending { it.importance }
            AssignmentSort.PRIORITY -> compareByDescending<HomeworkEntity> { it.importance }.thenBy { it.completed }
            AssignmentSort.TITLE -> compareBy<HomeworkEntity, String>(String.CASE_INSENSITIVE_ORDER) { it.text }
        }.thenBy { it.id }
        return homework.asSequence().filter { task ->
            smartList.includes(task, today) &&
                (taskKind.isEmpty() || task.kind == taskKind) &&
                (filteredSubject == 0L || task.subjectId == filteredSubject) &&
                (search.isEmpty() || task.text.contains(search, true) ||
                    subjectMap[task.subjectId]?.name.orEmpty().contains(search, true))
        }.groupBy { it.dueEpochDay }.toSortedMap().mapValues { (_, rows) ->
            rows.sortedWith(order).groupBy { if (groupSubjects) it.subjectId else 0L }
        }
    }

    fun quickTask(homework: List<HomeworkEntity>, id: Long?): HomeworkEntity? =
        id?.let { selected -> homework.firstOrNull { it.id == selected } }
}

@Composable
internal fun rememberLessonTime(): State<LocalDateTime> {
    val now = remember { mutableStateOf(LocalDateTime.now()) }
    val context = LocalContext.current
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                now.value = LocalDateTime.now()
            }
        }
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, changes, ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now.value = LocalDateTime.now()
                delay(1_000L * (60 - now.value.second))
            }
        }
    }
    return now
}

@Composable private fun ExamBreakCard(subjectName: String, nextStart: String, onClick: () -> Unit) {
    val w = LocalWords.current
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .72f)), shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(w.t("Exam break", "Перемена после контрольной", "Pauză după test"), style = MaterialTheme.typography.titleMedium)
            Text(
                w.t("Continue your " + subjectName + " revision before the next lesson at " + nextStart + ".", "Продолжите подготовку по предмету «" + subjectName + "» до следующего урока в " + nextStart + ".", "Continuă recapitularea la " + subjectName + " până la următoarea lecție la " + nextStart + "."),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LessonButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
                Text(w.t("Continue exam helper", "Продолжить помощник контрольной", "Continuă asistentul pentru test"))
            }
        }
    }
}

@Composable fun PlannerScreen(
    subjects: List<SubjectEntity>,
    lessons: List<LessonEntity>,
    homework: List<HomeworkEntity>,
    selectedDate: Long,
    onDate: (Long) -> Unit,
    todayMode: Boolean,
    onAdd: (String) -> Unit,
    onEdit: (EditRequest) -> Unit,
    onDelete: (Any) -> Unit,
    onToggle: (HomeworkEntity) -> Unit,
    onReorderLesson: (LessonEntity) -> Unit = {},
    onSuggestSteps: (HomeworkEntity) -> Unit = {},
    onCheckStep: (HomeworkEntity, Int, Boolean) -> Unit = { _, _, _ -> },
    clock: State<LocalDateTime> = rememberLessonTime(),
    closedLessonDays: Set<Long> = emptySet(),
    onSetLessonDayClosed: ((Long, Boolean) -> Unit)? = null,
    onStudyLesson: (LessonEntity) -> Unit = {},
    onQuickAccess: (LessonEntity) -> Unit = onStudyLesson,
    quickLessonGestureEnabled: Boolean = true,
    onExtraHomework: ((ExtraClassEntry, Long) -> Unit)? = null,
    onOpenHolidays: (() -> Unit)? = null,
    holidayRange: LongRange? = null,
    holidayPeriods: List<LongRange> = emptyList(),
    onEditHoliday: (LongRange) -> Unit = {},

    onHolidayHomework: (Long) -> Unit = {},

    onPrepareExam: (HomeworkEntity) -> Unit = {},
    onContinueExamBreak: (HomeworkEntity, LessonEntity) -> Unit = { task, _ -> onPrepareExam(task) },
    showHomeTimetable: Boolean = true,
    showHomeAssignments: Boolean = true,
    homeAssignmentsFirst: Boolean = false,
    temporaryBellOverrides: Map<Long, TemporaryBellOverrideEntity> = emptyMap(),
    scheduleChanges: List<ScheduleChangeEntity> = emptyList(),
    schoolClass: String = "",
    homeWidgetOrder: List<String> = HomeWidgetIds.defaults,
    homeWidgetSizes: Map<String, Int> = emptyMap(),
    customHomeWidgetTitle: String = "",
    customHomeWidgetBody: String = "",
    extraClasses: List<ExtraClassEntry> = emptyList(),
    onAddExtraClass: () -> Unit = {},
    onEditExtraClass: (ExtraClassEntry) -> Unit = {},
    onDeleteExtraClass: (Long) -> Unit = {},
    awayDays: Set<Long> = emptySet(),
    onToggleAway: (Long) -> Unit = {},
    onOpenHomeWidget: (String) -> Unit = {},
    daySwipeEnabled: Boolean = false,
    showLessonFocus: Boolean = true,
    onLeaveLessonFocus: (() -> Unit)? = null,
    onResumeLessonFocus: () -> Unit = {},
    assignmentView: String = "",
    onAssignmentView: (String) -> Unit = {},
    onAssignmentDeadline: (HomeworkEntity, Long) -> Unit = { _, _ -> },
    onAssignmentImportance: (HomeworkEntity, Int) -> Unit = { _, _ -> },
    onAddAssignmentStep: (HomeworkEntity, String) -> Unit = { _, _ -> },
    onAssignmentStudyPack: ((HomeworkEntity) -> Unit)? = null,
    onAssignmentMath: ((HomeworkEntity) -> Unit)? = null,
    homeworkPageAction: @Composable (HomeworkEntity) -> Unit = {},
    onTodayStudyPack: ((SubjectEntity?) -> Unit)? = null,
    smartToday: (@Composable () -> Unit)? = null,
) {
    val w = LocalWords.current
    val now by clock
    val today = now.toLocalDate()
    val date = if (todayMode) today else LocalDate.ofEpochDay(selectedDate)
    var picker by rememberSaveable {mutableStateOf(false)}
    // Today and Planner share the timetable renderer, not their scroll or filter position.
    val todayListState = rememberSaveable(saver=LazyListState.Saver) { LazyListState() }
    val plannerListState = rememberSaveable(saver=LazyListState.Saver) { LazyListState() }
    var plannerQuery by rememberSaveable { mutableStateOf("") }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var focusSearch by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    var dayOptions by rememberSaveable { mutableStateOf(false) }
    var todayFilter by rememberSaveable { mutableIntStateOf(0) }
    val query = if (todayMode) "" else plannerQuery
    val filter = todayFilter
    val viewParts = remember(assignmentView) { assignmentView.split(':') }
    val smartList = AssignmentList.entries.find { it.name == viewParts.firstOrNull() } ?: AssignmentList.ALL
    val assignmentSort = AssignmentSort.entries.find { it.name == viewParts.getOrNull(1) } ?: AssignmentSort.DUE
    val groupSubjects = viewParts.getOrNull(2) != "dates"
    fun saveView(list: AssignmentList = smartList, sort: AssignmentSort = assignmentSort, group: Boolean = groupSubjects) {
        onAssignmentView("${list.name}:${sort.name}:${if (group) "subjects" else "dates"}")
    }
    var taskKind by rememberSaveable { mutableStateOf("") }
    var taskSubject by rememberSaveable { mutableLongStateOf(0L) }
    var taskOptions by remember { mutableStateOf(false) }
    var subjectOptions by remember { mutableStateOf(false) }
    var quickTaskId by rememberSaveable { mutableStateOf<Long?>(null) }
    var quickAction by rememberSaveable { mutableStateOf("") }
    var stepText by rememberSaveable { mutableStateOf("") }
    fun quickAction(task: HomeworkEntity, action: String) {
        quickTaskId = task.id
        quickAction = action
        stepText = ""
    }
    val fontScale = LocalDensity.current.fontScale
    val timeWidth = maxOf(58.dp, 50.dp * fontScale)
    val epochDay = date.toEpochDay()
    val dayClosed = epochDay in closedLessonDays
    val bellOverride = temporaryBellOverrides[epochDay]
    val timetable = remember(lessons) { LessonTimetable.index(lessons) }
    val effectiveSchedule = remember(timetable, subjects, date, schoolClass, scheduleChanges, dayClosed, bellOverride) {
        val baseDayLessons = timetable.lessonsOn(date, dayClosed, bellOverride)
        ScheduleChangeResolver.effective(baseDayLessons, subjects, date, schoolClass, scheduleChanges)
    }
    val subjectMap=remember(subjects){subjects.associateBy{it.id}}
    val originalRooms = remember(lessons, effectiveSchedule.changedLessonIds) {
        lessons.asSequence().filter { it.id in effectiveSchedule.changedLessonIds }.associate { it.id to it.room.orEmpty() }
    }
    val filteredSubject = taskSubject.takeIf { it in subjectMap } ?: 0L
    fun subjectFor(lesson: LessonEntity) = effectiveSchedule.replacementSubjectsByLessonId[lesson.id] ?: subjectMap[lesson.subjectId]
    val isAway = epochDay in awayDays
    val dayLessons = remember(effectiveSchedule, subjectMap, isAway, query) {
        if (isAway) emptyList() else effectiveSchedule.lessons.filter { lesson ->
            subjectFor(lesson)?.name.orEmpty().contains(query, ignoreCase = true) ||
                lesson.teacher.orEmpty().contains(query, ignoreCase = true)
        }
    }
    val lastSchoolDaySubjectIds = remember(
        timetable, subjects, date, schoolClass, scheduleChanges, closedLessonDays, temporaryBellOverrides, awayDays,
    ) {
        (1 until date.dayOfWeek.value).asSequence()
            .map { date.minusDays(it.toLong()) }
            .filter { it.toEpochDay() !in awayDays }
            .map { previousDate ->
                val previousDay = previousDate.toEpochDay()
                val previousLessons = timetable.lessonsOn(
                    previousDate, previousDay in closedLessonDays, temporaryBellOverrides[previousDay],
                )
                val effective = ScheduleChangeResolver.effective(
                    previousLessons, subjects, previousDate, schoolClass, scheduleChanges,
                )
                effective.lessons.mapTo(mutableSetOf()) { lesson ->
                    effective.replacementSubjectsByLessonId[lesson.id]?.id ?: lesson.subjectId
                }
            }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
    }
    val todayEpoch = today.toEpochDay()
    val minuteOfDay = now.hour * 60 + now.minute
    val lessonState = if (date == today) LessonTimetable.contextState(dayLessons, minuteOfDay) else null
    val completedExamLesson = if (date == today && lessonState is LessonContextState.Upcoming)
        dayLessons.filter { it.startMinute + it.durationMinutes <= minuteOfDay }
            .maxByOrNull { it.startMinute }?.takeIf { lesson ->
                homework.any { it.subjectId == lesson.subjectId && it.kind == "EXAM" && it.dueEpochDay == today.toEpochDay() }
            }
    else null
    val examBreakTask = completedExamLesson?.let { lesson ->
        homework.firstOrNull { it.subjectId == lesson.subjectId && it.kind == "EXAM" && it.dueEpochDay == today.toEpochDay() }
    }
    val active = when (val state = lessonState) {
        is LessonContextState.Active -> state.lesson
        is LessonContextState.Upcoming -> state.lesson
        else -> if (!todayMode && date == today) LessonTimetable.currentOrNext(dayLessons, minuteOfDay) else null
    }
    if (todayMode && showLessonFocus && lessonState is LessonContextState.Active) {
        ActiveLessonFocusScreen(
            state = lessonState,
            subjectName = subjectFor(lessonState.lesson)?.name.orEmpty(),
            nextSubjectName = lessonState.nextLesson?.let { subjectFor(it)?.name },
            now = now,
            lessonNumber = dayLessons.indexOfFirst { it.id == lessonState.lesson.id } + 1,
            totalLessons = dayLessons.size,
            gestureEnabled = quickLessonGestureEnabled,
            onLeaveLesson = onLeaveLessonFocus,
            onQuickAccess = { onQuickAccess(lessonState.lesson) }
        )
        return
    }

    var pendingHomeworkChecks by remember { mutableStateOf(emptySet<Long>()) }
    var homeworkCompletionEvent by remember { mutableIntStateOf(0) }
    var homeworkCelebrationEvent by remember { mutableIntStateOf(0) }
    val allDoneToday = remember(homework, todayEpoch) { allHomeworkDoneToday(homework, todayEpoch) }
    LaunchedEffect(homework, pendingHomeworkChecks, todayEpoch) {
        val completed = homework.filter { it.id in pendingHomeworkChecks && it.completed }
        if (completed.isNotEmpty()) {
            pendingHomeworkChecks -= completed.map { it.id }.toSet()
            if (allDoneToday && completed.any { it.kind != "EXAM" && it.dueEpochDay == todayEpoch }) homeworkCelebrationEvent++
            else homeworkCompletionEvent++
        }
    }

    val preview = if (todayMode && showHomeAssignments && "assignments" in homeWidgetOrder) {
        val size = homeWidgetSizes["assignments"] ?: HomeWidgetSize.STANDARD
        remember(homework, todayEpoch, filter, size) {
            PlannerAssignmentProjection.today(homework, todayEpoch, filter, size)
        }
    } else null
    val counts = if (todayMode) emptyMap() else remember(homework, todayEpoch) {
        PlannerAssignmentProjection.counts(homework, todayEpoch)
    }
    val search = query.trim()
    val datedGroups = if (todayMode) emptyMap() else remember(
        homework, subjectMap, smartList, assignmentSort, groupSubjects, search, taskKind, filteredSubject, todayEpoch
    ) {
        PlannerAssignmentProjection.groups(
            homework, subjectMap, smartList, assignmentSort, groupSubjects, search, taskKind, filteredSubject, todayEpoch
        )
    }
    val assignmentRow: @Composable androidx.compose.foundation.lazy.LazyItemScope.(HomeworkEntity) -> Unit = { task ->
            val reducedMotion = LocalLessonReducedMotion.current
            val rowMotion = if (reducedMotion) Modifier else Modifier.animateItem(
                fadeInSpec = tween(140),
                placementSpec = tween(260),
                fadeOutSpec = tween(120)
            )
            val steps = remember(task.stepsJson) { HomeworkSteps.decode(task.stepsJson) }
            var stepsExpanded by rememberSaveable { mutableStateOf(false) }
            Column(rowMotion) {
                Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    LessonCheckbox(checked = task.completed, onCheckedChange = { checked ->
                        pendingHomeworkChecks = if (checked) pendingHomeworkChecks + task.id else pendingHomeworkChecks - task.id
                        onToggle(task)
                    }, modifier = Modifier.semantics { contentDescription = task.text })
                    Column(Modifier.weight(1f).heightIn(min=48.dp).clickable{onEdit(EditRequest("homework",task))}.padding(start=8.dp,top=12.dp,bottom=12.dp)) {
                        Text(task.text,textDecoration=if(task.completed)TextDecoration.LineThrough else null,lineHeight=23.sp)
                        val overdue=task.dueEpochDay<today.toEpochDay()&&!task.completed
                        val deadline = assignmentDeadlineLabel(task.dueEpochDay, w)
                        val metadata = listOfNotNull(
                            subjectMap[task.subjectId]?.name?.takeIf { todayMode || !groupSubjects },
                            deadline.takeIf { todayMode },
                            w.t("Test", "Контрольная", "Test").takeIf { task.kind == "EXAM" },
                            priorityLabel(task.importance, w).takeIf { task.importance > 1 },
                        ).joinToString(" · ")
                        if (metadata.isNotEmpty()) Text(metadata, style = MaterialTheme.typography.bodySmall,
                            color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (task.kind == "EXAM" && !task.completed && (task.dueEpochDay >= todayEpoch || !todayMode)) {
                            LessonTextButton(onClick = { onPrepareExam(task) }, modifier = Modifier.testTag("prepare-exam-${task.id}")) {
                                Text(w.t("Prepare for test", "Подготовиться к контрольной", "Pregătește-te pentru test"))
                            }
                        }
                    }
                    if (!todayMode && task.kind == "HOMEWORK") homeworkPageAction(task)
                    ItemMenu({ onEdit(EditRequest("homework", task)) }, { onDelete(task) },
                        w.t("Suggest subtasks with AI", "Предложить подзадачи с ИИ", "Sugerează subsarcini cu AI") to { onSuggestSteps(task) },
                        modifier = Modifier.testTag("assignment-actions-${task.id}"),
                        actions = buildList {
                            if (onAssignmentStudyPack != null) {
                                add(w.t("Study Pack", "Учебный набор", "Pachet de studiu") to { onAssignmentStudyPack(task) })
                            }
                            if (onAssignmentMath != null) {
                                add(w.t("Solve with LessCalc", "Решить в LessCalc", "Rezolvă în LessCalc") to { onAssignmentMath(task) })
                            }
                            if (!todayMode) {
                                add(w.t("Change due date", "Перенести срок", "Schimbă termenul") to { quickAction(task, "date") })
                                add(w.t("Change priority", "Изменить приоритет", "Schimbă prioritatea") to { quickAction(task, "priority") })
                                add(w.t("Add subtask", "Добавить подзадачу", "Adaugă o subsarcină") to { quickAction(task, "step") })
                            }
                        })
                }
                if (steps.isNotEmpty()) {
                    val count = "${steps.count { it.done }}/${steps.size}"
                    LessonTextButton({ stepsExpanded = !stepsExpanded }, modifier = Modifier.padding(start = 48.dp)) {
                        Text(w.t("Subtasks · $count", "Подзадачи · $count", "Subsarcini · $count"))
                    }
                    AnimatedVisibility(stepsExpanded, enter = if (reducedMotion) EnterTransition.None else fadeIn(),
                        exit = if (reducedMotion) ExitTransition.None else fadeOut()) {
                        Column(Modifier.padding(start = 40.dp, bottom = 8.dp)) {
                            steps.forEachIndexed { index, step ->
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .toggleable(step.done, role = Role.Checkbox) { onCheckStep(task, index, it) },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LessonCheckbox(step.done, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
                                    Text(step.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            }
        }
    val assignmentContent: LazyListScope.() -> Unit = {
        if (preview != null) {
        val assignmentRows = preview.rows
        if(subjects.isNotEmpty()) item {
            SectionTitle(w.t("Assignments","Домашние задания","Teme"),w.add,{onAdd("homework")})
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.horizontalScroll(rememberScrollState())) {
                listOf(w.t("To do","Сделать","De făcut"),w.t("Done","Готово","Finalizate"),w.t("All","Все","Toate"),w.t("Tomorrow","На завтра","Mâine"),
                    w.t("Overdue","Просрочено","Restante"),w.t("Tests in 7 days","Контрольные на неделе","Teste în următoarele 7 zile")).forEachIndexed{i,title->LessonFilterChip(selected=filter==i,onClick={todayFilter=i},label={Text(title)})}
            }
            HomeworkCompletionFeedback(allDoneToday, homeworkCompletionEvent, homeworkCelebrationEvent)
            if(assignmentRows.isEmpty() && !allDoneToday)Text(w.t("No assignments in this view.","Здесь пока нет заданий.","Nicio temă în această listă."),color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(vertical=16.dp))
        }
        items(assignmentRows, key = { "homework-${it.id}" }, contentType = { "assignment" }) { assignmentRow(it) }
        if (preview.total > assignmentRows.size) item {
            LessonTextButton(onClick = { onOpenHomeWidget("assignments") }, modifier = Modifier.fillMaxWidth()) {
                Text(w.t("Show all ${preview.total} tasks", "Показать все задания · ${preview.total}", "Arată toate cele ${preview.total} teme"))
            }
        }
        }
    }
    val plannerAssignments: LazyListScope.() -> Unit = {
        item(key = "assignments-controls") {
            Box(Modifier.testTag("assignments-controls")) {
                SectionTitle(w.t("Assignments", "Домашние задания", "Teme"), w.add) {
                    onAdd(if (subjects.isEmpty()) "subject" else "homework")
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssignmentList.entries.forEach { list ->
                    val count = if (list == AssignmentList.COMPLETED) null else counts[list]
                    LessonFilterChip(
                        selected = smartList == list,
                        onClick = { saveView(list = list) },
                        label = { Text(list.label(w) + (count?.let { " · $it" } ?: "")) },
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    LessonTextButton(onClick = { taskOptions = true }) {
                        Text(w.t("Sort and group", "Сортировка и группы", "Sortare și grupare"))
                    }
                    LessonDropdownMenu(taskOptions, { taskOptions = false }) {
                        val labels = listOf(w.t("By due date", "По сроку", "După termen"),
                            w.t("Priority within date", "По приоритету внутри даты", "După prioritate în cadrul datei"),
                            w.t("Title within date", "По названию внутри даты", "După titlu în cadrul datei"))
                        AssignmentSort.entries.forEach { sort ->
                            LessonDropdownMenuItem(text = { Text(labels[sort.ordinal]) },
                                trailingIcon = { if (assignmentSort == sort) Icon(Icons.Outlined.Check, w.t("Selected", "Выбрано", "Selectat")) },
                                onClick = { saveView(sort = sort); taskOptions = false })
                        }
                        HorizontalDivider()
                        LessonDropdownMenuItem(text = { Text(if (groupSubjects) w.t("Group by date only", "Только по датам", "Doar după dată")
                            else w.t("Group by date and subject", "По датам и предметам", "După dată și disciplină")) },
                            onClick = { saveView(group = !groupSubjects); taskOptions = false })
                    }
                }
                Box {
                    LessonTextButton(onClick = { subjectOptions = true }) {
                        Text(subjectMap[taskSubject]?.name ?: w.t("All subjects", "Все предметы", "Toate disciplinele"), maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                    }
                    LessonDropdownMenu(subjectOptions, { subjectOptions = false }) {
                        LessonDropdownMenuItem(text = { Text(w.t("All subjects", "Все предметы", "Toate disciplinele")) },
                            onClick = { taskSubject = 0L; subjectOptions = false })
                        subjects.forEach { subject ->
                            LessonDropdownMenuItem(text = { Text(subject.name) },
                                onClick = { taskSubject = subject.id; subjectOptions = false })
                        }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to w.t("All types", "Все типы", "Toate tipurile"),
                    "HOMEWORK" to w.t("Homework", "Домашние задания", "Teme"),
                    "EXAM" to w.t("Tests", "Контрольные", "Teste")).forEach { (kind, label) ->
                    LessonFilterChip(taskKind == kind, { taskKind = kind }, { Text(label) })
                }
            }
            HomeworkCompletionFeedback(allDoneToday, homeworkCompletionEvent, homeworkCelebrationEvent)
            if (datedGroups.isEmpty()) {
                Text(w.t("No assignments in this view.", "Здесь пока нет заданий.", "Nicio temă în această listă."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
            }
        }
        datedGroups.forEach { (day, groups) ->
            val bucket = AssignmentBucket.of(day, todayEpoch)
            val overdueGroup = bucket == AssignmentBucket.OVERDUE && groups.values.any { rows -> rows.any { !it.completed } }
            val dateLabel = when {
                bucket == AssignmentBucket.OVERDUE && !overdueGroup -> assignmentDeadlineLabel(day, w)
                bucket in setOf(AssignmentBucket.UNDATED, AssignmentBucket.TODAY, AssignmentBucket.TOMORROW) -> bucket.label(w)
                else -> "${bucket.label(w)} · ${assignmentDeadlineLabel(day, w)}"
            }
            stickyHeader(key = "assignment-date-$day", contentType = "assignment-date") {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        dateLabel,
                        modifier = Modifier.fillMaxWidth().semantics { heading() }.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (overdueGroup) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            groups.forEach { (subjectId, rows) ->
                if (subjectId != 0L) item(key = "assignment-subject-$day-$subjectId", contentType = "assignment-subject") {
                    Text(subjectMap[subjectId]?.name.orEmpty(), modifier = Modifier.padding(start = 12.dp, top = 8.dp),
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(rows, key = { "homework-${it.id}" }, contentType = { "assignment" }) { assignmentRow(it) }
            }
        }
    }
    val dayExtraClasses = remember(extraClasses, epochDay) {
        extraClasses.mapNotNull { entry -> entry.timeOn(epochDay)?.let { entry to it } }
            .sortedBy { it.second.startMinute }
    }
    val extraClassContent: LazyListScope.() -> Unit = {
        if (dayExtraClasses.isNotEmpty()) item(key = "extra-classes-title") {
            SectionTitle(w.t("Extra classes", "Дополнительные занятия", "Lecții suplimentare"), w.add, onAddExtraClass)
        }
        items(dayExtraClasses, key = { "extra-class-${it.first.id}" }, contentType = { "extra-class" }) { (extra, slot) ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .94f),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(maxOf(timeWidth, 67.dp * fontScale))) {
                        Text((if (slot.approximateStart) "≈" else "") + time(slot.startMinute), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                        Text((if (slot.approximateEnd) "≈" else "") + time(slot.endMinute), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(extra.title, style = MaterialTheme.typography.titleSmall)
                        val details = listOfNotNull(extra.location.takeIf { it.isNotBlank() },
                            extra.repeat.label(w).takeIf { extra.repeat != ExtraClassRepeat.ONCE })
                        if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (onExtraHomework != null) LessonIconButton(onClick = { onExtraHomework(extra, epochDay) }) {
                        Icon(Icons.AutoMirrored.Outlined.Assignment, w.t("Add homework for this class", "Добавить домашнее задание к занятию", "Adaugă o temă pentru această lecție"))
                    }
                    ItemMenu({ onEditExtraClass(extra) }, { onDeleteExtraClass(extra.id) })
                }
            }
        }
    }
    val scheduleContent: LazyListScope.() -> Unit = {
        if (!todayMode || showHomeTimetable) {
            val scheduleLimit = if (!todayMode) dayLessons.size else when (HomeWidgetSize.sanitize(homeWidgetSizes["schedule"] ?: HomeWidgetSize.STANDARD)) {
                HomeWidgetSize.COMPACT -> 2
                HomeWidgetSize.STANDARD -> 4
                else -> dayLessons.size
            }
            item {
                if(subjects.isNotEmpty()) SectionTitle(w.t("Your timetable","Расписание","Orarul tău"),w.add,{onAdd("lesson")})
                if(!dayClosed&&dayLessons.isEmpty()&&subjects.isNotEmpty())Text(w.t("No lessons scheduled for this day.","На этот день уроков нет. Добавьте урок или отдохните.","Nicio lecție în această zi. Adaugă o lecție sau ia o pauză."),color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(vertical=12.dp))
            }
            items(dayLessons.take(scheduleLimit), key = { "lesson-${it.id}" }, contentType = { "schedule-lesson" }) { lesson ->
                val subject=subjectFor(lesson)
                val changed = lesson.id in effectiveSchedule.changedLessonIds
                val alreadyPacked = subject?.id in lastSchoolDaySubjectIds
                Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.width(timeWidth)) {
                        Text(time(lesson.startMinute), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
                        Text(time(lesson.startMinute + lesson.durationMinutes), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box(Modifier.width(3.dp).height(44.dp).background(plannerMarker(subject?.color), RoundedCornerShape(2.dp)))
                    Column(Modifier.weight(1f).heightIn(min=48.dp).clickable(enabled=!changed){onEdit(EditRequest("lesson",lesson))}.padding(start=16.dp,top=6.dp,bottom=6.dp)) {
                        Text(subject?.name.orEmpty(), style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (alreadyPacked) Row(
                            Modifier.padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Outlined.Backpack, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(w.t("In backpack", "В рюкзаке", "În ghiozdan"),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (changed) {
                            val oldRoom = originalRooms[lesson.id].orEmpty()
                            val status = if (lesson.room.isNotBlank() && oldRoom != lesson.room) {
                                if (oldRoom.isBlank()) w.t("New room: ", "Новый кабинет: ", "Sală nouă: ") + lesson.room
                                else w.t("Room: ", "Кабинет: ", "Sală: ") + oldRoom + " → " + lesson.room
                            } else w.t("Schedule change", "Замена в расписании", "Modificare în orar")
                            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                        val details=listOfNotNull(lesson.room.takeIf{it.isNotBlank()},lesson.teacher,lesson.recurrence.takeIf{it!=LessonRecurrence.WEEKLY}?.let(w::lessonRecurrence))
                        if(details.isNotEmpty()) Text(details.joinToString(" · "),fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    ItemMenu({ onEdit(EditRequest("lesson", lesson)) }, { onDelete(lesson) },
                        if (changed) null else w.t("Swap lesson slots", "Поменять уроки местами", "Schimbă locul lecțiilor") to { onReorderLesson(lesson) })
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            }
            if (todayMode && dayLessons.size > scheduleLimit) item {
                LessonTextButton(onClick = { onOpenHomeWidget("schedule") }, modifier = Modifier.fillMaxWidth()) {
                    Text(w.t("Show all ${dayLessons.size} lessons", "Показать все уроки · ${dayLessons.size}", "Arată toate cele ${dayLessons.size} lecții"))
                }
            }
        }
    }
    if (!todayMode && dayOptions) LessonDialog(
        scrollBody = false,
        onDismissRequest = { dayOptions = false },
        title = { Text(w.t("Day options", "Параметры дня", "Opțiunile zilei")) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (onSetLessonDayClosed != null) LessonTextButton(onClick = {
                    dayOptions = false
                    onSetLessonDayClosed(epochDay, !dayClosed)
                }) { Text(if (dayClosed) w.reopenLessonDay else w.closeLessonDay) }
                LessonTextButton(onClick = {
                    dayOptions = false
                    onAddExtraClass()
                }) { Text(w.t("Add an extra class", "Добавить допзанятие", "Adaugă o lecție suplimentară")) }
                if (onOpenHolidays != null) LessonTextButton(onClick = {
                    dayOptions = false
                    onOpenHolidays()
                }) { Text(w.t("School holidays", "Каникулы", "Vacanțe")) }
                if (holidayRange != null) {
                    val format = remember(w.locale) { DateTimeFormatter.ofPattern("d MMM", w.locale) }
                    val untilStart = (holidayRange.first - todayEpoch).coerceAtLeast(0)
                    val untilEnd = (holidayRange.last - todayEpoch).coerceAtLeast(0)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("${LocalDate.ofEpochDay(holidayRange.first).format(format)} – ${LocalDate.ofEpochDay(holidayRange.last).format(format)}",
                            style = MaterialTheme.typography.titleSmall)
                        Text(if (untilStart == 0L) w.t("Holidays are underway", "Каникулы уже идут", "Vacanța a început")
                        else w.t("Days until holidays: $untilStart", "Дней до начала каникул: $untilStart", "Zile până la vacanță: $untilStart"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (untilEnd == 0L) w.t("Last day today", "Сегодня последний день", "Astăzi este ultima zi")
                        else w.t("Days until the last day: $untilEnd", "Дней до последнего дня: $untilEnd", "Zile până în ultima zi: $untilEnd"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LessonTextButton(onClick = {
                        dayOptions = false
                        onHolidayHomework(epochDay.takeIf { it in holidayRange } ?: maxOf(todayEpoch, holidayRange.first))
                    }) { Text(w.t("Add holiday homework", "Добавить задание на каникулы", "Adaugă o temă de vacanță")) }
                }
                if (holidayPeriods.isNotEmpty()) {
                    val format = remember(w.locale) { DateTimeFormatter.ofPattern("d MMM yyyy", w.locale) }
                    Text(w.t("Saved holiday periods", "Сохранённые периоды каникул", "Perioade salvate"),
                        Modifier.padding(start = 16.dp, top = 10.dp), style = MaterialTheme.typography.labelLarge)
                    holidayPeriods.forEach { period ->
                        LessonTextButton(onClick = {
                            dayOptions = false
                            onEditHoliday(period)
                        }) {
                            Text("${LocalDate.ofEpochDay(period.first).format(format)} – ${LocalDate.ofEpochDay(period.last).format(format)}")
                        }
                    }
                }
            }
        },
        confirmButton = { LessonTextButton(onClick = { dayOptions = false }) { Text(w.cancel) } },
    )
    val scrollDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val swipeDistance = remember { mutableFloatStateOf(0f) }
    val swipeThreshold = with(LocalDensity.current) { 46.dp.toPx() }
    val dayDrag = rememberDraggableState { swipeDistance.floatValue += it }
    val swipeDays = Modifier.draggable(
        state = dayDrag,
        orientation = Orientation.Horizontal,
        enabled = daySwipeEnabled,
        onDragStarted = { swipeDistance.floatValue = 0f },
        onDragStopped = {
            val distance = swipeDistance.floatValue
            swipeDistance.floatValue = 0f
            if (kotlin.math.abs(distance) >= swipeThreshold) {
                onDate(selectedDate + if (distance * scrollDirection < 0f) 1 else -1)
            }
        },
    )
    // The floating dock includes navigation bars. Reserve its expanded size even while
    // collapsed, so the last item stays reachable and the scroll range doesn't oscillate.
    val dockClearance = lessonDockClearance() + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        Modifier.fillMaxSize().then(swipeDays).testTag(if (todayMode) "today-list" else "planner-list"),
        state = if (todayMode) todayListState else plannerListState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = maxOf(96.dp, dockClearance)),
    ) {
        if (todayMode) item {
            if (today.toEpochDay() in awayDays) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(w.t("You're home sick today", "Сегодня ты дома, болеешь", "Ești acasă bolnav azi"), style = MaterialTheme.typography.titleMedium)
                            Text(w.t("Lesson focus, Live Update and lesson quieting are paused for today.", "Режим урока, Live Update и тихий режим уроков сегодня приостановлены.", "Modul lecție, Live Update și silențierea lecțiilor sunt oprite azi."), style = MaterialTheme.typography.bodySmall)
                        }
                        LessonButton(onClick = { onToggleAway(today.toEpochDay()) }) { Text(w.t("I'm recovered", "Я выздоровел", "M-am însănătoșit")) }
                    }
                }
            }
        }
        item {
            if (subjects.isNotEmpty() || !todayMode) {
                PlannerDateControls(date, onDate, monthExpanded = picker, onChooseMonth = { picker = true })
                val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
                val dayDescription = remember(w.locale) {
                    DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(w.locale)
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val scheme = MaterialTheme.colorScheme
                    val gap = 2.dp
                    val chipWidth = maxOf(44.dp, 40.dp * fontScale, (maxWidth - gap * 6) / 7)
                    // Use the same per-chip pixel rounding as Row. Scroll only on a new
                    // selection or layout; inspecting another day must not snap back.
                    val density = LocalDensity.current
                    val widthPx = with(density) { chipWidth.roundToPx() }
                    val startPx = (date.dayOfWeek.value - 1) * (widthPx + with(density) { gap.roundToPx() })
                    val firstVisibleOffset = (startPx + widthPx - constraints.maxWidth).coerceIn(0, startPx)
                    val weekScroll = rememberScrollState(initial = firstVisibleOffset)
                    val reducedMotion = LocalLessonReducedMotion.current
                    val arrival = if (todayMode || reducedMotion) Modifier else dayNumberArrival(date, scrollDirection)
                    LaunchedEffect(date, startPx, firstVisibleOffset, reducedMotion) {
                        val target = weekScroll.value.coerceIn(firstVisibleOffset, startPx)
                        if (target != weekScroll.value) {
                            if (reducedMotion) weekScroll.scrollTo(target) else weekScroll.animateScrollTo(target)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(lessonTabShape(16.dp)).background(scheme.surfaceContainerLow)
                            .horizontalScroll(weekScroll).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        repeat(7) { offset ->
                            val day = monday.plusDays(offset.toLong())
                            val selected = day == date
                            val isToday = day == today
                            val fill = when {
                                selected -> scheme.primary
                                isToday -> scheme.primaryContainer
                                else -> Color.Transparent
                            }
                            val ink = when {
                                selected -> scheme.onPrimary
                                isToday -> accentAgainst(scheme.primary, fill, 4.5f)
                                else -> scheme.onSurface
                            }
                            Column(
                                Modifier.width(chipWidth).heightIn(min = 52.dp).clip(lessonTabShape(14.dp))
                                    .background(fill)
                                    .selectable(selected, onClick = { onDate(day.toEpochDay()) }, role = Role.RadioButton)
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = day.format(dayDescription)
                                        if (isToday) stateDescription = w.today
                                    }.padding(horizontal = 4.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(day.dayOfWeek.getDisplayName(TextStyle.SHORT, w.locale).take(3),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected || isToday) ink else scheme.onSurfaceVariant,
                                    modifier = Modifier.clearAndSetSemantics {})
                                Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                    color = ink, modifier = (if (selected) arrival else Modifier).clearAndSetSemantics {
                                        if (selected) testTag = "planner-selected-day-number"
                                    })
                                Box(Modifier.size(4.dp).background(if (isToday) ink else Color.Transparent, CircleShape))
                            }
                        }
                    }
                }
            }
            if (!todayMode) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (onOpenHolidays != null || onSetLessonDayClosed != null || holidayRange != null || holidayPeriods.isNotEmpty()) {
                        LessonTextButton(
                            onClick = { dayOptions = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            Text(w.t("Day options", "Параметры дня", "Opțiunile zilei"), maxLines = 2)
                        }
                    } else Spacer(Modifier.weight(1f))
                    if (date != today) {
                        LessonTextButton(onClick = { onDate(today.toEpochDay()) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) { Text(w.today, maxLines = 1) }
                    }
                    LessonIconButton(onClick = {
                        showSearch = !showSearch
                        focusSearch = showSearch
                        if (!showSearch) plannerQuery = ""
                    }) {
                        Icon(if (showSearch) Icons.Outlined.Close else Icons.Outlined.Search,
                            if (showSearch) w.t("Close search", "Закрыть поиск", "Închide căutarea") else w.search)
                    }
                }
                if (showSearch) {
                    LessonTextField(
                        plannerQuery, { plannerQuery = it },
                        Modifier.fillMaxWidth().padding(bottom = 10.dp).focusRequester(searchFocus),
                        singleLine = true, placeholder = { Text(w.search) },
                    )
                    LaunchedEffect(focusSearch) {
                        if (focusSearch) {
                            searchFocus.requestFocus()
                            focusSearch = false
                        }
                    }
                }
            }
            if (todayMode && !showLessonFocus && lessonState is LessonContextState.Active) {
                LessonButton(onClick = onResumeLessonFocus, modifier = Modifier.fillMaxWidth()) {
                    Text(w.t("Return to lesson mode", "Вернуться в режим урока", "Revino la modul lecție"))
                }
            }
            if (dayClosed) {
                Text(w.noClasses, style = MaterialTheme.typography.titleMedium)
            }
            if (!todayMode && lessonState is LessonContextState.Active) {
                ActiveLessonCard(
                    state = lessonState,
                    subjectName = subjectFor(lessonState.lesson)?.name.orEmpty(),
                    nextSubjectName = lessonState.nextLesson?.let { subjectFor(it)?.name },
                    now = now,
                    onStudy = { onStudyLesson(lessonState.lesson) },
                    gestureEnabled = todayMode && quickLessonGestureEnabled,
                    onQuickAccess = { onQuickAccess(lessonState.lesson) }
                )
            } else if(!todayMode && active!=null) {
                val scheme = MaterialTheme.colorScheme
                val minute=now.hour*60+now.minute;val isNow=minute>=active.startMinute
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(scheme.surfaceContainerHigh).clickable {onEdit(EditRequest("lesson",active))}.padding(18.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(7.dp).background(scheme.primary,CircleShape));Spacer(Modifier.width(8.dp));Text(if(isNow)w.t("In class","Сейчас идёт","În desfășurare") else w.t("Up next","Следующий урок","Urmează"),style=MaterialTheme.typography.titleSmall.copy(fontSize=13.sp,lineHeight=16.sp),color=scheme.primary)}
                    Spacer(Modifier.height(10.dp));Text(subjectFor(active)?.name.orEmpty(),style=MaterialTheme.typography.headlineSmall.copy(fontSize=26.sp,lineHeight=32.sp,fontWeight=FontWeight.SemiBold), color=scheme.onSurface)
                    val timeRange = "${time(active.startMinute)} — ${time(active.startMinute + active.durationMinutes)}"
                    Text(
                        listOfNotNull(timeRange, active.room.takeIf { it.isNotBlank() }, active.teacher)
                            .joinToString(" · "),
                        color = scheme.onSurface,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    if(isNow){Spacer(Modifier.height(18.dp));LinearProgressIndicator(progress={(minute-active.startMinute).toFloat()/active.durationMinutes},modifier=Modifier.fillMaxWidth(),color=scheme.primary,trackColor=MaterialTheme.colorScheme.outlineVariant)}
                }
            } else if(!todayMode && subjects.isEmpty()) {
                EmptyPanel(w.t("Your day, in focus","Ваш день — под контролем","Ziua ta, mai clară"),w.t("Add your subjects to build your timetable. Everything stays on your device.","Добавьте предметы и своё расписание. Всё хранится на устройстве.","Adaugă disciplinele și orarul tău. Totul rămâne pe dispozitiv."),w.t("Add your first subject","Добавить первый предмет","Adaugă prima disciplină"),{onAdd("subject")})
            }
            val breakTask = examBreakTask
            val breakLesson = completedExamLesson
            if (!todayMode && breakTask != null && lessonState is LessonContextState.Upcoming) {
                ExamBreakCard(
                    subjectName = subjectFor(breakLesson)?.name.orEmpty(),
                    nextStart = time(lessonState.lesson.startMinute),
                    onClick = { onContinueExamBreak(breakTask, breakLesson) }
                )
            }
        }
        if (todayMode) {
            if (subjects.isEmpty()) item {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(w.t("Make today yours", "Настройте свой день", "Configurează-ți ziua"), style = MaterialTheme.typography.titleLarge)
                        Text(
                            w.t("Add your subjects and timetable to see today's lessons, breaks and reminders here. Your schedule stays on this phone.", "Добавьте предметы и расписание — здесь появятся уроки, перемены и напоминания. Расписание хранится на телефоне.", "Adaugă disciplinele și orarul pentru a vedea aici lecțiile, pauzele și mementourile. Orarul rămâne pe telefon."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LessonButton(onClick = { onAdd("subject") }, modifier = Modifier.fillMaxWidth()) {
                            Text(w.t("Add first subject", "Добавить первый предмет", "Adaugă prima disciplină"))
                        }
                        LessonTextButton(onClick = { onOpenHomeWidget("substitutions") }, modifier = Modifier.fillMaxWidth()) {
                            Text(w.t("Set up class and substitutions", "Настроить класс и замены", "Configurează clasa și înlocuirile"))
                        }
                    }
                }
            }
            if (smartToday != null) item(key = "smart-today") { smartToday() }
            if (onTodayStudyPack != null) item(key = "today-study-pack") {
                LessonOutlinedButton(
                    onClick = { onTodayStudyPack(active?.let(::subjectFor)) },
                    modifier = Modifier.fillMaxWidth().testTag("today-study-pack"),
                ) { Text(w.t("Study Pack", "Учебный набор", "Pachet de studiu")) }
            }
            val order = HomeWidgetIds.sanitize(homeWidgetOrder)
            fun sizeOf(id: String) = HomeWidgetSize.sanitize(homeWidgetSizes[id] ?: HomeWidgetSize.STANDARD)
            order.forEach { id ->
                when (id) {
                    "clock" -> item { HomeClockTile(now, sizeOf(id)) }
                    "lesson" -> if (active != null && lessonState !is LessonContextState.Active) item {
                        val startsNow = now.hour * 60 + now.minute >= active.startMinute
                        HomeWidgetTile(
                            if (startsNow) w.t("Current lesson", "Сейчас идёт", "Lecția curentă") else w.t("Next lesson", "Следующий урок", "Următoarea lecție"),
                            "${subjectFor(active)?.name.orEmpty()} · ${time(active.startMinute)}–${time(active.startMinute + active.durationMinutes)}" + (dayLessons.firstOrNull { it.startMinute > active.startMinute }?.let { " · ${w.t("Next", "Далее", "Urmează")}: ${subjectFor(it)?.name.orEmpty()}" } ?: ""),
                            w.t("Study with AI", "Учиться с AI", "Studiază cu AI"),
                            sizeOf(id),
                            contrastSurface = true
                        ) { onStudyLesson(active) }
                    }
                    "schedule" -> scheduleContent()
                    "assignments" -> assignmentContent()
                    "substitutions" -> if (scheduleChanges.any { it.epochDay == date.toEpochDay() && it.className.equals(schoolClass.trim(), true) }) item {
                        val changes = scheduleChanges.filter { it.epochDay == date.toEpochDay() && it.className.equals(schoolClass.trim(), true) }
                        HomeWidgetTile(w.t("Substitutions", "Замены уроков", "Înlocuiri"), changes.take(if(sizeOf(id)==HomeWidgetSize.COMPACT)1 else 3).joinToString(" · ") { "${it.lessonNumber}: ${when(it.kind){"HOME"->w.t("home","домой","acasă");"CANCELLED"->w.t("cancelled","отменён","anulat");"REPLACEMENT"->it.replacementSubject;else->it.room}}" }, w.t("Manage", "Управлять", "Gestionează"), sizeOf(id)) { onOpenHomeWidget("substitutions") }
                    }
                    "exams" -> {
                        val exams = homework.filter { it.kind == "EXAM" && !it.completed && it.dueEpochDay != NO_HOMEWORK_DEADLINE && it.dueEpochDay >= today.toEpochDay() }.sortedBy { it.dueEpochDay }
                        if (exams.isNotEmpty()) item { HomeWidgetTile(w.t("Tests and preparation", "Контрольные и подготовка", "Teste și pregătire"), exams.take(if(sizeOf(id)==HomeWidgetSize.COMPACT)1 else 2).joinToString(" · ") { "${subjectMap[it.subjectId]?.name.orEmpty()}: ${it.text}" }, w.t("Prepare", "Подготовиться", "Pregătire"), sizeOf(id)) { onOpenHomeWidget("exams") } }
                    }
                    "quick_ai" -> item { HomeWidgetTile(w.t("AI study helper", "Учебный AI-помощник", "Asistent AI"), w.t("Ask about a subject, homework or your connected textbook.", "Спроси о предмете, задании или подключённом учебнике.", "Întreabă despre disciplină, teme sau manual."), w.t("Open AI", "Открыть AI", "Deschide AI"), sizeOf(id)) { onOpenHomeWidget("quick_ai") } }
                    "lesscards" -> item { HomeWidgetTile("LessCards", w.t("Review your cards and keep your learning streak.", "Повторяй карточки и поддерживай учебный ритм.", "Repetă cardurile și păstrează ritmul."), w.t("Open", "Открыть", "Deschide"), sizeOf(id)) { onOpenHomeWidget("lesscards") } }
                    "grades" -> item { HomeWidgetTile(w.t("Grades", "Оценки", "Note"), w.t("Open your progress and recent results.", "Открой успеваемость и последние оценки.", "Vezi progresul și notele recente."), w.t("Open", "Открыть", "Deschide"), sizeOf(id)) { onOpenHomeWidget("grades") } }
                    "notes" -> item { HomeWidgetTile(w.t("Notes and textbooks", "Заметки и учебники", "Note și manuale"), w.t("Continue with your saved notes and indexed textbooks.", "Продолжи работу с заметками и проиндексированными учебниками.", "Continuă cu notițele și manualele indexate."), w.t("Open", "Открыть", "Deschide"), sizeOf(id)) { onOpenHomeWidget("notes") } }
                    "ai_custom" -> if (customHomeWidgetTitle.isNotBlank() && customHomeWidgetBody.isNotBlank()) item {
                        HomeWidgetTile(customHomeWidgetTitle, customHomeWidgetBody, w.t("Ask AI", "Спросить AI", "Întreabă AI"), sizeOf(id)) { onOpenHomeWidget("ai_custom") }
                    }
                }
            }
            extraClassContent()
        } else {
            scheduleContent()
            extraClassContent()
            plannerAssignments()
        }
        if(!todayMode && subjects.isNotEmpty()) {
            stickyHeader(key = "planner-subjects") {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SectionTitle(w.t("Subjects","Предметы","Discipline"),w.add,{onAdd("subject")})
                }
            }
            item {
            subjects.forEach{subject->ListItem(headlineContent={Text(subject.name)},leadingContent={Box(Modifier.size(12.dp).background(plannerMarker(subject.color),CircleShape))},trailingContent={Icon(Icons.Outlined.Edit,w.edit)},modifier=Modifier.clickable{onEdit(EditRequest("subject",subject))},colors=ListItemDefaults.colors(containerColor=Color.Transparent))}
            }
        }
    }
    val quickTask = remember(homework, quickTaskId) { PlannerAssignmentProjection.quickTask(homework, quickTaskId) }
    if (quickTask != null) AssignmentQuickAction(
        quickTask, quickAction, todayEpoch, stepText, { stepText = it },
        onClose = { quickTaskId = null },
        onDeadline = { onAssignmentDeadline(quickTask, it) },
        onImportance = { onAssignmentImportance(quickTask, it) },
        onStep = { onAddAssignmentStep(quickTask, it) },
        nextHomeworkLessonDay = { subjectId ->
            rememberNextAssignmentLesson(
                subjectId, now, lessons, subjects, closedLessonDays, awayDays,
                temporaryBellOverrides, scheduleChanges, schoolClass,
            )
        },
    )
    if (picker) LessonCalendar(date, today, onDismiss = { picker = false }) { selected ->
        onDate(selected)
        picker = false
    }
}

@Composable
private fun HomeWidgetTile(
    title: String,
    summary: String,
    action: String,
    size: Int = HomeWidgetSize.STANDARD,
    contrastSurface: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val compact = size == HomeWidgetSize.COMPACT
    val expanded = size == HomeWidgetSize.EXPANDED
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        shape = RoundedCornerShape(22.dp),
        color = if (contrastSurface) scheme.surfaceContainerHigh.copy(alpha = .98f)
            else scheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(if (compact) 12.dp else if (expanded) 22.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            Text(summary, style = if (expanded) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall, color = if (contrastSurface) scheme.onSurface else scheme.onSurfaceVariant, maxLines = if (compact) 1 else if (expanded) 6 else 3)
            Text(action, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
        }
    }
}

@Composable
private fun HomeClockTile(now: LocalDateTime, size: Int) {
    val w = LocalWords.current
    val scheme = MaterialTheme.colorScheme
    val clockText = now.format(DateTimeFormatter.ofPattern("HH:mm", w.locale))
    val dateText = now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", w.locale)).replaceFirstChar { it.titlecase(w.locale) }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainer,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = if (size == HomeWidgetSize.COMPACT) 12.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(clockText, style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"), fontSize = if (size == HomeWidgetSize.EXPANDED) 44.sp else 36.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
                if (size != HomeWidgetSize.COMPACT) Text(dateText, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.Schedule, contentDescription = w.t("Current time", "Текущее время", "Ora curentă"), tint = scheme.primary, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun ActiveLessonLayout(
    modifier: Modifier,
    onLeaveLesson: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val exit = if (LocalLessonPageActive.current) onLeaveLesson else null
    BackHandler(enabled = exit != null) { exit?.invoke() }
    Column(modifier.padding(horizontal = 26.dp, vertical = 16.dp)) {
        // Keep an exit reachable even in landscape and with very large text.
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            content = content,
        )
        if (exit != null) {
            Spacer(Modifier.height(12.dp))
            LessonButton(
                onClick = exit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF252528), contentColor = Color.White),
            ) {
                Text(
                    LocalWords.current.t("Leave lesson mode", "Выйти из режима урока", "Ieși din modul lecție"),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ActiveLessonFocusScreen(
    state: LessonContextState.Active,
    subjectName: String,
    nextSubjectName: String?,
    now: LocalDateTime,
    lessonNumber: Int,
    totalLessons: Int,
    gestureEnabled: Boolean,
    onLeaveLesson: (() -> Unit)?,
    onQuickAccess: () -> Unit
) {
    val words = LocalWords.current
    var swipeCount by rememberSaveable(state.lesson.id) { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val elapsedSeconds by produceState(0, now, state.lesson.id, lifecycle) {
        val anchor = SystemClock.elapsedRealtime()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val millis = SystemClock.elapsedRealtime() - anchor
                value = (millis / 1000L).toInt()
                delay(1000L - millis % 1000L)
            }
        }
    }
    val endSecond = state.lesson.startMinute * 60 + state.lesson.durationMinutes * 60
    val currentSecond = now.toLocalTime().toSecondOfDay() + elapsedSeconds
    val remainingSeconds = (endSecond - currentSecond).coerceAtLeast(0)
    val minutes = remainingSeconds / 60
    val seconds = remainingSeconds % 60
    val exactProgress = ((currentSecond - state.lesson.startMinute * 60).toFloat() /
        (state.lesson.durationMinutes * 60)).coerceIn(0f, 1f)

    AnimatedVisibility(
        visible = true,
        enter = if (LocalLessonReducedMotion.current) EnterTransition.None else fadeIn(animationSpec = tween(420)) +
            androidx.compose.animation.scaleIn(initialScale = 0.975f, animationSpec = androidx.compose.animation.core.tween(420))
    ) {
    ActiveLessonLayout(
        Modifier.fillMaxSize()
            .background(Color.Black)
            .testTag("active-lesson-focus")
            .tripleUpSwipeGesture(
                enabled = gestureEnabled,
                onProgress = { swipeCount = it },
                onComplete = onQuickAccess
            ),
        onLeaveLesson = onLeaveLesson,
    ) {
        Text(
            subjectName.uppercase(words.locale),
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontSize = 23.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            maxLines = 2,
            modifier = Modifier.semantics { contentDescription = words.t("Current lesson", "Текущий урок", "Lecția curentă") + ": $subjectName" }
        )
        Spacer(Modifier.height(12.dp))
        Text(
            words.t("LESSON $lessonNumber", "УРОК $lessonNumber", "LECȚIA $lessonNumber"),
            color = Color(0xFFB8B8BF),
            style = MaterialTheme.typography.labelLarge
        )
        Spacer(Modifier.height(30.dp))
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val density = LocalDensity.current
            val timerSize = minOf(76f, ((maxWidth.value - 12f) / (4.3f * density.fontScale))).sp
            AnimatedTimeDigits(
                value = "%02d:%02d".format(minutes, seconds),
                color = Color.White,
                fontSize = timerSize,
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum", lineHeight = timerSize * 1.12f, fontWeight = FontWeight.Medium, letterSpacing = (-3).sp),
                description = words.t("Time remaining", "Осталось времени", "Timp rămas") + " $minutes " +
                    words.t("minutes", "минут", "minute") + " $seconds " + words.t("seconds", "секунд", "secunde")
            )
        }
        Spacer(Modifier.height(24.dp))
        LinearProgressIndicator(
            progress = { exactProgress },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
            color = Color.White,
            trackColor = Color(0xFF303036)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            words.activeLessonRemainingLabel(remainingSeconds),
            color = Color(0xFFB5B5BA),
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(36.dp))
        Text(
            words.t("NEXT LESSON", "СЛЕДУЮЩИЙ УРОК", "LECȚIA URMĂTOARE"),
            color = Color(0xFFB8B8BF),
            style = MaterialTheme.typography.labelSmall
        )
        Spacer(Modifier.height(7.dp))
        Text(
            nextSubjectName ?: words.t("No more lessons today", "На сегодня уроков больше нет", "Nu mai sunt lecții azi"),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2
        )
        Spacer(Modifier.height(8.dp))
        val breakMinutes = state.nextLesson?.let {
            (it.startMinute - (state.lesson.startMinute + state.lesson.durationMinutes)).coerceAtLeast(0)
        }
        val breakText = when {
            breakMinutes == null -> words.t("Last lesson today", "Последний урок сегодня", "Ultima lecție de azi")
            breakMinutes == 0 -> words.t("Next lesson starts right after this one", "Следующий урок сразу после этого", "Următoarea lecție începe imediat")
            else -> words.t(
                "Break · ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(state.nextLesson.startMinute)} · $breakMinutes min",
                "Перемена · ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(state.nextLesson.startMinute)} · $breakMinutes мин",
                "Pauză · ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(state.nextLesson.startMinute)} · $breakMinutes min"
            )
        }
        Text(breakText, color = Color(0xFFB5B5BA), style = MaterialTheme.typography.bodySmall, maxLines = 2)
        Spacer(Modifier.height(5.dp))
        Text(
            words.t("$totalLessons lessons · ${state.laterLessons + 1} left", "Уроков сегодня: $totalLessons · осталось: ${state.laterLessons + 1}", "$totalLessons lecții · mai sunt ${state.laterLessons + 1}"),
            color = Color(0xFFB8B8BF), style = MaterialTheme.typography.labelSmall
        )
    }
    }
}


@Composable
private fun ActiveLessonCard(
    state: LessonContextState.Active,
    subjectName: String,
    nextSubjectName: String?,
    now: LocalDateTime,
    onStudy: () -> Unit,
    gestureEnabled: Boolean,
    onQuickAccess: () -> Unit
) {
    val words = LocalWords.current
    val scheme = MaterialTheme.colorScheme
    var swipeCount by rememberSaveable(state.lesson.id) { mutableIntStateOf(0) }
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("active-lesson-card"),
        shape = RoundedCornerShape(28.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.65f)),
        contentColor = scheme.onSurface
    ) {
        Column(Modifier.tripleUpSwipeGesture(
            enabled = gestureEnabled,
            onProgress = { swipeCount = it },
            onComplete = onQuickAccess
        ).fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(scheme.onSurface, CircleShape))
                Spacer(Modifier.width(9.dp))
                Text(words.t("IN CLASS", "СЕЙЧАС УРОК", "LECȚIE ÎN CURS"), color = scheme.onSurface, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                Text("${time(state.lesson.startMinute)} — ${time(state.lesson.startMinute + state.lesson.durationMinutes)}", style = MaterialTheme.typography.labelMedium)
            }
            Text(
                subjectName,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 2,
                modifier = Modifier.semantics { contentDescription = words.t("Current lesson", "Текущий урок", "Lecția curentă") + ": $subjectName" }
            )
            AnimatedTimeDigits(
                value = time(now.hour * 60 + now.minute),
                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold),
                description = words.t("Current time", "Текущее время", "Ora curentă") + " " + time(now.hour * 60 + now.minute)
            )
            LinearProgressIndicator(
                progress = { LessonTimetable.progressAt(state.lesson, now.hour * 60 + now.minute, now.second) },
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                color = scheme.onSurface,
                trackColor = scheme.outlineVariant
            )
            Text(
                words.t("${state.remainingMinutes} min until the break", "До перемены ${state.remainingMinutes} мин", "${state.remainingMinutes} min până la pauză"),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                when {
                    nextSubjectName != null -> words.t("Next: $nextSubjectName · ${state.laterLessons + 1} lessons left", "Далее: $nextSubjectName · осталось уроков: ${state.laterLessons + 1}", "Urmează: $nextSubjectName · mai sunt ${state.laterLessons + 1} lecții")
                    else -> words.t("Last lesson today", "Последний урок сегодня", "Ultima lecție de azi")
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            LessonButton(
                onClick = onStudy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.surfaceContainerHighest,
                    contentColor = scheme.onSurface
                )
            ) {
                Text(words.t("Study this lesson", "Помощник по уроку", "Învață pentru această lecție"))
            }
            if (gestureEnabled) Text(
                if (swipeCount == 0) words.t(
                    "Swipe down 3 times on this card for quick access",
                    "Трижды проведите вниз по карточке для быстрого доступа",
                    "Glisează în jos de 3 ori pe card pentru acces rapid"
                ) else words.t(
                    "Quick access gesture · $swipeCount/3",
                    "Жест быстрого доступа · $swipeCount/3",
                    "Gest de acces rapid · $swipeCount/3"
                ),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AnimatedTimeDigits(
    value: String,
    style: ComposeTextStyle,
    description: String,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified
) {
    val resolvedStyle = style.copy(
        fontSize = if (fontSize == TextUnit.Unspecified) style.fontSize else fontSize,
        color = if (color == Color.Unspecified) style.color else color
    )
    // TalkBack should announce one localized time, never the old and new digits
    // that coexist during a transition.
    Row(Modifier.clearAndSetSemantics { contentDescription = description }, verticalAlignment = Alignment.CenterVertically) {
        if (LocalLessonReducedMotion.current) {
            Text(value, style = resolvedStyle, maxLines = 1, softWrap = false)
        } else value.forEachIndexed { index, digit ->
            if (digit == ':') Text(":", style = resolvedStyle)
            else AnimatedContent(
                targetState = digit,
                transitionSpec = {
                    (slideInVertically(animationSpec = tween(170)) { -it / 2 } + fadeIn(tween(140))) togetherWith
                        (slideOutVertically(animationSpec = tween(150)) { it / 2 } + fadeOut(tween(120)))
                },
                label = "time-digit-$index"
            ) { current -> Text(current.toString(), style = resolvedStyle) }
        }
    }
}

@Composable
private fun dayNumberArrival(date: LocalDate, scrollDirection: Int): Modifier {
    val shift = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(date) }
    LaunchedEffect(date) {
        if (date != previous) {
            val start = if (date.isAfter(previous)) -1f else 1f
            previous = date
            shift.snapTo(start)
            shift.animateTo(0f, tween(160))
        }
    }
    // Only the numeral moves. Touch targets, TalkBack focus and list layout stay fixed.
    return Modifier.graphicsLayer { translationX = shift.value * scrollDirection * 5.dp.toPx() }
}

@Composable
private fun PlannerDateControls(date: LocalDate, onDate: (Long) -> Unit, monthExpanded: Boolean, onChooseMonth: () -> Unit) {
    val w = LocalWords.current
    val period = remember(date) { YearMonth.from(date) }
    val month = remember(period, w.locale) {
        period.month.getDisplayName(TextStyle.FULL_STANDALONE, w.locale).replaceFirstChar { it.titlecase(w.locale) }
    }
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onChooseMonth).padding(start = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(month, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                Text("${period.year} · ${w.lessonRecurrence(LessonTimetable.alternatingWeek(date))}",
                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            LessonExpansionArrow(monthExpanded, tint = scheme.primary)
        }
        LessonIconButton(onClick = { onDate(date.minusWeeks(1).toEpochDay()) }) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, w.t("Previous week", "Предыдущая неделя", "Săptămâna precedentă"))
        }
        LessonIconButton(onClick = { onDate(date.plusWeeks(1).toEpochDay()) }) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, w.t("Next week", "Следующая неделя", "Săptămâna următoare"))
        }
    }
}
