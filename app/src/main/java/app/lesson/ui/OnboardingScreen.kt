package app.lesson.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private enum class GuidePage { Access, Plan, Lesson, Settings, Appearance, Widgets, Materials, Profile }
private enum class GuidePhase { Intro, Demo, Practice, Done }

@Composable
internal fun LessonOnboardingScreen(
    preferences: Preferences,
    initialName: String,
    initialClass: String,
    onComplete: (name: String, schoolClass: String, theme: String, accent: Int?, gradeScale: Int) -> Unit,
) {
    val w = LocalWords.current
    val reduced = LocalLessonReducedMotion.current
    val scheme = MaterialTheme.colorScheme
    var page by rememberSaveable { mutableStateOf(GuidePage.Access) }
    var name by rememberSaveable { mutableStateOf(initialName) }
    var schoolClass by rememberSaveable { mutableStateOf(initialClass) }
    var theme by rememberSaveable { mutableStateOf(preferences.theme) }
    var accent by rememberSaveable { mutableStateOf<Int?>(null) }
    var phase by rememberSaveable { mutableStateOf(GuidePhase.Intro) }
    var demoStep by rememberSaveable { mutableIntStateOf(0) }
    val cue = remember { Animatable(0f) }

    fun goTo(target: GuidePage) {
        phase = GuidePhase.Intro
        demoStep = 0
        page = target
    }
    var gradeScale by rememberSaveable { mutableIntStateOf(preferences.gradeScale) }
    fun finish() = onComplete(name.trim(), schoolClass.trim().uppercase(w.locale), theme, accent, gradeScale)
    fun advance() {
        val next = GuidePage.entries.getOrNull(page.ordinal + 1)
        if (next == null) finish() else goTo(next)
    }
    BackHandler(enabled = LocalLessonPageActive.current) {
        GuidePage.entries.getOrNull(page.ordinal - 1)?.let(::goTo) ?: finish()
    }
    LaunchedEffect(page, phase, reduced) {
        if (phase != GuidePhase.Demo) return@LaunchedEffect
        val actions = if (page == GuidePage.Lesson) 3 else 2
        repeat(actions) {
            demoStep = it
            cue.snapTo(0f)
            if (!reduced) cue.animateTo(1f, tween(420, easing = LinearOutSlowInEasing))
            delay(if (reduced) 650 else 160)
        }
        demoStep = actions
        delay(320)
        phase = GuidePhase.Practice
    }

    Surface(Modifier.fillMaxSize().imePadding(), color = scheme.background) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Lesson", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(12.dp))
                Text("${page.ordinal + 1} / ${GuidePage.entries.size}", color = scheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                LessonTextButton(onClick = ::finish) { Text(w.t("Skip tour", "Пропустить обучение", "Omite ghidul")) }
            }
            LinearProgressIndicator(
                progress = { (page.ordinal + 1f) / GuidePage.entries.size },
                modifier = Modifier.fillMaxWidth().height(3.dp),
            )
            AnimatedContent(
                targetState = page,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    val sign = if (targetState > initialState) 1 else -1
                    val enter = fadeIn(tween(180))
                    (if (reduced) enter else enter + slideInHorizontally(tween(240)) { sign * it / 12 }) togetherWith fadeOut(tween(110))
                },
                label = "guide-page",
            ) { current ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                ) {
                    Text(guideTitle(current, w), style = MaterialTheme.typography.headlineMedium)
                    Text(guideDescription(current, w), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    when (current) {
                        GuidePage.Access -> GuidePermissions()
                        GuidePage.Profile -> {
                            GradeScalePicker(gradeScale) { gradeScale = it }
                            LessonTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(),
                                label = { Text(w.t("Name", "Имя", "Nume")) }, singleLine = true)
                            LessonTextField(schoolClass, { schoolClass = it.take(30) }, Modifier.fillMaxWidth(),
                                label = { Text(w.t("Class", "Класс", "Clasa")) }, singleLine = true)
                        }
                        else -> GuidePractice(
                            current, if (current == page) phase else GuidePhase.Intro, demoStep, { cue.value }, reduced,
                            preferences, theme, accent, onTheme = { theme = it }, onAccent = { accent = it }, onSuccess = { if (page == current) phase = GuidePhase.Done },
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (page.ordinal > 0) LessonTextButton(onClick = { goTo(GuidePage.entries[page.ordinal - 1]) }) {
                    Text(w.t("Back", "Назад", "Înapoi"))
                }
                if (page != GuidePage.Profile && phase != GuidePhase.Done) LessonTextButton(onClick = ::advance) {
                    Text(w.t("Skip step", "Пропустить шаг", "Omite pasul"))
                }
                Spacer(Modifier.weight(1f))
                val hasPractice = page != GuidePage.Access && page != GuidePage.Profile
                val ready = !hasPractice || phase == GuidePhase.Intro || phase == GuidePhase.Done
                LessonButton(enabled = ready, onClick = {
                    if (hasPractice && phase == GuidePhase.Intro) phase = GuidePhase.Demo else advance()
                }) {
                    Text(when {
                        page == GuidePage.Profile -> w.t("Finish", "Готово", "Gata")
                        else -> w.t("Next", "Далее", "Înainte")
                    })
                }
            }
        }
    }
}

