package app.lesson.ui

import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lesson.data.TemporaryBellOverrideEntity
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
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
    onSyncWatch: () -> Unit = {}
) {
    val w=LocalWords.current
    var shortStartDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var shortRangeDays by rememberSaveable { mutableIntStateOf(1) }
    var shortLessonMinutes by rememberSaveable { mutableStateOf("35") }
    var shortBreakMinutes by rememberSaveable { mutableStateOf("5") }
    var chooseShortStart by rememberSaveable { mutableStateOf(false) }
    var editAccentColor by rememberSaveable { mutableStateOf(false) }
    var accentHex by rememberSaveable { mutableStateOf(p.customAccentColor?.let { "%06X".format(0xFFFFFF and it) } ?: "73D7C8") }
    val parsedAccent = parseAccentHex(accentHex)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=24.dp).padding(bottom=40.dp)) {
        SectionTitle(w.t("Your profile", "Профиль", "Profilul tău"))
        OutlinedTextField(
            value = p.studentName,
            onValueChange = { onChange(p.copy(studentName = it.take(60))) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(w.t("Name", "Имя", "Nume")) },
            singleLine = true
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = p.schoolClass,
            onValueChange = { onChange(p.copy(schoolClass = it.take(30))) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(w.t("Class", "Класс", "Clasa")) },
            supportingText = { Text(w.t("Used to filter class-specific timetable changes", "Для отбора замен своего класса", "Folosit pentru filtrarea schimbărilor clasei tale")) },
            singleLine = true
        )
        LessonOutlinedButton(onClick = onReplayGuide, modifier = Modifier.fillMaxWidth()) {
            Text(w.t("Show the guided tour", "Показать обучение", "Arată ghidul introductiv"))
        }
        SectionTitle(w.t("Lesson on your watch", "Подключение часов", "Conectarea ceasului"))
        Text(
            w.t(
                "Pair the band in Mi Fitness; Lesson uses Xiaomi XMS for phone-to-watch data. Installing the Lesson RPK is a separate step. Keep Mi Fitness connected, open Lesson on both devices, then tap Sync and approve the interconnect prompt.",
                "Сопрягите браслет в Mi Fitness: Lesson передаёт данные через Xiaomi XMS. Установка RPK Lesson — отдельный шаг. Оставьте Mi Fitness подключённым, откройте Lesson на телефоне и браслете, нажмите «Синхронизировать» и разрешите запрос interconnect.",
                "Asociază brățara în Mi Fitness; Lesson folosește Xiaomi XMS pentru transferul telefon-ceas. Instalarea RPK-ului Lesson este un pas separat. Lasă Mi Fitness conectat, deschide Lesson pe ambele dispozitive, apasă Sincronizează și aprobă solicitarea interconnect."
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        LessonOutlinedButton(onClick = onSyncWatch, modifier = Modifier.fillMaxWidth()) {
            Text(w.t("Connect / retry watch sync", "Подключить / повторить синхронизацию часов", "Conectează / reîncearcă sincronizarea ceasului"))
        }
        Spacer(Modifier.height(16.dp))
        SectionTitle(w.t("Appearance","Оформление","Aspect"))
        Text(w.t("Theme","Тема","Temă"),color=MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("system" to w.t("System","Системная","Sistem"),"light" to w.t("Light","Светлая","Luminoasă"),"amoled" to "AMOLED").forEach{(key,title)->FilterChip(p.theme==key,{onChange(p.copy(theme=key))},label={Text(title)})}
        }
        Text(w.t("Accent colour","Цвет акцента","Culoare de accent"),color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(top=16.dp,bottom=8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = p.customAccentColor == null && p.accent == 0,
                onClick = { onChange(p.copy(accent = 0, customAccentColor = null)) },
                label = { Text(w.t("Auto · system", "Авто · цвета системы", "Auto · culorile sistemului")) }
            )
            FilterChip(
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
        if (editAccentColor) AlertDialog(
            onDismissRequest = { editAccentColor = false },
            title = { Text(w.t("Your accent colour", "Свой цвет акцента", "Culoare de accent proprie")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(w.t("Enter a six-digit HEX colour.", "Введите цвет в HEX из шести символов.", "Introdu o culoare HEX din șase caractere."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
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
        ListItem(headlineContent={Text(w.t("Reduce motion","Меньше движения","Reduce animațiile"))},supportingContent={Text(w.t("Calmer transitions and static effects","Спокойные переходы и статичные эффекты","Tranziții calme și efecte statice"))},trailingContent={LessonSwitch(p.reducedMotion,{onChange(p.copy(reducedMotion=it))},modifier=Modifier.semantics{contentDescription=w.t("Reduce motion","Меньше движения","Reduce animațiile")})},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
        ListItem(headlineContent={Text(w.t("Haptic feedback","Тактильная отдача","Feedback haptic"))},trailingContent={LessonSwitch(p.haptics,{onChange(p.copy(haptics=it))},modifier=Modifier.semantics{contentDescription=w.t("Haptic feedback","Тактильная отдача","Feedback haptic")})},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
        ListItem(
            headlineContent={Text(w.t("Quick access during an active lesson","Быстрый доступ во время урока","Acces rapid în timpul lecției"))},
            supportingContent={Text(w.t("Three upward swipes within 3 seconds during an active lesson open quick access.", "Три свайпа вверх за 3 секунды во время урока открывают быстрый доступ.", "Trei glisări în sus în 3 secunde, în timpul lecției, deschid accesul rapid."))},
            trailingContent={LessonSwitch(p.quickLessonGesture,{onChange(p.copy(quickLessonGesture=it))},modifier=Modifier.semantics{contentDescription=w.t("Quick lesson access gesture","Жест быстрого доступа к уроку","Gest de acces rapid la lecție")})},
            colors=ListItemDefaults.colors(containerColor=Color.Transparent)
        )
        ListItem(
            headlineContent={Text(w.t("Silence during lessons","Тихий режим на уроках","Liniște în timpul lecțiilor"))},
            supportingContent={Text(w.t("Silences calls and notifications during class; alarms remain available.", "Во время урока приглушает звонки и уведомления; будильники остаются доступны.", "Reduce la tăcere apelurile și notificările în timpul orei; alarmele rămân active."))},
            trailingContent={LessonSwitch(p.silenceDuringLessons,{enabled ->
                onChange(p.copy(silenceDuringLessons=enabled))
                if (enabled && !dndAccessGranted) onRequestDndAccess()
            },modifier=Modifier.semantics{contentDescription=w.t("Silence during lessons","Тихий режим на уроках","Liniște în timpul lecțiilor")})},
            colors=ListItemDefaults.colors(containerColor=Color.Transparent)
        )
        if (p.silenceDuringLessons && !dndAccessGranted) {
            Text(w.t("Allow Do Not Disturb access so Lesson can silence interruptions during class.", "Разрешите доступ «Не беспокоить», чтобы приглушать уведомления во время урока.", "Permite accesul Nu deranja pentru a reduce notificările în timpul orei."), style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            LessonOutlinedButton(onClick=onRequestDndAccess,modifier=Modifier.fillMaxWidth()){Text(w.t("Grant Do Not Disturb access","Разрешить режим «Не беспокоить»","Permite accesul Nu deranja"))}
        }
        val todayEpoch = LocalDate.now().toEpochDay()
        val isSickToday = todayEpoch in p.awayDays
        ListItem(
            headlineContent = { Text(w.t("Pause lessons today", "Я болею сегодня", "Pauză de la lecții azi")) },
            supportingContent = { Text(w.t("Pause lesson focus, Live Updates and lesson quieting until you recover.", "Приостановить режим урока, Live Updates и тихий режим до выздоровления.", "Oprește modul lecție, Live Updates și silențierea până te însănătoșești.")) },
            trailingContent = {
                LessonSwitch(
                    checked = isSickToday,
                    onCheckedChange = { enabled -> onChange(p.copy(awayDays = if (enabled) p.awayDays + todayEpoch else p.awayDays - todayEpoch)) },
                    modifier = Modifier.semantics { contentDescription = w.t("Pause lessons today", "Я болею сегодня", "Pauză de la lecții azi") }
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
        SectionTitle(w.t("Home screen","Главный экран","Ecran principal"))
        LessonOutlinedButton(onClick=onOpenHomeWidgets,modifier=Modifier.fillMaxWidth()){Text(w.t("Arrange home screen widgets","Переставить виджеты главного экрана","Reordonează widgeturile ecranului principal"))}
        ListItem(
            headlineContent={Text(w.t("Show today’s timetable","Показывать расписание на главной","Afișează orarul zilei"))},
            supportingContent={Text(w.t("The active lesson card stays visible.","Карточка текущего урока остаётся на экране.","Cardul lecției curente rămâne vizibil."))},
            trailingContent={LessonSwitch(p.homeTimetable,{enabled->onChange(p.copy(homeTimetable=enabled,homeWidgets=if(enabled)(p.homeWidgets+"schedule").distinct() else p.homeWidgets-"schedule"))},modifier=Modifier.semantics{contentDescription=w.t("Show today’s timetable","Показывать расписание на главной","Afișează orarul zilei")})},
            colors=ListItemDefaults.colors(containerColor=Color.Transparent)
        )
        ListItem(
            headlineContent={Text(w.t("Show assignments","Показывать задания","Afișează temele"))},
            trailingContent={LessonSwitch(p.homeAssignments,{enabled->onChange(p.copy(homeAssignments=enabled,homeWidgets=if(enabled)(p.homeWidgets+"assignments").distinct() else p.homeWidgets-"assignments"))},modifier=Modifier.semantics{contentDescription=w.t("Show assignments","Показывать задания","Afișează temele")})},
            colors=ListItemDefaults.colors(containerColor=Color.Transparent)
        )
        ListItem(
            headlineContent={Text(w.t("Show assignments first","Показывать задания выше расписания","Afișează temele înaintea orarului"))},
            supportingContent={Text(w.t("Choose the order of the two Home screen sections.","Измените порядок двух блоков на главном экране.","Alege ordinea celor două secțiuni de pe ecranul principal."))},
            trailingContent={LessonSwitch(p.homeAssignmentsFirst,{onChange(p.copy(homeAssignmentsFirst=it))},modifier=Modifier.semantics{contentDescription=w.t("Show assignments first","Показывать задания выше расписания","Afișează temele înaintea orarului")})},
            colors=ListItemDefaults.colors(containerColor=Color.Transparent)
        )
        SectionTitle(w.t("Background Live Updates", "Фоновые Live Updates", "Live Updates în fundal"))
        LessonOutlinedButton(onClick=onOpenAiProvider,modifier=Modifier.fillMaxWidth()){Text(w.t("AI providers and API keys","AI-провайдеры и API-ключи","Furnizori AI și chei API"))}
        Text(w.t("Lesson schedules only the next class boundary. Android's countdown keeps ticking without a background service; if exact alarms are unavailable, the system may delay the update to save battery.", "Lesson ставит сигнал только на ближайшую границу урока. Секундомер Android продолжает идти без фонового сервиса; без точных будильников система может задержать обновление ради экономии батареи.", "Lesson programează doar următoarea limită a lecției. Cronometrul Android continuă fără serviciu în fundal; fără alarme exacte, sistemul poate întârzia actualizarea pentru a economisi bateria."), color=MaterialTheme.colorScheme.onSurfaceVariant, style=MaterialTheme.typography.bodySmall)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            LessonOutlinedButton(onClick=onRequestPreciseSchedule, modifier=Modifier.fillMaxWidth()) {
                Text(w.t("Allow precise schedule updates", "Разрешить точные обновления расписания", "Permite actualizări precise ale orarului"))
            }
        }
        SectionTitle(w.t("One-off shortened timetable", "Разовое сокращённое расписание", "Orar scurtat temporar"))
        Text(w.t("Choose one day, one week or two weeks. Existing lesson entries are kept; the bell times are recalculated for these dates only.", "Выберите один день, неделю или две. Существующие уроки сохранятся, а время звонков пересчитается только на выбранные даты.", "Alege o zi, o săptămână sau două. Lecțiile existente rămân; orele se recalculează doar pentru datele selectate."), color=MaterialTheme.colorScheme.onSurfaceVariant, style=MaterialTheme.typography.bodySmall)
        LessonOutlinedButton(onClick={chooseShortStart=true}, modifier=Modifier.fillMaxWidth()) {
            Text(w.t("Starts: ", "Начало: ", "Începe: ") + LocalDate.ofEpochDay(shortStartDay))
        }
        if (chooseShortStart) {
            val picker = rememberDatePickerState(initialSelectedDateMillis = shortStartDay * 86_400_000L)
            DatePickerDialog(
                onDismissRequest = { chooseShortStart = false },
                confirmButton = { LessonTextButton(onClick={picker.selectedDateMillis?.let{shortStartDay=Math.floorDiv(it,86_400_000L)};chooseShortStart=false}) { Text(w.save) } },
                dismissButton = { LessonTextButton(onClick={chooseShortStart=false}) { Text(w.cancel) } }
            ) { DatePicker(picker) }
        }
        Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
            listOf(1 to w.t("1 day","1 день","1 zi"),7 to w.t("1 week","1 неделя","1 săptămână"),14 to w.t("2 weeks","2 недели","2 săptămâni")).forEach { (count,label) ->
                Row(
                    Modifier.fillMaxWidth().testTag("short-range-$count-days")
                        .selectable(selected=shortRangeDays==count,onClick={shortRangeDays=count},role=Role.RadioButton)
                        .padding(vertical=3.dp),
                    verticalAlignment=androidx.compose.ui.Alignment.CenterVertically
                ) {
                    RadioButton(selected=shortRangeDays==count,onClick=null)
                    Text(label,modifier=Modifier.padding(start=8.dp))
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(value=shortLessonMinutes,onValueChange={shortLessonMinutes=it.filter(Char::isDigit).take(3)},modifier=Modifier.weight(1f),singleLine=true,label={Text(w.t("Lesson min","Урок, мин","Lecție, min"))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            OutlinedTextField(value=shortBreakMinutes,onValueChange={shortBreakMinutes=it.filter(Char::isDigit).take(3)},modifier=Modifier.weight(1f),singleLine=true,label={Text(w.t("Break min","Перемена, мин","Pauză, min"))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        }
        val lessonValue = shortLessonMinutes.toIntOrNull()
        val breakValue = shortBreakMinutes.toIntOrNull()
        LessonButton(onClick={if(lessonValue!=null&&breakValue!=null)onSetTemporaryBellOverrideRange(shortStartDay,shortRangeDays,lessonValue,breakValue)},enabled=lessonValue!=null&&lessonValue in 1..180&&breakValue!=null&&breakValue in 0..120,modifier=Modifier.fillMaxWidth()) {
            Text(w.t("Apply temporary bells", "Применить сокращённые звонки", "Aplică orarul scurtat"))
        }
        temporaryBellOverrides.sortedBy { it.epochDay }.forEach { override ->
            ListItem(
                headlineContent={Text(LocalDate.ofEpochDay(override.epochDay).toString())},
                supportingContent={Text(w.t("${override.lessonMinutes} min lessons · ${override.breakMinutes} min breaks", "Уроки ${override.lessonMinutes} мин · перемены ${override.breakMinutes} мин", "Lecții ${override.lessonMinutes} min · pauze ${override.breakMinutes} min"))},
                trailingContent={LessonIconButton(onClick={onDeleteTemporaryBellOverride(override.epochDay)}){Icon(Icons.Outlined.Delete,w.t("Remove","Удалить","Șterge"))}},
                colors=ListItemDefaults.colors(containerColor=Color.Transparent)
            )
        }
        SectionTitle(w.t("Language","Язык","Limbă"))
        listOf("system" to w.t("Follow system","Как в системе","Limba sistemului"),"ru" to "Русский","ro" to "Română","en" to "English").forEach{(key,title)->
            Row(Modifier.fillMaxWidth().selectable(p.language==key,onClick={onChange(p.copy(language=key))},role=Role.RadioButton).padding(vertical=6.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){RadioButton(p.language==key,null);Text(title,modifier=Modifier.padding(start=12.dp))}
        }
        SectionTitle(w.t("Your data","Ваши данные","Datele tale"))
        Text(w.t("Everything is stored locally. No analytics, advertising or account. Backup files contain your school data as plain text; store them somewhere private.","Всё хранится локально. Без аналитики, рекламы и регистрации. Резервная копия содержит учебные данные в открытом виде — храните её в надёжном месте.","Totul este stocat local. Fără analiză, reclame sau cont. Copiile conțin datele școlare în text clar; păstrează-le într-un loc privat."),color=MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp));LessonOutlinedButton(onClick=onExport,modifier=Modifier.fillMaxWidth()){Icon(Icons.Outlined.FileUpload,null);Spacer(Modifier.width(8.dp));Text(w.t("Export backup","Сохранить резервную копию","Exportă copia de siguranță"))}
        LessonOutlinedButton(onClick=onImport,modifier=Modifier.fillMaxWidth()){Icon(Icons.Outlined.FileDownload,null);Spacer(Modifier.width(8.dp));Text(w.t("Restore backup","Восстановить копию","Restabilește copia"))}
        LessonOutlinedButton(onClick=onRecover,enabled=canRecover,modifier=Modifier.fillMaxWidth()){Text(w.t("Undo last restore","Отменить восстановление","Anulează ultima restaurare"))}
        app.lesson.system.SystemSettings(hasTimetableData)
        SectionTitle("Lesson")
        Text(w.t("Development build · 0.1.0\nOne app. All features free. Offline first.","Сборка для разработки · 0.1.0\nОдно приложение. Всё бесплатно. Работает офлайн.","Versiune de dezvoltare · 0.1.0\nO singură aplicație. Totul gratuit. Funcționează offline."),color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun parseAccentHex(value: String): Int? = value
    .trim().removePrefix("#").takeIf { it.length == 6 && it.all { ch -> ch.isDigit() || ch.lowercaseChar() in 'a'..'f' } }
    ?.let { runCatching { (0xFF000000L or it.toLong(16)).toInt() }.getOrNull() }
