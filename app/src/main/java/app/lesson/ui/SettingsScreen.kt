package app.lesson.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import java.text.Normalizer
import java.util.Locale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lesson.data.TemporaryBellOverrideEntity
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun SettingsScreen(
    p: Preferences,
    onChange: (Preferences) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    canRecover: Boolean,
    onRecover: () -> Unit,
    dndAccessGranted: Boolean = false,
    onRequestDndAccess: () -> Unit = {},
    onRequestPreciseSchedule: () -> Unit = {},
    temporaryBellOverrides: List<TemporaryBellOverrideEntity> = emptyList(),
    onSetTemporaryBellOverrideRange: (Long, Int, Int, Int) -> Unit = { _, _, _, _ -> },
    onDeleteTemporaryBellOverride: (Long) -> Unit = {},
    hasTimetableData: Boolean = true,
    onOpenHomeWidgets: () -> Unit = {},
    onOpenAiProvider: () -> Unit = {},
    onReplayGuide: () -> Unit = {},
    onOpenUpdates: () -> Unit = {},
    onSaveProfile: (String, String) -> Unit = { name, schoolClass -> onChange(p.copy(studentName = name, schoolClass = schoolClass)) },
    onOpenTimetable: (() -> Unit)? = null,
) {
    val w=LocalWords.current
    val uriHandler = LocalUriHandler.current
    var supportLinkFailed by remember { mutableStateOf(false) }
    var shortStartDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var shortRangeDays by rememberSaveable { mutableIntStateOf(1) }
    var shortLessonMinutes by rememberSaveable { mutableStateOf("35") }
    var shortBreakMinutes by rememberSaveable { mutableStateOf("5") }
    var chooseShortStart by rememberSaveable { mutableStateOf(false) }
    var editAccentColor by rememberSaveable { mutableStateOf(false) }
    var accentHex by rememberSaveable { mutableStateOf(p.customAccentColor?.let { "%06X".format(0xFFFFFF and it) } ?: "73D7C8") }
    val parsedAccent = parseAccentHex(accentHex)
    var nameDraft by rememberSaveable(p.studentName) { mutableStateOf(p.studentName) }
    var classDraft by rememberSaveable(p.schoolClass) { mutableStateOf(p.schoolClass) }
    var query by rememberSaveable { mutableStateOf("") }
    val sections = listOf(
        SettingsCategory(w.t("Profile", "Профиль", "Profil"), w.t("Name, class, grading scale, guided tour", "Имя, класс, шкала оценок, обучение", "Nume, clasă, scara notelor, ghid"), SettingsSymbol.Profile),
        SettingsCategory(w.t("Appearance", "Оформление", "Aspect"), w.t("Theme, accent colour, wallpaper", "Тема, цвет акцента, обои", "Temă, culoare, fundal"), SettingsSymbol.Appearance),
        SettingsCategory(w.t("Motion and touch", "Движение и касания", "Mișcare și atingere"), w.t("Animations, vibration, lesson gesture", "Анимации, вибрация, свайпы и быстрый доступ к уроку", "Animații, vibrații, gestul lecției"), SettingsSymbol.Touch),
        SettingsCategory(w.t("Home screen", "Главный экран", "Ecran principal"), w.t("Widgets, timetable, assignments", "Виджеты, расписание, задания", "Widgeturi, orar, teme"), SettingsSymbol.Home),
        SettingsCategory(w.t("Notifications", "Уведомления", "Notificări"), w.t("Live Updates, silent mode, alarms", "Live Updates, тихий режим, будильники, не беспокоить", "Live Updates, mod silențios, alarme"), SettingsSymbol.Notifications),
        SettingsCategory(w.t("Timetable", "Расписание", "Orar"), w.t("Temporary hours, shortened lessons and breaks", "Сокращённые уроки, перемены и время звонков", "Ore temporare, lecții scurtate și pauze"), SettingsSymbol.Calendar),
        SettingsCategory(w.t("AI", "ИИ", "AI"), w.t("Models, providers, API keys", "Модели, провайдеры, AI, API ключи, OpenRouter", "Modele, furnizori, chei API"), SettingsSymbol.Intelligence),
        SettingsCategory(w.t("Language", "Язык", "Limbă"), w.t("System, English, Russian, Romanian", "Системный, русский, румынский, английский", "Sistem, română, rusă, engleză"), SettingsSymbol.Language),
        SettingsCategory(w.t("Data and backups", "Данные и резервные копии", "Date și copii"), w.t("Backup, export, import, restore", "Резервная копия, экспорт, импорт, восстановление", "Copie de siguranță, export, import, restaurare"), SettingsSymbol.Backup),
        SettingsCategory(w.t("System access", "Системные разрешения", "Acces sistem"), w.t("Battery, reminders, notification permissions", "Батарея, напоминания, разрешения, уведомления, фон", "Baterie, mementouri, notificări, permisiuni"), SettingsSymbol.Access),
        SettingsCategory(w.t("Updates", "Обновления", "Actualizări"), w.t("Version, GitHub, release notes", "Версия, GitHub, что нового", "Versiune, GitHub, noutăți"), SettingsSymbol.Backup),
        SettingsCategory("Lesson Wear", w.t("Band, Bluetooth, timetable", "Браслет, Bluetooth, расписание", "Brățară, Bluetooth, orar"), SettingsSymbol.Access),
        SettingsCategory(w.t("Support Lesson", "Поддержать Lesson", "Susține Lesson"), w.t("GitHub, star, feedback", "GitHub, звезда, отзыв, поддержка", "GitHub, stea, feedback, susținere"), SettingsSymbol.Profile),
    )
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    fun search(text: String) {
        val next = text.take(100)
        if (next == query) return
        query = next
        scope.launch { scroll.scrollTo(0) }
    }
    SettingsViewport(scroll, search = {
        LessonTextField(
            value = query, onValueChange = ::search,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            label = { Text(w.t("Search settings", "Поиск по настройкам", "Caută în setări")) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = if (query.isNotEmpty()) ({
                LessonIconButton(onClick = { search("") }) {
                    Icon(Icons.Outlined.Clear, w.t("Clear search", "Очистить поиск", "Șterge căutarea"))
                }
            }) else null,
            singleLine = true,
        )
    }) {
        if (sections.none { it.matches(query) }) {
            Text(w.t("No matching settings", "Ничего не найдено", "Nu s-au găsit setări"),
                modifier = Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsGroup(sections[0], query) {
        GradeScalePicker(p.gradeScale) { onChange(p.copy(gradeScale = it)) }
        LessonTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it.take(60) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(w.t("Name", "Имя", "Nume")) },
            singleLine = true
        )
        Spacer(Modifier.height(8.dp))
        LessonTextField(
            value = classDraft,
            onValueChange = { classDraft = it.take(30) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(w.t("Class", "Класс", "Clasa")) },
            supportingText = { Text(w.t("Used to filter class-specific timetable changes", "Для отбора замен своего класса", "Folosit pentru filtrarea schimbărilor clasei tale")) },
            singleLine = true
        )
        LessonButton(
            onClick = {
                nameDraft = nameDraft.trim()
                classDraft = classDraft.trim().uppercase(java.util.Locale.ROOT)
                onSaveProfile(nameDraft, classDraft)
            },
            enabled = nameDraft != p.studentName || classDraft != p.schoolClass,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(w.save) }
        LessonOutlinedButton(onClick = onReplayGuide, modifier = Modifier.fillMaxWidth()) {
            Text(w.t("Show the guided tour", "Показать обучение", "Arată ghidul introductiv"))
        }
        }
        SettingsGroup(sections[1], query) {
        Text(w.t("Theme","Тема","Temă"),color=MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("system" to w.t("System","Системная","Sistem"),"light" to w.t("Light","Светлая","Luminoasă"),"amoled" to "AMOLED").forEach{(key,title)->LessonFilterChip(p.theme==key,{onChange(p.copy(theme=key))},label={Text(title)})}
        }
        Text(w.t("Accent colour","Цвет акцента","Culoare de accent"),color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(top=16.dp,bottom=8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            LessonFilterChip(
                selected = p.customAccentColor == null && p.accent == 0,
                onClick = { onChange(p.copy(accent = 0, customAccentColor = null)) },
                label = { Text(w.t("Auto · system", "Авто · цвета системы", "Auto · culorile sistemului")) }
            )
            LessonFilterChip(
                selected = p.customAccentColor != null,
                onClick = {
                    accentHex = p.customAccentColor?.let { "%06X".format(0xFFFFFF and it) } ?: "73D7C8"
                    editAccentColor = true
                },
                label = { Text(w.t("Custom colour…", "Свой цвет…", "Culoare proprie…")) },
                leadingIcon = if (p.customAccentColor != null) ({ Icon(Icons.Outlined.Check, null) }) else null
            )
        }
        Text(
            w.t(
                "Auto follows your wallpaper palette. Enable Themed icons in Android Wallpaper & style to let the launcher apply its color and shape to Lesson.",
                "Автоцвет следует палитре обоев. Включите «Тематические значки» в Android → Обои и стиль, чтобы система применила к значку Lesson свой цвет и форму.",
                "Auto folosește paleta imaginii de fundal. Activează „Pictograme tematice” în Android → Imagine de fundal și stil pentru ca sistemul să aplice pictogramei Lesson culoarea și forma sa.",
            ),
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(w.t("Presets", "Готовые цвета", "Culori prestabilite"),color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(top=10.dp,bottom=4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            SubjectColors.drop(1).mapIndexed { index, color -> index + 1 to color }.chunked(4).forEach { swatches ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.CenterHorizontally)) {
                    swatches.forEach { (i, swatch) ->
                        val color = swatch
                        val label = when (i) {
                            1 -> w.t("Green", "Зелёный", "Verde")
                            2 -> w.t("Blue", "Голубой", "Albastru")
                            3 -> w.t("Orange", "Оранжевый", "Portocaliu")
                            4 -> w.t("Purple", "Фиолетовый", "Violet")
                            5 -> w.t("Pink", "Розовый", "Roz")
                            else -> w.t("Teal", "Бирюзовый", "Turcoaz")
                        }
                        Box(
                            Modifier.size(48.dp).selectable(p.customAccentColor == null && p.accent == i, onClick = { onChange(p.copy(accent = i, customAccentColor = null)) }, role = Role.RadioButton)
                                .padding(6.dp).background(color, CircleShape)
                                .semantics { contentDescription = label },
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) {
                            if (p.customAccentColor == null && p.accent == i) Icon(Icons.Outlined.Check, null, tint = if (color.luminance() > .46f) Color.Black else Color.White)
                        }
                    }
                }
            }
        }
        if (editAccentColor) LessonDialog(
            onDismissRequest = { editAccentColor = false },
            title = { Text(w.t("Your accent colour", "Свой цвет акцента", "Culoare de accent proprie")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(w.t("Enter a six-digit HEX colour.", "Введите цвет в HEX из шести символов.", "Introdu o culoare HEX din șase caractere."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LessonTextField(
                        value = accentHex,
                        onValueChange = { accentHex = it.filter { ch -> ch.isDigit() || ch.lowercaseChar() in 'a'..'f' }.take(6).uppercase() },
                        label = { Text("HEX") },
                        prefix = { Text("#") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        isError = parsedAccent == null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(28.dp).background(parsedAccent?.let(::Color) ?: MaterialTheme.colorScheme.surfaceVariant, CircleShape))
                        Text(parsedAccent?.let { "#%06X".format(0xFFFFFF and it) } ?: w.t("Enter 6 hex digits", "Нужно 6 HEX-символов", "Introdu 6 caractere HEX"))
                    }
                }
            },
            confirmButton = {
                LessonTextButton(enabled = parsedAccent != null, onClick = {
                    parsedAccent?.let { onChange(p.copy(accent = 0, customAccentColor = it)) }
                    editAccentColor = false
                }) { Text(w.t("Apply", "Применить", "Aplică")) }
            },
            dismissButton = { LessonTextButton(onClick = { editAccentColor = false }) { Text(w.cancel) } }
        )
        }
        SettingsGroup(sections[2], query) {
        SettingsControlRow(headlineContent={Text(w.t("Reduce motion","Меньше движения","Reduce animațiile"))},supportingContent={Text(w.t("Calmer transitions and static effects","Спокойные переходы и статичные эффекты","Tranziții calme și efecte statice"))},trailingContent={LessonSwitch(p.reducedMotion,{onChange(p.copy(reducedMotion=it))},modifier=Modifier.semantics{contentDescription=w.t("Reduce motion","Меньше движения","Reduce animațiile")})}
)
        SettingsControlRow(headlineContent={Text(w.t("Haptic feedback","Тактильная отдача","Feedback haptic"))},trailingContent={LessonSwitch(p.haptics,{onChange(p.copy(haptics=it))},modifier=Modifier.semantics{contentDescription=w.t("Haptic feedback","Тактильная отдача","Feedback haptic")})}
)
        SettingsControlRow(
            headlineContent={Text(w.t("Quick access during an active lesson","Быстрый доступ во время урока","Acces rapid în timpul lecției"))},
            supportingContent={Text(w.t("Three upward swipes in a row on the active lesson card or lesson screen open quick access.", "Три свайпа вверх подряд по карточке текущего урока или экрану урока открывают быстрый доступ.", "Trei glisări în sus consecutiv pe cardul lecției active sau pe ecranul lecției deschid accesul rapid."))},
            trailingContent={LessonSwitch(p.quickLessonGesture,{onChange(p.copy(quickLessonGesture=it))},modifier=Modifier.semantics{contentDescription=w.t("Quick lesson access gesture","Жест быстрого доступа к уроку","Gest de acces rapid la lecție")})}
)
        }
        SettingsGroup(sections[3], query) {
        LessonOutlinedButton(onClick=onOpenHomeWidgets,modifier=Modifier.fillMaxWidth()){Text(w.t("Arrange home screen widgets","Переставить виджеты главного экрана","Reordonează widgeturile ecranului principal"))}
        SettingsControlRow(
            headlineContent={Text(w.t("Show today’s timetable","Показывать расписание на главной","Afișează orarul zilei"))},
            supportingContent={Text(w.t("The active lesson card stays visible.","Карточка текущего урока остаётся на экране.","Cardul lecției curente rămâne vizibil."))},
            trailingContent={LessonSwitch(p.homeTimetable,{enabled->onChange(p.copy(homeTimetable=enabled,homeWidgets=if(enabled)(p.homeWidgets+"schedule").distinct() else p.homeWidgets-"schedule"))},modifier=Modifier.semantics{contentDescription=w.t("Show today’s timetable","Показывать расписание на главной","Afișează orarul zilei")})}
)
        SettingsControlRow(
            headlineContent={Text(w.t("Show assignments","Показывать задания","Afișează temele"))},
            trailingContent={LessonSwitch(p.homeAssignments,{enabled->onChange(p.copy(homeAssignments=enabled,homeWidgets=if(enabled)(p.homeWidgets+"assignments").distinct() else p.homeWidgets-"assignments"))},modifier=Modifier.semantics{contentDescription=w.t("Show assignments","Показывать задания","Afișează temele")})}
)
        SettingsControlRow(
            headlineContent={Text(w.t("Show assignments first","Показывать задания выше расписания","Afișează temele înaintea orarului"))},
            supportingContent={Text(w.t("Choose the order of the two Home screen sections.","Измените порядок двух блоков на главном экране.","Alege ordinea celor două secțiuni de pe ecranul principal."))},
            trailingContent={LessonSwitch(p.homeAssignmentsFirst,{onChange(p.copy(homeAssignmentsFirst=it))},modifier=Modifier.semantics{contentDescription=w.t("Show assignments first","Показывать задания выше расписания","Afișează temele înaintea orarului")})}
)
        }
        SettingsGroup(sections[4], query) {
        SettingsControlRow(
            headlineContent={Text(w.t("Silence during lessons","Тихий режим на уроках","Liniște în timpul lecțiilor"))},
            supportingContent={Text(w.t("Silences calls and notifications during class; alarms remain available.", "Во время урока приглушает звонки и уведомления; будильники остаются доступны.", "Reduce la tăcere apelurile și notificările în timpul orei; alarmele rămân active."))},
            trailingContent={LessonSwitch(p.silenceDuringLessons,{enabled ->
                onChange(p.copy(silenceDuringLessons=enabled))
                if (enabled && !dndAccessGranted) onRequestDndAccess()
            },modifier=Modifier.semantics{contentDescription=w.t("Silence during lessons","Тихий режим на уроках","Liniște în timpul lecțiilor")})}
)
        if (p.silenceDuringLessons && !dndAccessGranted) {
            Text(w.t("Allow Do Not Disturb access so Lesson can silence interruptions during class.", "Разрешите доступ «Не беспокоить», чтобы приглушать уведомления во время урока.", "Permite accesul Nu deranja pentru a reduce notificările în timpul orei."), style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            LessonOutlinedButton(onClick=onRequestDndAccess,modifier=Modifier.fillMaxWidth()){Text(w.t("Grant Do Not Disturb access","Разрешить режим «Не беспокоить»","Permite accesul Nu deranja"))}
        }
        val todayEpoch = LocalDate.now().toEpochDay()
        val isSickToday = todayEpoch in p.awayDays
        SettingsControlRow(
            headlineContent = { Text(w.t("Pause lessons today", "Я болею сегодня", "Pauză de la lecții azi")) },
            supportingContent = { Text(w.t("Pause lesson focus, Live Updates and lesson quieting until you recover.", "Приостановить режим урока, Live Updates и тихий режим до выздоровления.", "Oprește modul lecție, Live Updates și silențierea până te însănătoșești.")) },
            trailingContent = {
                LessonSwitch(
                    checked = isSickToday,
                    onCheckedChange = { enabled -> onChange(p.copy(awayDays = if (enabled) p.awayDays + todayEpoch else p.awayDays - todayEpoch)) },
                    modifier = Modifier.semantics { contentDescription = w.t("Pause lessons today", "Я болею сегодня", "Pauză de la lecții azi") }
                )
            }
)

        Text(w.t("Lesson schedules only the next class boundary. Android's countdown keeps ticking without a background service; if exact alarms are unavailable, the system may delay the update to save battery.", "Lesson ставит сигнал только на ближайшую границу урока. Секундомер Android продолжает идти без фонового сервиса; без точных будильников система может задержать обновление ради экономии батареи.", "Lesson programează doar următoarea limită a lecției. Cronometrul Android continuă fără serviciu în fundal; fără alarme exacte, sistemul poate întârzia actualizarea pentru a economisi bateria."), color=MaterialTheme.colorScheme.onSurfaceVariant, style=MaterialTheme.typography.bodySmall)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            LessonOutlinedButton(onClick=onRequestPreciseSchedule, modifier=Modifier.fillMaxWidth()) {
                Text(w.t("Allow precise schedule updates", "Разрешить точные обновления расписания", "Permite actualizări precise ale orarului"))
            }
        }
        }
        SettingsGroup(sections[5], query) {
        Text(w.t("Choose one day, one week or two weeks. Existing lesson entries are kept; the bell times are recalculated for these dates only.", "Выберите один день, неделю или две. Существующие уроки сохранятся, а время звонков пересчитается только на выбранные даты.", "Alege o zi, o săptămână sau două. Lecțiile existente rămân; orele se recalculează doar pentru datele selectate."), color=MaterialTheme.colorScheme.onSurfaceVariant, style=MaterialTheme.typography.bodySmall)
        LessonOutlinedButton(onClick={chooseShortStart=true}, modifier=Modifier.fillMaxWidth()) {
            Text(w.t("Starts: ", "Начало: ", "Începe: ") + LocalDate.ofEpochDay(shortStartDay))
        }
        if (chooseShortStart) LessonCalendar(LocalDate.ofEpochDay(shortStartDay), LocalDate.now(),
            onDismiss = { chooseShortStart = false }) {
            shortStartDay = it
            chooseShortStart = false
        }
        Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
            listOf(1 to w.t("1 day","1 день","1 zi"),7 to w.t("1 week","1 неделя","1 săptămână"),14 to w.t("2 weeks","2 недели","2 săptămâni")).forEach { (count,label) ->
                Row(
                    Modifier.fillMaxWidth().testTag("short-range-$count-days")
                        .selectable(selected=shortRangeDays==count,onClick={shortRangeDays=count},role=Role.RadioButton)
                        .padding(vertical=3.dp),
                    verticalAlignment=androidx.compose.ui.Alignment.CenterVertically
                ) {
                    LessonRadioButton(selected=shortRangeDays==count,onClick=null)
                    Text(label,modifier=Modifier.padding(start=8.dp))
                }
            }
        }
        AdaptiveSettingsPair {
            LessonTextField(value=shortLessonMinutes,onValueChange={shortLessonMinutes=it.filter(Char::isDigit).take(3)},modifier=Modifier.weight(1f),singleLine=true,label={Text(w.t("Lesson min","Урок, мин","Lecție, min"))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            LessonTextField(value=shortBreakMinutes,onValueChange={shortBreakMinutes=it.filter(Char::isDigit).take(3)},modifier=Modifier.weight(1f),singleLine=true,label={Text(w.t("Break min","Перемена, мин","Pauză, min"))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        }
        val lessonValue = shortLessonMinutes.toIntOrNull()
        val breakValue = shortBreakMinutes.toIntOrNull()
        LessonButton(onClick={if(lessonValue!=null&&breakValue!=null)onSetTemporaryBellOverrideRange(shortStartDay,shortRangeDays,lessonValue,breakValue)},enabled=lessonValue!=null&&lessonValue in 1..180&&breakValue!=null&&breakValue in 0..120,modifier=Modifier.fillMaxWidth()) {
            Text(w.t("Apply temporary bells", "Применить сокращённые звонки", "Aplică orarul scurtat"))
        }
        temporaryBellOverrides.sortedBy { it.epochDay }.forEach { override ->
            SettingsControlRow(
                headlineContent={Text(LocalDate.ofEpochDay(override.epochDay).toString())},
                supportingContent={Text(w.t("${override.lessonMinutes} min lessons · ${override.breakMinutes} min breaks", "Уроки ${override.lessonMinutes} мин · перемены ${override.breakMinutes} мин", "Lecții ${override.lessonMinutes} min · pauze ${override.breakMinutes} min"))},
                trailingContent={LessonIconButton(onClick={onDeleteTemporaryBellOverride(override.epochDay)}){Icon(Icons.Outlined.Delete,w.t("Remove","Удалить","Șterge"))}}
)
        }
        }
        SettingsGroup(sections[6], query) {
        LessonOutlinedButton(onClick=onOpenAiProvider,modifier=Modifier.fillMaxWidth()){Text(w.t("AI providers and API keys","AI-провайдеры и API-ключи","Furnizori AI și chei API"))}
        }
        SettingsGroup(sections[7], query) {
        listOf("system" to w.t("Follow system","Как в системе","Limba sistemului"),"ru" to "Русский","ro" to "Română","en" to "English").forEach{(key,title)->
            Row(Modifier.fillMaxWidth().selectable(p.language==key,onClick={onChange(p.copy(language=key))},role=Role.RadioButton).padding(vertical=6.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){LessonRadioButton(p.language==key,null);Text(title,modifier=Modifier.padding(start=12.dp))}
        }
        }
        SettingsGroup(sections[8], query) {
        Text(w.t(
            "Before uninstalling, save a password-protected backup to Files or Drive. It includes your profile, chats and API keys. After reinstalling, open this file from Restore backup.",
            "Перед удалением сохрани копию с паролем в «Файлы» или на Диск. В ней будут профиль, чаты и API-ключи. После установки выбери этот файл через «Восстановить копию».",
            "Înainte de dezinstalare, salvează o copie cu parolă în Fișiere sau Drive. Include profilul, conversațiile și cheile API. După reinstalare, selectează fișierul din Restabilește copia.",
        ), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp));LessonOutlinedButton(onClick=onExport,modifier=Modifier.fillMaxWidth()){Icon(Icons.Outlined.FileUpload,null);Spacer(Modifier.width(8.dp));Text(w.t("Export backup","Сохранить резервную копию","Exportă copia de siguranță"))}
        LessonOutlinedButton(onClick=onImport,modifier=Modifier.fillMaxWidth()){Icon(Icons.Outlined.FileDownload,null);Spacer(Modifier.width(8.dp));Text(w.t("Restore backup","Восстановить копию","Restabilește copia"))}
        LessonOutlinedButton(onClick=onRecover,enabled=canRecover,modifier=Modifier.fillMaxWidth()){Text(w.t("Undo school data restore","Отменить восстановление учебных данных","Anulează restaurarea datelor școlare"))}
        }
        SettingsGroup(sections[9], query) {
            app.lesson.system.SystemSettings(hasTimetableData)
        }
        SettingsGroup(sections[11], query) { WearScheduleSettings(onOpenTimetable = onOpenTimetable) }
        SettingsGroup(sections[10], query) {
            Text("Lesson ${app.lesson.BuildConfig.VERSION_NAME}")
            LessonOutlinedButton(onClick = onOpenUpdates, modifier = Modifier.fillMaxWidth()) {
                Text(w.t("Check updates and view release notes", "Проверить обновления и посмотреть, что нового", "Verifică actualizările și vezi noutățile"))
            }
        }
        SettingsGroup(sections[12], query) {
            Text(w.t("Star the project or share feedback on GitHub.", "Поставь звезду проекту или поделись отзывом на GitHub.", "Acordă o stea proiectului sau trimite feedback pe GitHub."))
            LessonOutlinedButton(
                onClick = {
                    supportLinkFailed = runCatching {
                        uriHandler.openUri("https://github.com/bunster1488-dev/Lesson#support")
                    }.isFailure
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.FavoriteBorder, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(w.t("Open on GitHub", "Открыть на GitHub", "Deschide pe GitHub"))
            }
            if (supportLinkFailed) {
                Text(
                    w.t("Could not open GitHub.", "Не удалось открыть GitHub.", "GitHub nu a putut fi deschis."),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

// LessonApp already applies Scaffold's system bars and hides the dock on this page.
internal fun settingsKeyboardInset(ime: WindowInsets, scaffold: WindowInsets) =
    ime.only(WindowInsetsSides.Bottom).exclude(scaffold)

internal fun settingsPinSearch(height: Dp, fontScale: Float): Boolean =
    height >= 88.dp + 88.dp * fontScale.coerceAtLeast(1f)

@Composable
private fun SettingsViewport(scroll: ScrollState, search: @Composable () -> Unit, content: @Composable () -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .windowInsetsPadding(settingsKeyboardInset(WindowInsets.ime, ScaffoldDefaults.contentWindowInsets))
            .padding(horizontal = 20.dp),
    ) {
        // A pinned label, edit box and the last multiline action must fit together.
        // Otherwise scroll the search field too, without nesting two scrolling columns.
        val pinned = settingsPinSearch(maxHeight, LocalDensity.current.fontScale)
        val page = if (pinned) Modifier.fillMaxSize() else Modifier.fillMaxSize().verticalScroll(scroll)
        Column(page) {
            search()
            val body = if (pinned) Modifier.weight(1f).verticalScroll(scroll) else Modifier
            Column(body.fillMaxWidth().padding(bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                content()
            }
        }
    }
}

private val SettingsPairGap = 10.dp

internal fun settingsPairColumns(width: Dp, fontScale: Float): Int {
    // Each field label has two 12 dp insets. Scale the text budget, not the insets.
    val field = 24.dp + 92.dp * fontScale.coerceAtLeast(1f)
    return if (width >= field * 2 + SettingsPairGap) 2 else 1
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdaptiveSettingsPair(content: @Composable FlowRowScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            maxItemsInEachRow = settingsPairColumns(maxWidth, LocalDensity.current.fontScale),
            horizontalArrangement = Arrangement.spacedBy(SettingsPairGap),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

private data class SettingsCategory(val title: String, val keywords: String, val icon: SettingsSymbol) {
    fun matches(query: String): Boolean {
        fun normalize(text: String) = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        val indexed = normalize("$title $keywords")
        return normalize(query).split(Regex("""\s+""")).filter { it.isNotBlank() }.all { it in indexed }
    }
}

@Composable
private fun SettingsControlRow(
    headlineContent: @Composable () -> Unit,
    trailingContent: @Composable () -> Unit,
    supportingContent: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge, headlineContent)
            if (supportingContent != null) CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                ProvideTextStyle(MaterialTheme.typography.bodySmall, supportingContent)
            }
        }
        trailingContent()
    }
}

@Composable
private fun SettingsGroup(category: SettingsCategory, query: String, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (!category.matches(query)) return
    val searching = query.isNotBlank()
    val visible = expanded || searching
    val reduced = LocalLessonReducedMotion.current
    val iconProgress = animateFloatAsState(
        if (visible) 1f else 0f,
        if (reduced) snap() else spring(dampingRatio = .63f, stiffness = 360f),
        label = "settings-icon",
    )
    val bodyProgress = animateFloatAsState(
        if (visible) 1f else 0f,
        if (reduced) snap() else tween(360, easing = LinearOutSlowInEasing),
        label = "settings-glass",
    )
    val scheme = MaterialTheme.colorScheme
    val w = LocalWords.current
    val slideDistance = with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.roundToPx() }
    Surface(
        shape = lessonTabShape(20.dp),
        color = if (visible) scheme.surfaceContainer else scheme.background,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().graphiteScrollReveal()
                    .semantics { stateDescription = if (visible) w.t("Expanded", "Развёрнуто", "Extins") else w.t("Collapsed", "Свёрнуто", "Restrâns") }
                    .clickable(enabled = !searching, role = Role.Button) { expanded = !expanded }
                    .heightIn(min = 60.dp).padding(horizontal = 10.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = lessonTabShape(12.dp),
                    color = if (visible) scheme.primaryContainer else scheme.surfaceContainer,
                    modifier = Modifier.graphiteVeil(scheme.onSurface) { iconProgress.value * .06f },
                ) {
                    Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                        SettingsGlyph(category.icon, if (visible) scheme.onPrimaryContainer else scheme.onSurfaceVariant) {
                            if (reduced) 0f else iconProgress.value
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(category.title, style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                    Text(category.keywords, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                if (!searching) Icon(
                    Icons.Outlined.ExpandMore, contentDescription = null, tint = scheme.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { rotationZ = 180f * iconProgress.value },
                )
            }
            AnimatedVisibility(
                visible = visible,
                enter = if (reduced) EnterTransition.None else expandVertically(tween(290, easing = LinearOutSlowInEasing)) +
                    slideInVertically(tween(310, easing = LinearOutSlowInEasing)) { -it.coerceAtMost(slideDistance) },
                exit = if (reduced) ExitTransition.None else shrinkVertically(tween(240, easing = FastOutSlowInEasing)),
            ) {
                Column(Modifier.fillMaxWidth().graphiteVeil(scheme.surfaceContainerHighest, vertical = true) {
                    if (reduced) 0f else (1f - bodyProgress.value) * .67f
                }) {
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = .55f))
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        content()
                    }
                }
            }
            if (!visible) HorizontalDivider(
                modifier = Modifier.padding(start = 58.dp, end = 10.dp),
                color = scheme.outlineVariant.copy(alpha = .6f),
            )
        }
    }
}

private fun parseAccentHex(value: String): Int? = value
    .trim().removePrefix("#").takeIf { it.length == 6 && it.all { ch -> ch.isDigit() || ch.lowercaseChar() in 'a'..'f' } }
    ?.let { runCatching { (0xFF000000L or it.toLong(16)).toInt() }.getOrNull() }