private fun guideTitle(page: GuidePage, w: Words) = when (page) {
    GuidePage.Access -> w.t("Set up reminders", "Настрой уведомления", "Configurează notificările")
    GuidePage.Plan -> w.t("Build your timetable", "Добавь урок в план", "Adaugă o lecție în orar")
    GuidePage.Lesson -> w.t("Try an active lesson", "Попробуй режим урока", "Încearcă modul lecție")
    GuidePage.Settings -> w.t("Find a setting", "Найди нужную настройку", "Găsește o setare")
    GuidePage.Appearance -> w.t("Choose your look", "Выбери оформление", "Alege aspectul")
    GuidePage.Widgets -> w.t("Arrange Home", "Настрой главную", "Aranjează ecranul principal")
    GuidePage.Materials -> w.t("Find study tools", "Найди учебные инструменты", "Găsește instrumentele de studiu")
    GuidePage.Profile -> w.t("Your profile", "Твой профиль", "Profilul tău")
}

private fun guideDescription(page: GuidePage, w: Words) = when (page) {
    GuidePage.Access -> w.t("Android controls reminders, Live Updates and background timing. You can set each one now or later in Settings.", "Android управляет напоминаниями, Live Updates и точностью фонового расписания. Их можно настроить сейчас или позже в настройках.", "Android controlează mementourile, Live Updates și orarul în fundal. Le poți configura acum sau mai târziu.")
    GuidePage.Plan -> w.t("Open Planner and tap Add. This example keeps your real timetable untouched.", "Открой «План» и нажми «Добавить». Это пример с отдельным расписанием.", "Deschide Planificatorul și apasă Adaugă. Exemplul folosește un orar separat.")
    GuidePage.Lesson -> w.t("Swipe up three times in a row anywhere on the lesson preview to open quick access.", "Трижды подряд проведи снизу вверх по экрану пробного урока. Откроются две кнопки быстрого доступа.", "Glisează în sus de trei ori oriunde pe ecranul lecției de probă pentru a deschide accesul rapid.")
    GuidePage.Settings -> w.t("Use search at the top of Settings. Try finding Appearance.", "Строка поиска находится вверху настроек. Попробуй найти «Оформление».", "Folosește căutarea din partea de sus a setărilor. Încearcă să găsești Aspect.")
    GuidePage.Appearance -> w.t("Select the system theme, Light or AMOLED. Lesson can follow the system accent in Settings.", "Выбери системную тему, светлую или AMOLED. Автоцвет можно включить в разделе «Оформление».", "Alege tema sistemului, Luminoasă sau AMOLED. Accentul automat se configurează la Aspect.")
    GuidePage.Widgets -> w.t("Open the widget editor from Home. Choose what stays on your dashboard.", "Открой редактор виджетов с главной. Там можно выбрать, что будет на экране.", "Deschide editorul de widgeturi și alege ce apare pe ecranul principal.")
    GuidePage.Materials -> w.t("From the menu, open the Library to import textbooks, or Planner to scan timetable changes. Try opening the Library.", "Из меню можно открыть «Библиотеку» и импортировать учебник, а в «Плане» — отсканировать замены. Попробуй открыть «Библиотеку».", "Din meniu poți deschide Biblioteca pentru manuale sau Planificatorul pentru a scana schimbări. Încearcă Biblioteca.")
    GuidePage.Profile -> w.t("Set your name and class. Lesson uses your class to match timetable changes.", "Укажи имя и класс. По классу Lesson отбирает подходящие замены.", "Introdu numele și clasa. Lesson folosește clasa pentru a potrivi schimbările de orar.")
}

