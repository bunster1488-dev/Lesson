@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.lesson.ui

import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lesson.data.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.io.File

data class EditRequest(val type:String,@Transient val entity:Any?=null,val recordId:Long=entityId(entity)?:((java.util.UUID.randomUUID().mostSignificantBits and 0x1FFFFFFFFFFFFFL).coerceAtLeast(1)),val editing:Boolean=entity!=null,val initialSubjectId:Long?=null,val initialDueDay:Long?=null,val proposedSteps:String?=null,val initialHomeworkText:String?=null) : java.io.Serializable
@Composable fun EditSheet(request:EditRequest,subjects:List<SubjectEntity>,date:Long,onDismiss:()->Unit,onSave:suspend(Any)->Unit,onAddSubject:()->Unit,onDeleteSubject:(SubjectEntity)->Unit={},timePresets:List<Pair<Int,Int>> = emptyList(), nextLessonDay: (Long) -> Long? = { null }, defaultGradeScale: Int = 10, nextHomeworkLessonDay: (@Composable (Long) -> Long?)? = null) {
    val w=LocalWords.current;val entity=request.entity;val scope=rememberCoroutineScope()
    val context = LocalContext.current
    val formDraftStore = remember(context) { context.getSharedPreferences("lesson-editor-drafts", android.content.Context.MODE_PRIVATE) }
    val formDraftKey = request.type.takeIf { !request.editing && it in setOf("homework", "grade") && request.initialDueDay == null && request.initialSubjectId == null }
    val formDraft = remember(formDraftKey) {
        formDraftKey?.let { key -> formDraftStore.getString(key, null) }
            ?.let { raw -> runCatching { org.json.JSONObject(raw) }.getOrNull() }
    }
    fun clearFormDraft() {
        formDraftKey?.let { formDraftStore.edit().remove(it).apply() }
    }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var dirty by rememberSaveable { mutableStateOf(false) }
    val draftToken=rememberSaveable{java.util.UUID.randomUUID().toString()}
    val draftViewModel:NoteDraftViewModel=viewModel(key="lesson-note-drafts")
    val draftFlow=remember(draftViewModel,draftToken){draftViewModel.open(draftToken,(entity as? NoteEntity)?.text?:"")}
    val draft by draftFlow.collectAsStateWithLifecycle()
    val text=draft.text
    fun closeEditor(){draftViewModel.discard(draftToken);onDismiss()}
    var name by rememberSaveable { mutableStateOf(formDraft?.optString("name") ?: when(entity){is SubjectEntity->entity.name;is HomeworkEntity->entity.text;is GradeEntity->entity.label;is NoteEntity->entity.title;else->if(request.type=="homework") request.initialHomeworkText.orEmpty() else ""}) }
    val previousSteps = remember(entity) { HomeworkSteps.decode((entity as? HomeworkEntity)?.stepsJson ?: "[]") }
    var stepsText by rememberSaveable {
        mutableStateOf(formDraft?.optString("steps") ?: previousSteps.joinToString("\n") { it.text })
    }
    LaunchedEffect(request.proposedSteps) {
        request.proposedSteps?.let {
            stepsText = (stepsText.lineSequence() + it.lineSequence()).map(String::trim)
                .filter(String::isNotEmpty).distinct().take(HomeworkSteps.limit).joinToString("\n")
            dirty = true
        }
    }
    val stepsValid = stepsText.lineSequence().filter(String::isNotBlank).let { lines ->
        lines.count() <= HomeworkSteps.limit && lines.all { it.trim().length <= HomeworkSteps.textLimit }
    }
    var noteImageUri by rememberSaveable { mutableStateOf((entity as? NoteEntity)?.imageUri) }
    var pendingCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraDenied by remember { mutableStateOf(false) }
    val takeNotePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val pending = pendingCapturePath
        if (saved && pending != null) {
            noteImageUri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(pending)).toString()
            dirty = true
        } else pending?.let { File(it).delete() }
        pendingCapturePath = null
    }
    val selectNotePhoto = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            cameraDenied = false
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            noteImageUri = uri.toString()
            dirty = true
        }
    }
    fun captureNotePhoto() {
        cameraDenied = false
        runCatching {
            val folder = File(context.filesDir, "note-images").apply { mkdirs() }
            val file = File(folder, "note-${java.util.UUID.randomUUID()}.jpg")
            pendingCapturePath = file.absolutePath
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            takeNotePhoto.launch(uri)
        }.onFailure {
            pendingCapturePath?.let { File(it).delete() }
            pendingCapturePath = null
            error = true
        }
    }
    val requestNotePhoto = rememberLessonCameraRequest(::captureNotePhoto) { cameraDenied = true }
    var subjectId by rememberSaveable {mutableLongStateOf(when(entity){is LessonEntity->entity.subjectId;is HomeworkEntity->entity.subjectId;is GradeEntity->entity.subjectId;else->formDraft?.optLong("subject")?.takeIf { id -> subjects.any { it.id == id } } ?: request.initialSubjectId ?: subjects.firstOrNull()?.id ?: 0})}
    LaunchedEffect(subjects){if(subjectId==0L && request.initialSubjectId == null)subjects.firstOrNull()?.let{subjectId=it.id}}
    var day by rememberSaveable{mutableIntStateOf((entity as? LessonEntity)?.dayOfWeek?:LocalDate.ofEpochDay(date).dayOfWeek.value)}
    var start by rememberSaveable{mutableStateOf((entity as? LessonEntity)?.let{time(it.startMinute)}?:"08:00")}
    var baseDuration by rememberSaveable { mutableIntStateOf((entity as? LessonEntity)?.durationMinutes ?: 45) }
    var end by rememberSaveable { mutableStateOf((entity as? LessonEntity)?.let { time(it.startMinute + it.durationMinutes) } ?: time(8 * 60 + baseDuration)) }
    var endEdited by rememberSaveable { mutableStateOf(false) }
    var room by rememberSaveable{mutableStateOf((entity as? LessonEntity)?.room?:"")}
    var teacher by rememberSaveable { mutableStateOf((entity as? LessonEntity)?.teacher.orEmpty()) }
    var recurrence by rememberSaveable {
        mutableStateOf((entity as? LessonEntity)?.recurrence ?: LessonRecurrence.WEEKLY)
    }
    var due by rememberSaveable{mutableStateOf(formDraft?.optString("due") ?: (when(entity){is HomeworkEntity->entity.dueEpochDay;is GradeEntity->entity.dateEpochDay;else->request.initialDueDay ?: date}).takeUnless { it == NO_HOMEWORK_DEADLINE }?.let { LocalDate.ofEpochDay(it).toString() }.orEmpty())}
    var homeworkKind by rememberSaveable { mutableStateOf(formDraft?.optString("kind") ?: (entity as? HomeworkEntity)?.kind ?: "HOMEWORK") }
    var importance by rememberSaveable { mutableIntStateOf(formDraft?.optInt("importance", 1) ?: (entity as? HomeworkEntity)?.importance ?: 1) }
    var value by rememberSaveable{mutableStateOf(formDraft?.optString("value") ?: (entity as? GradeEntity)?.value?.let{number(it)}?:"")}
    var max by rememberSaveable{mutableStateOf(formDraft?.optString("maximum") ?: (entity as? GradeEntity)?.maxValue?.let{number(it)}?:defaultGradeScale.toString())}
    var weight by rememberSaveable{mutableStateOf(formDraft?.optString("weight") ?: (entity as? GradeEntity)?.weight?.let{number(it)}?:"1")}
    var color by rememberSaveable{mutableIntStateOf((entity as? SubjectEntity)?.color?:SubjectColors.first().toArgb())}
    var discard by rememberSaveable{mutableStateOf(false)}
    val initialName=remember{ name }
    val needsSubject=request.type in listOf("lesson","homework","grade")
    val resolvedDueDate = remember(due) { parseLessonDate(due) }
    val dueDay = resolvedDueDate?.toEpochDay()?.takeIf { it in MIN_HOMEWORK_DUE_DAY..MAX_HOMEWORK_DUE_DAY }
    val noHomeworkDeadline = request.type == "homework" && due.isBlank()
    val minute=parseTime(start);val endMinute=parseTime(end, allowEndOfDay = true)
    val durationInt=if(minute!=null&&endMinute!=null&&endMinute>minute)endMinute-minute else null
    val gradeValue=value.replace(',','.').toDoubleOrNull();val maxValue=max.replace(',','.').toDoubleOrNull();val weightValue=weight.replace(',','.').toDoubleOrNull()
    val valueProblem=gradeValue==null||!gradeValue.isFinite()||gradeValue<0||(maxValue!=null&&gradeValue>maxValue)
    val maximumProblem=maxValue==null||!maxValue.isFinite()||maxValue<=0
    val weightProblem=weightValue==null||!weightValue.isFinite()||weightValue<=0||weightValue>10000
    val durationProblem=durationInt==null||durationInt !in 1..1440
    val valid=when(request.type){
        "subject"->name.isNotBlank()&&name.length<=200
        "lesson"->subjectId>0&&minute!=null&&durationInt!=null&&durationInt in 1..1440 &&minute+durationInt<=1440&&room.length<=200&&teacher.length<=200
        "homework"->subjectId>0&&name.isNotBlank()&&name.length<=20000&&(dueDay!=null||noHomeworkDeadline)&&stepsValid
        "grade"->subjectId>0&&gradeValue!=null&&maxValue!=null&&weightValue!=null&&gradeValue.isFinite()&&maxValue.isFinite()&&weightValue.isFinite()&&maxValue>0&&gradeValue>=0&&gradeValue<=maxValue&&weightValue>0&&weightValue<=10000&&dueDay!=null&&name.length<=500
        "note"->name.isNotBlank()&&name.length<=500&&text.length<=200000&&!draft.loading
        else->false
    }
    fun saveFormDraft() {
        val key = formDraftKey ?: return
        val values = org.json.JSONObject().put("name", name.take(20_000)).put("subject", subjectId)
            .put("steps", stepsText).put("due", due.take(40)).put("kind", homeworkKind).put("importance", importance)
            .put("value", value.take(40)).put("maximum", max.take(40)).put("weight", weight.take(40))
        formDraftStore.edit().putString(key, values.toString()).apply()
        closeEditor()
    }
    fun dismiss(){if(!saving){if(dirty||name!=initialName)discard=true else closeEditor()}}
    BackHandler {dismiss()}
    ModalBottomSheet(onDismissRequest={dismiss()},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),containerColor=MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal=24.dp).padding(bottom=32.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(when(request.type){"subject"->w.subject;"lesson"->w.lesson;"homework"->w.homework;"grade"->w.grade;else->w.note},fontSize=26.sp,modifier=Modifier.weight(1f));LessonTextButton(onClick={dismiss()},enabled=!saving){Text(w.cancel)}}
            if(needsSubject) {
                if(subjects.isEmpty()){Text(w.t("Add a subject first, then connect your schoolwork to it.","Сначала добавьте предмет, чтобы связать с ним учебные записи.","Adaugă mai întâi o disciplină pentru a organiza activitățile."));LessonButton(onClick=onAddSubject){Text(w.t("Add subject","Добавить предмет","Adaugă disciplină"))}}
                else{var expanded by remember{mutableStateOf(false)};ExposedDropdownMenuBox(expanded,{expanded=!expanded}) {
                    LessonTextField(subjects.firstOrNull{it.id==subjectId}?.name?:"",{},readOnly=true,label={Text(w.subject)},trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)},modifier=Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth())
                    LessonExposedDropdownMenu(expanded,{expanded=false}) {subjects.forEach{s->LessonDropdownMenuItem(text={Text(s.name)},onClick={subjectId=s.id;expanded=false;dirty=true})}}
                }}
            }
            if(request.type!="lesson")LessonTextField(name,{name=it;dirty=true;error=false},Modifier.fillMaxWidth(),label={Text(when(request.type){"subject"->w.t("Subject name","Название предмета","Numele disciplinei");"grade"->w.t("Assessment label (optional)","Название работы (необязательно)","Denumirea evaluării (opțional)");"homework"->if (homeworkKind == "EXAM") w.t("Topics covered on the test","Темы контрольной","Subiectele testului") else w.t("What needs to be done?","Что нужно сделать?","Ce trebuie făcut?");else->w.t("Title","Заголовок","Titlu")})},singleLine=request.type!="homework",minLines=if(request.type=="homework")3 else 1)
            when(request.type){
                "homework"->{
                    Text(w.t("Assignment type", "Тип задания", "Tipul sarcinii"), color=MaterialTheme.colorScheme.onSurfaceVariant)
                    HomeworkKindChoices(homeworkKind) { homeworkKind = it; dirty = true }
                    LessonTextField(stepsText, {
                        stepsText = it.take(3_000); dirty = true
                    }, Modifier.fillMaxWidth(), label = { Text(w.t("Subtasks", "Подзадачи", "Subsarcini")) },
                        isError = !stepsValid, supportingText = {
                            Text(if (stepsValid) w.t("One step per line", "Один шаг на строку", "Un pas pe rând")
                            else w.t("Up to 12 steps, 240 characters each", "До 12 шагов по 240 символов", "Până la 12 pași, câte 240 de caractere"))
                        })
                    Text(w.t("Importance", "Важность", "Importanță"), color=MaterialTheme.colorScheme.onSurfaceVariant)
                    HomeworkImportanceChoices(importance) { importance = it; dirty = true }
                }
                "subject" -> {
                    Text(w.t("Subject colour", "Цвет предмета", "Culoarea disciplinei"))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SubjectColors.forEachIndexed { index, swatch ->
                            // Subject colours include the default light grey that accent presets skip.
                            val label = when (index) {
                                0 -> w.t("Light grey", "Светло-серый", "Gri deschis")
                                1 -> w.t("Green", "Зелёный", "Verde")
                                2 -> w.t("Blue", "Голубой", "Albastru")
                                3 -> w.t("Orange", "Оранжевый", "Portocaliu")
                                4 -> w.t("Purple", "Фиолетовый", "Violet")
                                5 -> w.t("Pink", "Розовый", "Roz")
                                else -> w.t("Teal", "Бирюзовый", "Turcoaz")
                            }
                            val selected = color == swatch.toArgb()
                            Box(
                                Modifier.size(48.dp)
                                    .selectable(selected, role = Role.RadioButton, onClick = {
                                        color = swatch.toArgb()
                                        dirty = true
                                    })
                                    .semantics { contentDescription = label }
                                    .padding(6.dp).background(swatch, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) Icon(Icons.Outlined.Check, null, tint = Color.Black)
                            }
                        }
                    }
                }
                "lesson"->{
                    Text(w.t("Repeat", "Повтор", "Repetare"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LessonRecurrence.entries.forEach { option ->
                            LessonFilterChip(
                                selected = recurrence == option,
                                onClick = { recurrence = option; dirty = true },
                                label = { Text(w.lessonRecurrence(option)) }
                            )
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){(1..7).forEach{d->LessonFilterChip(selected=day==d,onClick={day=d;dirty=true},label={Text(DayOfWeek.of(d).getDisplayName(TextStyle.SHORT,w.locale))})}}
                    if (timePresets.isNotEmpty()) {
                        Text(w.t("Reuse a saved lesson time", "Повторить время урока", "Reutilizează o oră salvată"), style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            timePresets.distinct().take(8).forEach { (presetStart, presetDuration) ->
                                LessonFilterChip(
                                    selected = false,
                                    onClick = {
                                        baseDuration = presetDuration
                                        start = time(presetStart)
                                        end = time(presetStart + presetDuration)
                                        endEdited = false
                                        dirty = true
                                    },
                                    label = { Text("${time(presetStart)}–${time(presetStart + presetDuration)}") }
                                )
                            }
                        }
                    }
                    var timePicker by remember{mutableStateOf(false)}
                    LessonTextField(
                        value = start.filter(Char::isDigit),
                        onValueChange = { raw ->
                            start = raw.filter(Char::isDigit).take(4)
                            parseTime(start)?.let { startMinute ->
                                if (!endEdited && startMinute + baseDuration <= 1440) end = time(startMinute + baseDuration)
                            }
                            dirty = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(w.t("Start time · HH:MM", "Начало · ЧЧ:ММ", "Ora de început · HH:MM")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = AutoColonTimeTransformation,
                        singleLine = true,
                        isError = minute == null,
                        supportingText = { if (minute == null) Text(w.t("Use 24-hour time, for example 08:30", "Введите время, например 08:30", "Introdu ora, de exemplu 08:30")) },
                        trailingIcon = { LessonIconButton(onClick = { timePicker = true }) { Icon(Icons.Outlined.Schedule, w.t("Choose time", "Выбрать время", "Alege ora")) } }
                    )
                    if (timePicker) LessonTimeDialog(minute ?: 480, onDismiss = { timePicker = false }) { selected ->
                        start = time(selected)
                        if (!endEdited && selected + baseDuration <= 1440) end = time(selected + baseDuration)
                        dirty = true
                        timePicker = false
                    }
                    LessonTextField(
                        value = end.filter(Char::isDigit),
                        onValueChange = { raw -> end = raw.filter(Char::isDigit).take(4); endEdited = true; dirty = true },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(w.t("End time · HH:MM", "Окончание · ЧЧ:ММ", "Ora de încheiere · HH:MM")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = AutoColonTimeTransformation,
                        singleLine = true,
                        isError = durationProblem,
                        supportingText = { if(durationProblem) Text(w.t("End after start, before midnight", "Окончание позже начала и до полуночи", "Încheierea trebuie să fie după început și înainte de miezul nopții")) }
                    )
                    LessonTextField(room,{room=it;dirty=true},Modifier.fillMaxWidth(),label={Text(w.t("Room or location","Кабинет или место","Sala sau locul"))},singleLine=true)
                    LessonTextField(
                        teacher,
                        { teacher = it; dirty = true },
                        Modifier.fillMaxWidth(),
                        label = { Text(w.teacherOptional) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        isError = teacher.length > 200,
                        supportingText = {
                            if (teacher.length > 200) {
                                Text(w.t("Use up to 200 characters", "Не более 200 символов", "Folosește cel mult 200 de caractere"))
                            }
                        }
                    )
                }
                "grade"->{
                    LessonTextField(value,{value=it;dirty=true},Modifier.fillMaxWidth(),label={Text(w.t("Grade value","Балл","Valoarea notei"))},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),isError=value.isNotEmpty()&&valueProblem,supportingText={if(value.isNotEmpty()&&valueProblem)Text(w.t("Use a number from zero to the maximum","Введите число от нуля до максимума","Introdu un număr între zero și maxim"))})
                    LessonTextField(max,{max=it;dirty=true},Modifier.fillMaxWidth(),label={Text(w.t("Maximum · 5, 10, 20, 100…","Максимум · 5, 10, 20, 100…","Maxim · 5, 10, 20, 100…"))},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),isError=maximumProblem,supportingText={if(maximumProblem)Text(w.t("Maximum must be a positive number","Максимум должен быть положительным числом","Maximul trebuie să fie un număr pozitiv"))})
                    LessonTextField(weight,{weight=it;dirty=true},Modifier.fillMaxWidth(),label={Text(w.t("Weight","Вес оценки","Pondere"))},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),isError=weightProblem,supportingText={if(weightProblem)Text(w.t("Weight must be greater than 0 and at most 10000","Вес должен быть больше 0 и не больше 10000","Ponderea trebuie să fie mai mare decât 0 și cel mult 10000"))})
                }
                "note"->{
                    NotePhotoChoices(requestNotePhoto) { selectNotePhoto.launch(arrayOf("image/*")) }
                    if (cameraDenied) Text(w.cameraPermissionDenied(), color = MaterialTheme.colorScheme.error)
                    noteImageUri?.let { uri ->
                        NotePhotoPreview(uri, Modifier.fillMaxWidth().heightIn(max = 260.dp))
                        LessonTextButton(onClick = { noteImageUri = null; dirty = true }) { Text(w.t("Remove photo", "Убрать фото", "Elimină fotografia")) }
                    }
                    if(draft.loading)LinearProgressIndicator(Modifier.fillMaxWidth())
                    val noteLimit = if (entity is NoteEntity) 200000 else 1200
                    LessonTextField(text,{if(it.length<=noteLimit){draftViewModel.update(draftToken,it);dirty=true}},Modifier.fillMaxWidth(),enabled=!draft.loading,label={Text(w.t("Short note (optional)","Короткая заметка (необязательно)","Notiță scurtă (opțional)"))},minLines=2,maxLines=4,supportingText={
                        if(draft.problem) Text(w.t("Draft autosave failed. Keep this editor open or save the note now.","Черновик не сохранён. Не закрывайте редактор или сохраните конспект сейчас.","Salvarea ciornei a eșuat. Păstrează editorul deschis sau salvează notița acum."),color=MaterialTheme.colorScheme.error)
                        else if (entity !is NoteEntity) Text("${text.length}/$noteLimit · ${w.t("Add a quick reminder to the photo.","Добавьте к фото короткое напоминание.","Adaugă o notiță scurtă la fotografie.")}", color=MaterialTheme.colorScheme.onSurfaceVariant)
                    })
                }
            }
            if(request.type in listOf("homework","grade")) {
                if (request.type == "homework") {
                    val today = LocalDate.now()
                    val homeworkSubject = nextLessonSubject(homeworkKind, subjectId)
                    val next = when {
                        subjectId <= 0L -> null
                        homeworkSubject != null && nextHomeworkLessonDay != null -> nextHomeworkLessonDay(homeworkSubject)
                        else -> remember(subjectId, nextLessonDay) { nextLessonDay(subjectId) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val choices = listOfNotNull(
                            NO_HOMEWORK_DEADLINE to w.t("No due date", "Без срока", "Fără termen"),
                            today.toEpochDay() to w.t("Today", "Сегодня", "Astăzi"),
                            today.plusDays(1).toEpochDay() to w.t("Tomorrow", "Завтра", "Mâine"),
                            next?.let { it to w.t("Next lesson", "К следующему уроку", "Lecția următoare") },
                        )
                        choices.forEach { (day, title) ->
                            LessonFilterChip(dueDay == day || (noHomeworkDeadline && day == NO_HOMEWORK_DEADLINE), { due = if (day == NO_HOMEWORK_DEADLINE) "" else LocalDate.ofEpochDay(day).toString(); dirty = true }, { Text(title) })
                        }
                    }
                }
                var datePicker by remember {mutableStateOf(false)}
                LessonTextField(
                    due, { due = it.take(40); dirty = true }, Modifier.fillMaxWidth(),
                    label = { Text(w.t("Date", "Дата", "Data")) },
                    placeholder = { Text(w.t("DD.MM or YYYY-MM-DD", "ДД.ММ или ГГГГ-ММ-ДД", "ZZ.LL sau AAAA-LL-ZZ")) },
                    singleLine = true, isError = dueDay == null && !noHomeworkDeadline,
                    supportingText = {
                        if (resolvedDueDate != null && due.trim() != resolvedDueDate.toString()) {
                            Text(resolvedDueDate.format(DateTimeFormatter.ofPattern("d MMMM yyyy", w.locale)))
                        } else if (dueDay == null && !noHomeworkDeadline) {
                            Text(w.t("Enter a valid date, for example 07.12", "Введите действительную дату, например 07.12", "Introdu o dată validă, de exemplu 07.12"))
                        }
                    },
                    trailingIcon = {
                        LessonIconButton(onClick = { datePicker = true }) {
                            Icon(Icons.Outlined.CalendarMonth, w.t("Choose date", "Выбрать дату", "Alege data"))
                        }
                    },
                )
                if (datePicker) LessonCalendar(LocalDate.ofEpochDay(dueDay ?: date), LocalDate.now(),
                    onDismiss = { datePicker = false }, yearRange = 1..9999) { selected ->
                    due = LocalDate.ofEpochDay(selected).toString()
                    dirty = true
                    datePicker = false
                }
            }
            if(entity is SubjectEntity)LessonTextButton(onClick={onDeleteSubject(entity)},enabled=!saving,modifier=Modifier.fillMaxWidth()){Text(w.delete,color=MaterialTheme.colorScheme.error)}
            if(error)Text(w.error,color=MaterialTheme.colorScheme.error)
            LessonButton(enabled=valid&&!saving,onClick={saving=true;scope.launch{
                try {
                    val result:Any=when(request.type){
                        "subject"->SubjectEntity(request.recordId,name.trim(),color)
                        "lesson" -> LessonEntity(
                            request.recordId, subjectId, day, minute!!, durationInt!!, room.trim(),
                            recurrence, teacher.trim().ifEmpty { null }
                        )
                        "homework"->HomeworkEntity(request.recordId,subjectId,name.trim(),dueDay ?: NO_HOMEWORK_DEADLINE,(entity as? HomeworkEntity)?.completed?:false,homeworkKind,importance,HomeworkSteps.encode(HomeworkSteps.fromEditor(stepsText, previousSteps)))
                        "grade"->GradeEntity(request.recordId,subjectId,gradeValue!!,maxValue!!,weightValue!!,dueDay!!,name.trim())
                        else->NoteEntity(request.recordId,name.trim(),text,System.currentTimeMillis(),noteImageUri)
                    }
                    onSave(result);clearFormDraft();closeEditor()
                } catch(e:Exception) {if(e is kotlinx.coroutines.CancellationException)throw e;error=true} finally {saving=false}
            }},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){if(saving)CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp) else Text(w.save)}
        }
    }
    if(discard)LessonDialog(onDismissRequest={discard=false},title = {
        Text(if (formDraftKey != null) w.t("Close editor?", "Закрыть редактор?", "Închizi editorul?")
        else w.t("Discard changes?", "Отменить изменения?", "Renunți la modificări?"))
    }, text = {
        Text(if (formDraftKey != null) w.t("Save a draft to finish later.", "Черновик можно будет продолжить позже.", "Salvează o ciornă pentru a continua mai târziu.")
        else w.t("Your unsaved changes will be lost.", "Несохранённые изменения будут потеряны.", "Modificările nesalvate vor fi pierdute."))
    },confirmButton={
        if (formDraftKey != null) Column {
            LessonTextButton(onClick = { discard = false; saveFormDraft() }) {
                Text(w.t("Save draft", "Сохранить черновик", "Salvează ciorna"))
            }
            LessonTextButton(onClick = { discard = false; clearFormDraft(); closeEditor() }) {
                Text(w.t("Discard", "Не сохранять", "Renunță"))
            }
        } else LessonTextButton(onClick={discard=false;closeEditor()}){Text(w.t("Discard","Не сохранять","Renunță"))}
    },dismissButton={LessonTextButton(onClick={discard=false}){Text(w.t("Keep editing","Продолжить","Continuă editarea"))}})
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeworkKindChoices(kind: String, onSelect: (String) -> Unit) {
    val w = LocalWords.current
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LessonFilterChip(kind == "HOMEWORK", { onSelect("HOMEWORK") }, { Text(w.t("Homework", "Домашнее задание", "Temă")) })
        LessonFilterChip(kind == "EXAM", { onSelect("EXAM") }, { Text(w.t("Test / exam", "Контрольная", "Test")) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeworkImportanceChoices(importance: Int, onSelect: (Int) -> Unit) {
    val w = LocalWords.current
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        (1..3).forEach { level ->
            val title = when (level) {
                1 -> w.t("Normal", "Обычная", "Normală")
                2 -> w.t("Important", "Важная", "Importantă")
                else -> w.t("Urgent", "Срочная", "Urgentă")
            }
            LessonFilterChip(importance == level, { onSelect(level) }, { Text(title) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NotePhotoChoices(onCapture: () -> Unit, onChoose: () -> Unit) {
    val w = LocalWords.current
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LessonOutlinedButton(onClick = onCapture) {
            Icon(Icons.Outlined.PhotoCamera, null)
            Spacer(Modifier.width(6.dp))
            Text(w.t("Take photo", "Сделать фото", "Fotografiază"))
        }
        LessonOutlinedButton(onClick = onChoose) {
            Icon(Icons.Outlined.AddPhotoAlternate, null)
            Spacer(Modifier.width(6.dp))
            Text(w.t("Choose photo", "Выбрать фото", "Alege fotografia"))
        }
    }
}

fun parseTime(value:String, allowEndOfDay:Boolean=false):Int? {
    val digits = value.filter(Char::isDigit)
    val parts = when {
        value.matches(Regex("\\d{1,2}:\\d{2}")) -> value.split(':')
        digits.length == 4 -> listOf(digits.take(2), digits.takeLast(2))
        else -> return null
    }
    val h=parts[0].toIntOrNull()?:return null;val m=parts[1].toIntOrNull()?:return null
    return when {
        h in 0..23 && m in 0..59 -> h*60+m
        allowEndOfDay && h == 24 && m == 0 -> 1440
        else -> null
    }
}

internal object AutoColonTimeTransformation : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): TransformedText {
        val raw = text.text.filter(Char::isDigit).take(4)
        val shown = if (raw.length >= 2) raw.take(2) + ":" + raw.drop(2) else raw
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = if (offset <= 2 || raw.length < 2) offset else offset + 1
            override fun transformedToOriginal(offset: Int): Int = if (offset <= 2 || raw.length < 2) offset else offset - 1
        }
        return TransformedText(androidx.compose.ui.text.AnnotatedString(shown), mapping)
    }
}
fun number(value:Double):String=if(value%1.0==0.0)value.toLong().toString()else String.format(java.util.Locale.ROOT,"%.2f",value).trimEnd('0').trimEnd('.')

fun entityId(value:Any?):Long?=when(value){is SubjectEntity->value.id;is LessonEntity->value.id;is HomeworkEntity->value.id;is GradeEntity->value.id;is NoteEntity->value.id;else->null}
fun editorKey(request:EditRequest):String = request.type+":"+request.recordId
