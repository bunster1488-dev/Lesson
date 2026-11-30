@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.lesson.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lesson.data.*
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle


@Composable
internal fun rememberLessonTime(): State<LocalDateTime> {
    val now = remember { mutableStateOf(LocalDateTime.now()) }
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
    clock: State<LocalDateTime> = rememberLessonTime(),
    closedLessonDays: Set<Long> = emptySet(),
    onSetLessonDayClosed: ((Long, Boolean) -> Unit)? = null,
    onStudyLesson: (LessonEntity) -> Unit = {},
    onQuickAccess: (LessonEntity) -> Unit = onStudyLesson,
    quickLessonGestureEnabled: Boolean = true,
    onPrepareExam: (HomeworkEntity) -> Unit = {},
    showHomeTimetable: Boolean = true,
    showHomeAssignments: Boolean = true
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
    var todayFilter by rememberSaveable { mutableIntStateOf(0) }
    var plannerFilter by rememberSaveable { mutableIntStateOf(0) }
    val query = if (todayMode) "" else plannerQuery
    val filter = if (todayMode) todayFilter else plannerFilter
    val fontScale = LocalDensity.current.fontScale
    val timeWidth = maxOf(58.dp, 50.dp * fontScale)
    val subjectMap=remember(subjects){subjects.associateBy{it.id}}
    val epochDay = date.toEpochDay()
    val dayClosed = epochDay in closedLessonDays
    val dayLessons = LessonTimetable.lessonsOn(lessons, date, dayClosed).filter { lesson ->
        subjectMap[lesson.subjectId]?.name.orEmpty().contains(query, ignoreCase = true) ||
            lesson.teacher.orEmpty().contains(query, ignoreCase = true)
    }
    val tasks=homework.filter{ (when(filter){1->it.completed;2->true;else->!it.completed}) && (it.text+subjectMap[it.subjectId]?.name).contains(query,true)}
    val minuteOfDay = now.hour * 60 + now.minute
    val lessonState = if (todayMode) LessonTimetable.contextState(dayLessons, minuteOfDay) else null
    val active = when (val state = lessonState) {
        is LessonContextState.Active -> state.lesson
        is LessonContextState.Upcoming -> state.lesson
        else -> if (!todayMode && date == today) LessonTimetable.currentOrNext(dayLessons, minuteOfDay) else null
    }
    LazyColumn(Modifier.fillMaxSize(),state=if(todayMode)todayListState else plannerListState,contentPadding=PaddingValues(start=24.dp,end=24.dp,bottom=96.dp)) {
        item {
            if(subjects.isNotEmpty()||!todayMode) {
            PlannerDateControls(date, today, date.toEpochDay(), onDate, onChooseMonth={picker=true})
            Text(
                w.lessonRecurrence(LessonTimetable.alternatingWeek(date)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            val monday=date.minusDays((date.dayOfWeek.value-1).toLong())
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Equal-width cells fill wide screens and scroll when text/width needs more room.
                val chipWidth = maxOf(48.dp, 40.dp * fontScale, (maxWidth-36.dp)/7)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    (0..6).forEach { offset->val day=monday.plusDays(offset.toLong());val isSelected=day==date
                        Column(Modifier.width(chipWidth).heightIn(min=48.dp).clip(RoundedCornerShape(20.dp)).background(if(isSelected)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface).selectable(isSelected,onClick={onDate(day.toEpochDay())},role=Role.RadioButton).semantics(mergeDescendants=true) {
                            contentDescription=day.format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(w.locale))
                            if(day==today)stateDescription=w.today
                        }.padding(horizontal=8.dp,vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(day.dayOfWeek.getDisplayName(TextStyle.SHORT,w.locale).take(3),fontSize=11.sp,color=if(isSelected)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.clearAndSetSemantics{})
                            Spacer(Modifier.height(5.dp));Text(day.dayOfMonth.toString(),fontSize=20.sp,fontWeight=FontWeight.Medium,color=if(isSelected)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,modifier=Modifier.clearAndSetSemantics{})
                            Spacer(Modifier.height(3.dp));Box(Modifier.size(4.dp).background(if(day==today)if(isSelected)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary else Color.Transparent,CircleShape))
                        }
                    }
                }
            }
            }
            if(!todayMode) OutlinedTextField(plannerQuery,{plannerQuery=it},Modifier.fillMaxWidth().padding(top=16.dp),singleLine=true,label={Text(w.search)},leadingIcon={Icon(Icons.Outlined.Search,null)},shape=RoundedCornerShape(20.dp))
            Spacer(Modifier.height(12.dp))
            if (dayClosed) {
                Text(w.noClasses, style = MaterialTheme.typography.titleMedium)
            }
            if (!todayMode && onSetLessonDayClosed != null) {
                TextButton(onClick = { onSetLessonDayClosed(epochDay, !dayClosed) }) {
                    Text(if (dayClosed) w.reopenLessonDay else w.closeLessonDay)
                }
            }
            if (lessonState is LessonContextState.Active) {
                ActiveLessonCard(
                    state = lessonState,
                    subjectName = subjectMap[lessonState.lesson.subjectId]?.name.orEmpty(),
                    nextSubjectName = lessonState.nextLesson?.let { subjectMap[it.subjectId]?.name },
                    now = now,
                    onStudy = { onStudyLesson(lessonState.lesson) },
                    gestureEnabled = todayMode && quickLessonGestureEnabled,
                    onQuickAccess = { onQuickAccess(lessonState.lesson) }
                )
            } else if(active!=null) {
                val minute=now.hour*60+now.minute;val isNow=minute>=active.startMinute
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.primaryContainer).clickable {onEdit(EditRequest("lesson",active))}.padding(18.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(7.dp).background(MaterialTheme.colorScheme.primary,CircleShape));Spacer(Modifier.width(8.dp));Text(if(isNow)w.t("In class","Сейчас идёт","În desfășurare") else w.t("Up next","Следующий урок","Urmează"),color=MaterialTheme.colorScheme.primary,fontSize=13.sp)}
                    Spacer(Modifier.height(10.dp));Text(subjectMap[active.subjectId]?.name?:"",fontSize=26.sp,fontWeight=FontWeight.Medium,lineHeight=32.sp)
                    val timeRange = "${time(active.startMinute)} — ${time(active.startMinute + active.durationMinutes)}"
                    Text(
                        listOfNotNull(timeRange, active.room.takeIf { it.isNotBlank() }, active.teacher)
                            .joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    if(isNow){Spacer(Modifier.height(18.dp));LinearProgressIndicator(progress={(minute-active.startMinute).toFloat()/active.durationMinutes},modifier=Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.primary,trackColor=MaterialTheme.colorScheme.outlineVariant)}
                }
            } else if(subjects.isEmpty()) {
                EmptyPanel(w.t("Your day, in focus","Ваш день — под контролем","Ziua ta, mai clară"),w.t("Add your subjects to build your timetable. Everything stays on your device.","Добавьте предметы и своё расписание. Всё хранится на устройстве.","Adaugă disciplinele și orarul tău. Totul rămâne pe dispozitiv."),w.t("Add your first subject","Добавить первый предмет","Adaugă prima disciplină"),{onAdd("subject")})
            }
            if (!todayMode || showHomeTimetable) {
            if(subjects.isNotEmpty()) SectionTitle(w.t("Your timetable","Расписание","Orarul tău"),w.add,{onAdd("lesson")})
            if(!dayClosed&&dayLessons.isEmpty()&&subjects.isNotEmpty())Text(w.t("No lessons for this day. Add a recurring lesson or take a breath.","На этот день уроков нет. Добавьте урок или отдохните.","Nicio lecție în această zi. Adaugă o lecție sau ia o pauză."),color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(vertical=12.dp))
            }
        }
        if (!todayMode || showHomeTimetable) {
        items(dayLessons,key={"lesson-${it.id}"}) { lesson->
            val subject=subjectMap[lesson.subjectId]
            Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.width(timeWidth)){Text(time(lesson.startMinute),fontSize=14.sp,fontWeight=FontWeight.Medium);Text(time(lesson.startMinute+lesson.durationMinutes),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                Box(Modifier.width(3.dp).height(44.dp).background(Color(subject?.color?:0xFFE7E7E9.toInt()),RoundedCornerShape(2.dp)))
                Column(
                    Modifier.weight(1f).heightIn(min = 48.dp).clickable { onEdit(EditRequest("lesson", lesson)) }
                        .padding(start = 16.dp, top = 6.dp, bottom = 6.dp)
                ) {
                    Text(subject?.name.orEmpty(), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    val details = listOfNotNull(
                        lesson.room.takeIf { it.isNotBlank() },
                        lesson.teacher,
                        lesson.recurrence.takeIf { it != LessonRecurrence.WEEKLY }?.let(w::lessonRecurrence)
                    )
                    if (details.isNotEmpty()) {
                        Text(details.joinToString(" · "), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                ItemMenu({onEdit(EditRequest("lesson",lesson))},{onDelete(lesson)})
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        }
            }
        if (!todayMode || showHomeAssignments) {
        if(subjects.isNotEmpty()) item {
            SectionTitle(w.t("Assignments","Домашние задания","Teme"),w.add,{onAdd("homework")})
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.horizontalScroll(rememberScrollState())) {
                listOf(w.t("To do","Сделать","De făcut"),w.t("Done","Готово","Finalizate"),w.t("All","Все","Toate")).forEachIndexed{i,title->FilterChip(selected=filter==i,onClick={if(todayMode)todayFilter=i else plannerFilter=i},label={Text(title)})}
            }
            if(tasks.isEmpty())Text(w.t("Nothing here. Enjoy a clear head.","Здесь пока пусто. Всё под контролем.","Nimic aici. Bucură-te de liniște."),color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(vertical=16.dp))
        }
        items(tasks,key={"homework-${it.id}"}) { task->
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Checkbox(checked=task.completed,onCheckedChange={onToggle(task)},modifier=Modifier.semantics {contentDescription=task.text})
                Column(Modifier.weight(1f).heightIn(min=48.dp).clickable{onEdit(EditRequest("homework",task))}.padding(start=8.dp,top=12.dp,bottom=12.dp)) {
                    if(task.kind=="EXAM" || task.importance>1) Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(task.kind=="EXAM") AssistChip(onClick={onEdit(EditRequest("homework",task))},label={Text(w.t("Test / exam", "Контрольная", "Test"))})
                        if(task.importance>1) AssistChip(onClick={onEdit(EditRequest("homework",task))},label={Text(if(task.importance==3)w.t("Urgent","Срочно","Urgent") else w.t("Important","Важно","Important"))})
                    }
                    Text(task.text,textDecoration=if(task.completed)TextDecoration.LineThrough else null,lineHeight=23.sp)
                    val overdue=task.dueEpochDay<today.toEpochDay()&&!task.completed
                    Text((subjectMap[task.subjectId]?.name?:"")+" · "+LocalDate.ofEpochDay(task.dueEpochDay).format(DateTimeFormatter.ofPattern("d MMM",w.locale))+if(overdue)" · "+w.t("Overdue","Просрочено","Restantă") else "",fontSize=12.sp,color=if(overdue)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    if(task.kind=="EXAM" && !task.completed && task.dueEpochDay>=today.toEpochDay()) {
                        TextButton(onClick={onPrepareExam(task)}, modifier=Modifier.testTag("prepare-exam-${task.id}")) {
                            Text(w.t("Prepare with AI","Подготовиться с AI","Pregătește-te cu AI"))
                        }
                    }
                }
                ItemMenu({onEdit(EditRequest("homework",task))},{onDelete(task)})
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        }
        }
        if(subjects.isNotEmpty())item {
            SectionTitle(w.t("Subjects","Предметы","Discipline"),w.add,{onAdd("subject")})
            subjects.forEach{subject->ListItem(headlineContent={Text(subject.name)},leadingContent={Box(Modifier.size(12.dp).background(Color(subject.color),CircleShape))},trailingContent={Icon(Icons.Outlined.Edit,w.edit)},modifier=Modifier.clickable{onEdit(EditRequest("subject",subject))},colors=ListItemDefaults.colors(containerColor=Color.Transparent))}
        }
    }
    if(picker) {val state=rememberDatePickerState(initialSelectedDateMillis=date.toEpochDay()*86_400_000);DatePickerDialog(onDismissRequest={picker=false},confirmButton={TextButton(onClick={state.selectedDateMillis?.let{onDate(Math.floorDiv(it,86_400_000))};picker=false}){Text(w.save)}},dismissButton={TextButton(onClick={picker=false}){Text(w.cancel)}}){DatePicker(state)} }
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
    var swipeCount by rememberSaveable(state.lesson.id) { mutableIntStateOf(0) }
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("active-lesson-card"),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column(Modifier.tripleDownSwipeGesture(
            enabled = gestureEnabled,
            onProgress = { swipeCount = it },
            onComplete = onQuickAccess
        ).fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                Spacer(Modifier.width(9.dp))
                Text(words.t("IN CLASS", "СЕЙЧАС УРОК", "LECȚIE ÎN CURS"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                Text("${time(state.lesson.startMinute)} — ${time(state.lesson.startMinute + state.lesson.durationMinutes)}", style = MaterialTheme.typography.labelMedium)
            }
            Text(
                subjectName,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 2,
                modifier = Modifier.semantics { contentDescription = words.t("Current lesson", "Текущий урок", "Lecția curentă") + ": $subjectName" }
            )
            Text(
                time(now.hour * 60 + now.minute),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { contentDescription = words.t("Current time", "Текущее время", "Ora curentă") + " " + time(now.hour * 60 + now.minute) }
            )
            LinearProgressIndicator(
                progress = { state.progress },
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
            )
            Text(
                words.t("${state.remainingMinutes} min until the break", "До перемены ${state.remainingMinutes} мин", "${state.remainingMinutes} min până la pauză"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                when {
                    nextSubjectName != null -> words.t("Next: $nextSubjectName · ${state.laterLessons + 1} lessons left", "Далее: $nextSubjectName · осталось уроков: ${state.laterLessons + 1}", "Urmează: $nextSubjectName · mai sunt ${state.laterLessons + 1} lecții")
                    else -> words.t("Last lesson today", "Последний урок сегодня", "Ultima lecție de azi")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onStudy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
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
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable private fun PlannerDateControls(date:LocalDate,today:LocalDate,selectedDate:Long,onDate:(Long)->Unit,onChooseMonth:()->Unit) {
    val w=LocalWords.current
    val fontScale=LocalDensity.current.fontScale
    val month=date.format(DateTimeFormatter.ofPattern("LLLL yyyy",w.locale))
    val previous=w.t("Previous week","Предыдущая неделя","Săptămâna precedentă")
    val next=w.t("Next week","Следующая неделя","Săptămâna următoare")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<360.dp || fontScale>1.2f) {
            Column(Modifier.fillMaxWidth().padding(bottom=8.dp)) {
                TextButton(onClick=onChooseMonth,modifier=Modifier.fillMaxWidth()) {
                    Text(month,modifier=Modifier.weight(1f),maxLines=2)
                    Icon(Icons.Outlined.ExpandMore,null)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick={onDate(today.toEpochDay())},modifier=Modifier.weight(1f)){Text(w.today)}
                    IconButton(onClick={onDate(selectedDate-7)}){Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft,previous)}
                    IconButton(onClick={onDate(selectedDate+7)}){Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,next)}
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick=onChooseMonth,modifier=Modifier.weight(1f)) {Text(month,maxLines=2);Icon(Icons.Outlined.ExpandMore,null)}
                TextButton(onClick={onDate(today.toEpochDay())}){Text(w.today)}
                IconButton(onClick={onDate(selectedDate-7)}){Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft,previous)}
                IconButton(onClick={onDate(selectedDate+7)}){Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,next)}
            }
        }
    }
}