@Composable
private fun GuidePractice(
    page: GuidePage,
    phase: GuidePhase,
    demoStep: Int,
    cue: () -> Float,
    reduced: Boolean,
    preferences: Preferences,
    theme: String,
    accent: Int?,
    onTheme: (String) -> Unit,
    onAccent: (Int) -> Unit,
    onSuccess: () -> Unit,
) {
    val w = LocalWords.current
    val scheme = MaterialTheme.colorScheme
    var stage by rememberSaveable(page) { mutableIntStateOf(0) }
    var swipes by rememberSaveable(page) { mutableIntStateOf(0) }
    var feedback by rememberSaveable(page) { mutableStateOf(false) }
    var query by rememberSaveable(page) { mutableStateOf("") }
    val practicing = phase == GuidePhase.Practice
    val demo = phase == GuidePhase.Demo
    val done = phase == GuidePhase.Done
    val appearance = w.t("Appearance", "Оформление", "Aspect")
    val matches = query.trim().let { it.isNotEmpty() && appearance.contains(it, ignoreCase = true) }
    val subject = w.t("Mathematics", "Математика", "Matematică")

    LaunchedEffect(phase) {
        if (demo) {
            stage = 0
            swipes = 0
            feedback = false
            query = ""
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                when {
                    done -> w.t("Well done", "Получилось", "Ai reușit")
                    demo -> w.t("Watch the example", "Смотри, как это сделать", "Privește exemplul")
                    practicing -> w.t("Now you try", "Теперь попробуй сам", "Acum încearcă tu")
                    else -> w.t("Practice screen", "Тренировка", "Ecran de probă")
                },
                style = MaterialTheme.typography.labelLarge,
                color = scheme.primary,
            )
            when (page) {
                GuidePage.Lesson -> {
                    if (stage > 0 || demo && demoStep == 3) {
                        Text(w.t("Lesson quick access", "Быстрый доступ к уроку", "Acces rapid la lecție"),
                            style = MaterialTheme.typography.titleLarge)
                        LessonButton(enabled = practicing, onClick = { stage = 2; onSuccess() }, modifier = Modifier.fillMaxWidth()) {
                            Text(w.t("I’m taking a test now", "Сейчас контрольная", "Am un test acum"))
                        }
                        LessonOutlinedButton(enabled = practicing, onClick = { stage = 3; onSuccess() }, modifier = Modifier.fillMaxWidth()) {
                            Text(w.t("Leave lesson mode", "Выйти из режима урока", "Ieși din modul lecție"))
                        }
                        if (done) Text(
                            if (stage == 2) w.t("This action opens the lesson helper.", "Эта кнопка открывает помощника по уроку.", "Această opțiune deschide asistentul lecției.")
                            else w.t("This action returns you to Home.", "Эта кнопка возвращает на главный экран.", "Această opțiune te întoarce pe ecranul principal."),
                            color = scheme.onSurfaceVariant,
                        )
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth().testTag("guide-lesson-preview")
                                .tripleUpSwipeGesture(
                                    enabled = practicing,
                                    onProgress = { swipes = it; if (it > 0) feedback = false },
                                    onComplete = { stage = 1; feedback = false },
                                    onWrongDirection = { feedback = true },
                                ),
                            color = scheme.surface,
                            shape = MaterialTheme.shapes.large,
                        ) {
                            Box(
                                Modifier.fillMaxWidth().heightIn(min = 220.dp).padding(16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(subject, style = MaterialTheme.typography.titleLarge)
                                    Text("24:36", style = MaterialTheme.typography.displayMedium)
                                    LinearProgressIndicator(progress = { .45f }, Modifier.fillMaxWidth())
                                    Text(w.t("Until break", "До перемены", "Până la pauză"), color = scheme.onSurfaceVariant)
                                }
                                if (practicing) {
                                    Icon(
                                        Icons.Outlined.ArrowUpward,
                                        contentDescription = w.t("Swipe up", "Свайп вверх", "Glisează în sus"),
                                        tint = scheme.primary.copy(alpha = 0.8f),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(36.dp)
                                            .graphicsLayer {
                                                translationY = -70.dp.toPx()
                                            },
                                    )
                                } else if (!practicing || demo) Icon(
                                    Icons.Outlined.ArrowUpward, contentDescription = w.t("Swipe up", "Свайп вверх", "Glisează în sus"),
                                    tint = scheme.primary,
                                    modifier = Modifier.align(Alignment.BottomEnd).size(32.dp).graphicsLayer {
                                        translationY = if (demo && !reduced) -82.dp.toPx() * cue() else 0f
                                    },
                                )
                            }
                        }
                        Text(
                            if (feedback) w.t("That swipe went down. Start lower and move up.", "Ты провёл вниз. Начни ниже и проведи вверх.", "Ai glisat în jos. Pornește mai jos și glisează în sus.")
                            else "${if (demo) demoStep else swipes} / 3",
                            color = if (feedback) scheme.error else scheme.onSurfaceVariant,
                        )
                    }
                }
                GuidePage.Settings -> {
                    LessonTextField(
                        value = if (demo && demoStep > 0) appearance else query,
                        onValueChange = { query = it; feedback = false },
                        readOnly = !practicing,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(w.t("Search settings", "Поиск по настройкам", "Caută în setări")) },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        singleLine = true,
                    )
                    if (matches || demo && demoStep > 0 || done) GuideAction(
                        appearance, Icons.Outlined.Palette, practicing, demo && demoStep > 0, cue, onSuccess,
                    )
                    else if (query.isNotBlank()) Text(
                        w.t("Try entering “Appearance”.", "Попробуй ввести «Оформление».", "Încearcă să scrii „Aspect”."),
                        color = scheme.onSurfaceVariant,
                    )
                }
                GuidePage.Appearance -> {
                    val choices = listOf(
                        "system" to w.t("System", "Системная", "Sistem"),
                        "light" to w.t("Light", "Светлая", "Luminoasă"),
                        "amoled" to "AMOLED",
                    )
                    val preview = preferences.copy(
                        theme = if (demo && demoStep > 0) "light" else theme,
                        accent = accent ?: preferences.accent,
                        customAccentColor = if (accent == null) preferences.customAccentColor else null,
                    )
                    LessonTheme(preview) {
                        val colors = MaterialTheme.colorScheme
                        Surface(color = colors.surface, contentColor = colors.onSurface, shape = MaterialTheme.shapes.large) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(appearance, style = MaterialTheme.typography.titleMedium)
                                Icon(Icons.Outlined.Palette, null, tint = colors.primary)
                            }
                        }
                    }
                    choices.forEach { (id, title) ->
                        GuideAction(
                            title, if (theme == id) Icons.Outlined.Check else Icons.Outlined.Palette,
                            practicing || done, demo && id == "light" && demoStep > 0, cue,
                        ) {
                            onTheme(id)
                            onSuccess()
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val presets = listOf(
                            0 to w.t("Auto colour", "Автоцвет", "Culoare automată"),
                            2 to w.t("Blue", "Голубой", "Albastru"),
                            3 to w.t("Orange", "Оранжевый", "Portocaliu"),
                            6 to w.t("Teal", "Бирюзовый", "Turcoaz"),
                        )
                        val chosen = accent ?: preferences.accent.takeIf { preferences.customAccentColor == null }
                        presets.forEach { (index, label) ->
                            LessonFilterChip(
                                selected = chosen == index,
                                enabled = practicing || done,
                                onClick = { onAccent(index); onSuccess() },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                else -> {
                    val firstLabel = when (page) {
                        GuidePage.Plan -> w.planner
                        GuidePage.Widgets -> w.t("Home widget editor", "Редактор виджетов", "Editor de widgeturi")
                        else -> w.t("Lesson menu", "Меню Lesson", "Meniu Lesson")
                    }
                    val secondLabel = when (page) {
                        GuidePage.Plan -> w.t("Add lesson", "Добавить урок", "Adaugă lecție")
                        GuidePage.Widgets -> w.t("Clock widget", "Виджет часов", "Widget Ceas")
                        else -> w.t("Library", "Библиотека", "Bibliotecă")
                    }
                    val firstIcon = when (page) {
                        GuidePage.Plan -> Icons.Outlined.CalendarMonth
                        GuidePage.Widgets -> Icons.Outlined.Widgets
                        else -> Icons.Outlined.Menu
                    }
                    val secondIcon = when (page) {
                        GuidePage.Plan -> Icons.Outlined.Add
                        GuidePage.Widgets -> Icons.Outlined.Schedule
                        else -> Icons.Outlined.AutoStories
                    }
                    GuideAction(firstLabel, firstIcon, practicing && stage == 0, demo && demoStep == 0, cue) {
                        stage = 1
                        feedback = false
                    }
                    if (stage > 0 || demo && demoStep > 0) {
                        GuideAction(secondLabel, secondIcon, practicing, demo && demoStep > 0, cue) { onSuccess() }
                        GuideAction(w.t("Close preview", "Закрыть пример", "Închide exemplul"), Icons.AutoMirrored.Outlined.ArrowBack, practicing, false, cue) {
                            stage = 0
                            feedback = true
                        }
                    }
                    if (feedback) Text(
                        w.t("Open “$firstLabel” and choose “$secondLabel”.", "Открой «$firstLabel» и выбери «$secondLabel».", "Deschide „$firstLabel” și alege „$secondLabel”."),
                        color = scheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideAction(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    highlighted: Boolean,
    cue: () -> Float,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().graphicsLayer {
            val scale = if (highlighted) .96f + cue() * .04f else 1f
            scaleX = scale
            scaleY = scale
        },
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted) scheme.primaryContainer else scheme.surfaceContainerHighest,
        contentColor = if (highlighted) scheme.onPrimaryContainer else scheme.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, modifier = Modifier.size(20.dp))
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            if (highlighted) Icon(Icons.Outlined.TouchApp, null, tint = scheme.primary)
        }
    }
}
