@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.lesson.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lesson.data.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable fun ProgressScreen(subjects:List<SubjectEntity>,grades:List<GradeEntity>,onAdd:(String)->Unit,onEdit:(EditRequest)->Unit,onDelete:(Any)->Unit,onForecast:(Long)->Unit = {}) {
    val w = LocalWords.current
    var selected by rememberSaveable { mutableLongStateOf(0) }
    var startDate by rememberSaveable { mutableStateOf<Long?>(null) }
    var endDate by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosingDates by rememberSaveable { mutableStateOf(false) }
    var analyticsOpen by rememberSaveable { mutableStateOf(false) }
    val gradeListState = rememberLazyListState()
    if (analyticsOpen) {
        BackHandler(enabled = LocalLessonPageActive.current) { analyticsOpen = false }
        StudyAnalyticsScreen(subjects, onBack = { analyticsOpen = false })
        return
    }
    val filteredByDate = remember(grades, startDate, endDate) {
        val first = startDate
        val last = endDate
        if (first == null || last == null) grades
        else grades.filter { it.dateEpochDay in first..last }
    }
    val gradesBySubject = remember(filteredByDate) { filteredByDate.groupBy { it.subjectId } }
    val subjectsById=remember(subjects){subjects.associateBy{it.id}}
    val subjectMeans=remember(gradesBySubject){gradesBySubject.mapValues{(_,values)->stableGradePercentage(values)}}
    val overallMean = remember(filteredByDate) { stableGradePercentage(filteredByDate) }
    val filtered = if (selected == 0L) filteredByDate else gradesBySubject[selected].orEmpty()
    val plainMean = remember(filtered) {
        if (filtered.isEmpty()) null else filtered.sumOf { it.value / it.maxValue } / filtered.size * 100
    }
    val mean=if(selected==0L)overallMean else subjectMeans[selected]
    val visibleSubjects=remember(subjects,selected){if(selected==0L)subjects else subjects.filter{it.id==selected}}
    val dateFormatter=remember(w.language){DateTimeFormatter.ofPattern("d MMM yyyy",w.locale)}
    val filterLabel = w.t("Date range", "Период", "Perioadă")
    if (choosingDates) {
        val picker = rememberDateRangePickerState(
            initialSelectedStartDateMillis = startDate?.times(MILLIS_PER_DAY),
            initialSelectedEndDateMillis = endDate?.times(MILLIS_PER_DAY)
        )
        DatePickerDialog(
            onDismissRequest = { choosingDates = false },
            confirmButton = {
                LessonTextButton(
                    enabled = picker.selectedEndDateMillis != null,
                    onClick = {
                        startDate = picker.selectedStartDateMillis?.let { Math.floorDiv(it, MILLIS_PER_DAY) }
                        endDate = picker.selectedEndDateMillis?.let { Math.floorDiv(it, MILLIS_PER_DAY) }
                        choosingDates = false
                    }
                ) { Text(w.t("Apply", "Применить", "Aplică")) }
            },
            dismissButton = { LessonTextButton(onClick = { choosingDates = false }) { Text(w.cancel) } }
        ) {
            DateRangePicker(state = picker, modifier = Modifier.heightIn(max = 460.dp))
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = gradeListState, contentPadding=PaddingValues(start=24.dp,end=24.dp,bottom=96.dp)) {
        if (grades.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val first = startDate
                val last = endDate
                val periodLabel = if (first == null || last == null) filterLabel else {
                    "${LocalDate.ofEpochDay(first).format(dateFormatter)} – ${LocalDate.ofEpochDay(last).format(dateFormatter)}"
                }
                LessonTextButton(onClick = { choosingDates = true }, modifier = Modifier.weight(1f)) {
                    Text(periodLabel)
                }
                if (first != null && last != null) {
                    LessonTextButton(onClick = { startDate = null; endDate = null }) {
                        Text(w.t("Clear dates", "Сбросить даты", "Șterge perioada"))
                    }
                }
            }
        }
        if (grades.isEmpty()) item {
            val needsSubject = subjects.isEmpty()
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Text(
                        if (needsSubject) w.t("Start tracking your progress", "Начните отслеживать успехи", "Începe să-ți urmărești progresul") else w.t("Add your first grade", "Добавьте первую оценку", "Adaugă prima notă"),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        if (needsSubject) w.t("Add a subject first. Your averages and subject history will appear here as you record grades.", "Сначала добавьте предмет. Здесь появятся средний балл и история, когда вы внесёте оценки.", "Adaugă mai întâi o disciplină. Mediile și istoricul vor apărea aici după ce înregistrezi note.")
                        else w.t("Record a grade to see your averages and history by subject. Each grade keeps its own scale and weight.", "Внесите оценку, чтобы увидеть средний балл и историю по предметам. У каждой оценки своя шкала и вес.", "Înregistrează o notă pentru a vedea media și istoricul pe discipline. Fiecare notă își păstrează scara și ponderea."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LessonButton(onClick = { onAdd(if (needsSubject) "subject" else "grade") }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (needsSubject) w.t("Add first subject", "Добавить первый предмет", "Adaugă prima disciplină") else w.t("Add a grade", "Добавить оценку", "Adaugă o notă"))
                    }
                }
            }
        }
        if (grades.isNotEmpty()) item {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface,RoundedCornerShape(28.dp)).padding(24.dp)) {
                    Text(w.t("Weighted average","Средневзвешенный результат","Media ponderată"),color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment=Alignment.Bottom){Text(mean?.let{number(it)}?:"—",style=MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "'tnum'"),fontSize=56.sp,fontWeight=FontWeight.Light,letterSpacing=(-2).sp);Text("%",fontSize=24.sp,color=MaterialTheme.colorScheme.primary,modifier=Modifier.padding(bottom=10.dp,start=4.dp))}
                    plainMean?.let { average ->
                        Text(
                            w.t("Simple average", "Средний балл", "Media simplă") + " · ${number(average)}%",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text("${filtered.size} · "+w.t("recorded grades · normalised to 100%","оценок · приведены к 100%","note înregistrate · normalizate la 100%"),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
        }
        item(key = "progress-tools") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LessonTextButton(onClick = { analyticsOpen = true }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
                    Text(w.studyAnalyticsTitle)
                }
                LessonTextButton(onClick = { onForecast(selected) }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
                    Text(w.t("Grade calculator", "Калькулятор оценок", "Calculator de note"))
                }
            }
        }
        if (subjects.isNotEmpty()) item {
            SectionTitle(w.t("By subject","По предметам","Pe discipline"),w.add,{onAdd("grade")})
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(selected==0L,{selected=0},label={Text(w.t("All","Все","Toate"))})
                subjects.forEach{s->FilterChip(selected==s.id,{selected=s.id},label={Text(s.name)})}
            }
        }
        items(visibleSubjects,key={"subject-${it.id}"}){subject->
            val result=subjectMeans[subject.id]?.div(100.0)
            Column(Modifier.fillMaxWidth().graphiteScrollReveal().padding(vertical=16.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(8.dp).background(Color(subject.color),CircleShape));Spacer(Modifier.width(12.dp));Text(subject.name,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f));Text(result?.let{number(it*100)+"%"}?:"—",fontSize=20.sp,color=MaterialTheme.colorScheme.primary)}
                if(result!=null){Spacer(Modifier.height(12.dp));LinearProgressIndicator(progress={result.toFloat()},modifier=Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.primary,trackColor=MaterialTheme.colorScheme.surfaceVariant)}
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        }
        if (grades.isNotEmpty()) item{SectionTitle(w.t("Grade journal","Журнал оценок","Catalog de note"));if(filtered.isEmpty())Text(w.t("No grades match the current filters", "Нет оценок по выбранным фильтрам", "Nicio notă nu corespunde filtrelor"),color=MaterialTheme.colorScheme.onSurfaceVariant)}
        if (grades.isNotEmpty()) items(filtered,key={"grade-${it.id}"}){grade->
            val dateLabel=remember(grade.dateEpochDay,dateFormatter){LocalDate.ofEpochDay(grade.dateEpochDay).format(dateFormatter)}
            Row(Modifier.fillMaxWidth().graphiteScrollReveal().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f).clickable{onEdit(EditRequest("grade",grade))}.padding(vertical=8.dp)) {
                    Text(subjectsById[grade.subjectId]?.name?:"",fontWeight=FontWeight.Medium)
                    Text(listOf(grade.label,dateLabel,"×${number(grade.weight)}").filter{it.isNotBlank()}.joinToString(" · "),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("${number(grade.value)}/${number(grade.maxValue)}",fontSize=19.sp,fontWeight=FontWeight.Medium)
                ItemMenu({onEdit(EditRequest("grade",grade))},{onDelete(grade)})
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

private const val MILLIS_PER_DAY = 86_400_000L

/** Normalising weights first avoids losing valid subnormal weights to multiplication underflow. */
private fun stableGradePercentage(grades:List<GradeEntity>):Double? {
    if(grades.isEmpty())return null
    val largest=grades.maxOf{it.weight}
    var total=0.0
    var weighted=0.0
    for(grade in grades){val relative=grade.weight/largest;total+=relative;weighted+=(grade.value/grade.maxValue)*relative}
    return (weighted/total*100.0).coerceIn(0.0,100.0)
}
