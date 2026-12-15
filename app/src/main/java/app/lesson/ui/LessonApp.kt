@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.lesson.ui

import android.content.Intent
import android.net.Uri
import android.app.NotificationManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.withTransaction
import app.lesson.AfterLessonLaunch
import app.lesson.LessonLaunchFrame
import app.lesson.R
import app.lesson.ai.AiContextCodec
import app.lesson.ai.AiPage
import app.lesson.ai.AiScreen
import app.lesson.ai.AiPromptRegistry
import app.lesson.ai.AiSourceKind
import app.lesson.ai.AiSourceRef
import app.lesson.ai.AiStudyContext
import app.lesson.ai.ReaderPdfPage
import app.lesson.ai.LessonChatScreen
import app.lesson.ai.lessonChatGreeting
import app.lesson.ai.LessonChatStore
import app.lesson.ai.smartTodayChatId
import app.lesson.ai.LessonQuickAccessScreen
import app.lesson.ai.LessonStudyAssistantScreen
import app.lesson.ai.StudyPackScreen
import app.lesson.ai.StudyPackSeed
import app.lesson.ai.SmartTodayCard
import app.lesson.ai.SmartTodayScreen
import app.lesson.ai.SmartTodayViewModel
import app.lesson.ai.SmartTodayRules
import app.lesson.library.LocalDocumentText
import app.lesson.library.DocumentTextExtraction
import app.lesson.diary.DiaryScanScreen
import app.lesson.diary.DiaryScanPurpose
import app.lesson.diary.DiaryImportPlan
import app.lesson.diary.DiaryDraft
import app.lesson.diary.DiaryDraftDialog
import app.lesson.diary.DiaryHandwriting
import app.lesson.diary.reconcileDiarySubject
import app.lesson.diary.DiaryReceiptDialog
import app.lesson.data.*
import app.lesson.system.LessonLiveUpdate
import app.lesson.system.LessonWidget
import app.lesson.system.LessonSilence
import app.lesson.system.WearScheduleSync
import app.lesson.lesscards.LessCardsScreen
import app.lesson.alarmless.AlarmLessScreen
import app.lesson.lessupdate.LessUpdateLink
import app.lesson.lessupdate.LessUpdateScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import org.json.JSONObject

private const val STUDY_PACK_DESTINATION = "study-pack"
private const val STUDY_PACK_ORAL_DESTINATION = "study-pack-oral-chat"
private val studyPackSeedSaver = listSaver<StudyPackSeed?, Any?>(
    save = { seed ->
        seed?.run {
            listOf(subject, subjectId, topic, deadline, bookId, AiContextCodec.encode(AiStudyContext(sources = sources)).toString())
        }.orEmpty()
    },
    restore = { saved ->
        StudyPackSeed(
            subject = saved[0] as String,
            subjectId = saved[1] as Long?,
            topic = saved[2] as String,
            deadline = saved[3] as String,
            bookId = saved[4] as Long?,
            sources = AiContextCodec.decode(JSONObject(saved[5] as String)).sources,
        )
    },
)

@Composable internal fun LessonApp(
    vm: LessonViewModel = viewModel(), smartTodayRequest: Int = 0, lessUpdateLink: LessUpdateLink? = null,
    updatesRequest: Int = 0, launchTime: FloatState? = null,
) {
    val preferencesState by vm.preferences.collectAsStateWithLifecycle()
    LessonSystemBars(preferencesState?.theme, launchTime)
    val preferences = preferencesState ?: return
    val words = Words(if(preferences.language=="system") Locale.getDefault().language else preferences.language)
    CompositionLocalProvider(LocalWords provides words) {
        LessonTheme(preferences) {
            AppContent(vm, preferences, smartTodayRequest, lessUpdateLink, updatesRequest, launchTime != null)
        }
    }
}

@Composable
internal fun LessonSystemBars(theme: String?, launchTime: FloatState?) {
    // One owner for both bars. Dropping the overlay on touch, pause or a new intent
    // restores the current theme immediately, even if its animation was cancelled.
    val darkCover by remember(launchTime) {
        derivedStateOf { launchTime != null && LessonLaunchFrame.opacityAt(launchTime.floatValue) >= .5f }
    }
    val darkSystemBars = theme == null || darkCover || theme == "amoled" || theme == "system" && isSystemInDarkTheme()
    val activity = LocalContext.current as? ComponentActivity
    SideEffect {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !darkSystemBars
                isAppearanceLightNavigationBars = !darkSystemBars
            }
        }
    }
}

internal fun lessonFocusKey(lessonId: Long, day: LocalDate) = "$lessonId:$day"

private enum class AppPage {
    Home, LinkedCards, Reminders, Alarms, SmartToday, HomeWidgets, ScheduleScan, Substitutions,
    DiaryScan, StudyPack, MathSolver, Image, Document, Cards, QuickLesson, Wear, Chat, Grades, Tools, Guide,
}

private data class AppPageInputs(
    val updateLink: LessUpdateLink?,
    val book: BookEntity?,
    val studyPack: StudyPackSeed?,
    val oralPrompt: String?,
    val mathProblem: String?,
    val mathPrompt: String?,
    val quickPage: Int,
    val aiProvider: Boolean,
    val lessonContext: String?,
    val lessonSubjectId: Long?,
    val readerPage: ReaderPdfPage?,
    val initialPrompt: String,
    val settingsShown: Boolean,
)

@Composable
private fun <T : Any> StateFlow<T?>.collectDestinationState(): State<T?> {
    // A destination still on screen keeps its last value when the activity resumes.
    val loaded = remember(this) { filterNotNull() }
    val initialValue = remember(this) { value }
    return loaded.collectAsStateWithLifecycle(initialValue = initialValue)
}

@Composable
private fun DestinationLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (LocalLessonReducedMotion.current) {
            Text(LocalWords.current.t("Loading…", "Загрузка…", "Se încarcă…"))
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun AppContent(
    vm: LessonViewModel, prefs: Preferences, smartTodayRequest: Int,
    lessUpdateLink: LessUpdateLink?, updatesRequest: Int, launchVisible: Boolean,
) {
    val w=LocalWords.current; val context=LocalContext.current; val scope=rememberCoroutineScope()
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeSequence by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumeSequence++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val dndAccess = remember(resumeSequence) {
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
    }
    LaunchedEffect(resumeSequence) {
        kotlinx.coroutines.withContext(Dispatchers.IO) { WearScheduleSync.syncIfEnabled(context) }
    }
    var notificationPromptActive by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationPromptActive = false
    }
    // The first-run permission Activity must not pause this Activity during the logo.
    AfterLessonLaunch(launchVisible) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val promptState = context.getSharedPreferences("lesson-first-run", android.content.Context.MODE_PRIVATE)
            if (!granted && !promptState.getBoolean("notification-prompted", false)) {
                promptState.edit().putBoolean("notification-prompted", true).apply()
                notificationPromptActive = true
                notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    val destinationStates=rememberSaveableStateHolder()
    val snackbar=remember { SnackbarHostState() }; val haptic=LocalHapticFeedback.current

    val subjects by vm.subjects.collectAsStateWithLifecycle(); val lessons by vm.lessons.collectAsStateWithLifecycle()
    val timetable = remember(lessons) { LessonTimetable.index(lessons) }
    val closedLessonDays by vm.closedLessonDays.collectAsStateWithLifecycle()
    val temporaryBellOverrides by vm.temporaryBellOverrides.collectAsStateWithLifecycle()
    val bellsByDay = remember(temporaryBellOverrides) { temporaryBellOverrides.associateBy { it.epochDay } }
    val scheduleChanges by vm.scheduleChanges.collectAsStateWithLifecycle()
    LaunchedEffect(prefs.silenceDuringLessons, resumeSequence, lessons, closedLessonDays, temporaryBellOverrides,
        scheduleChanges, prefs.schoolClass, prefs.awayDays) {
        LessonSilence.reconcile(context, prefs.silenceDuringLessons)
    }
    val homework by vm.homework.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }; var settings by rememberSaveable { mutableStateOf(false) }
    var updatesOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(updatesRequest) {
        if (updatesRequest > 0) updatesOpen = true
    }
    if (updatesOpen) app.lesson.update.LessonUpdates(onClose = { updatesOpen = false })
    var onboardingOpen by rememberSaveable { mutableStateOf(false) }
    var onboardingName by rememberSaveable { mutableStateOf(prefs.studentName) }
    var onboardingClass by rememberSaveable { mutableStateOf(prefs.schoolClass) }
    var onboardingSeen by rememberSaveable {
        mutableStateOf(context.getSharedPreferences("lesson-first-run", android.content.Context.MODE_PRIVATE)
            .getBoolean("product-tour-seen", prefs.profileSetupComplete))
    }
    val showOnboarding = onboardingOpen ||
        (!prefs.profileSetupComplete && !onboardingSeen && !notificationPromptActive)
    LaunchedEffect(Unit) {
        delay(1200)
        // Keep our setup hint out from underneath Android's notification permission sheet.
        while (notificationPromptActive) delay(250)
        val setupPrefs = context.getSharedPreferences("lesson-first-run", android.content.Context.MODE_PRIVATE)
        if (!prefs.profileSetupComplete || setupPrefs.getBoolean("background-check-shown", false)) return@LaunchedEffect
        val missing = mutableListOf<String>().apply {
            if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) add(w.t("notifications", "уведомления", "notificări"))
            if (android.os.Build.VERSION.SDK_INT >= 36 && !runCatching { context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }.getOrDefault(false)) add(w.t("Live Updates", "Live Updates", "Live Updates"))
            if (android.os.Build.VERSION.SDK_INT >= 31 && !runCatching { context.getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms() }.getOrDefault(false)) add(w.t("precise background schedule", "точные фоновые сигналы", "alarme exacte în fundal"))
            if (prefs.silenceDuringLessons && !runCatching { context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted }.getOrDefault(false)) add(w.t("quiet mode access", "доступ к тихому режиму", "acces Nu deranja"))
            if (!runCatching { context.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)) add(w.t("battery optimization may defer background alarms", "режим экономии батареи может задерживать сигналы", "optimizarea bateriei poate întârzia alarmele"))
        }
        val hasSchedule = runCatching { withContext(Dispatchers.IO) { vm.dao.observeLessons().first().isNotEmpty() } }.getOrDefault(false)
        if (!hasSchedule) missing.add(w.t("a saved timetable", "сохранённое расписание", "un orar salvat"))
        if (missing.isNotEmpty()) {
            setupPrefs.edit().putBoolean("background-check-shown", true).apply()
            val result = snackbar.showSnackbar(
                message = w.t(
                    "Finish setup in Settings.",
                    "Завершите настройку в параметрах.",
                    "Finalizează configurarea în Setări."
                ),
                actionLabel = w.t("Open", "Открыть", "Deschide"),
                withDismissAction = true,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) settings = true
        }
    }
    var plannerDate by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    val clock = rememberLessonTime()
    val studyAnalytics = remember(context) { StudyAnalyticsRepository(context) }
    LaunchedEffect(resumeSequence, clock.value.toLocalDate(), lessons, subjects, closedLessonDays,
        temporaryBellOverrides, scheduleChanges, prefs.schoolClass, prefs.awayDays, prefs.extraClasses) {
        delay(500)
        withContext(Dispatchers.IO) {
            runCatching { studyAnalytics.captureToday() }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
            }
        }
    }
    LaunchedEffect(lessons, closedLessonDays, temporaryBellOverrides, scheduleChanges, prefs.schoolClass, prefs.awayDays, clock.value.toLocalDate()) {
        app.lesson.system.LessonBackgroundSchedule.scheduleNext(context, lessons, closedLessonDays.toSet() + prefs.awayDays, temporaryBellOverrides.associateBy { it.epochDay }, scheduleChanges = scheduleChanges, schoolClass = prefs.schoolClass)
    }
    LaunchedEffect(
        lessons, subjects, closedLessonDays, temporaryBellOverrides, scheduleChanges, prefs.schoolClass,
        prefs.awayDays, prefs.extraClasses, prefs.accent, prefs.customAccentColor, prefs.theme, w.language,
        prefs.reducedMotion, prefs.theme == "system" && systemDark,
    ) {
        delay(600)
        kotlinx.coroutines.withContext(Dispatchers.IO) { WearScheduleSync.syncIfEnabled(context) }
    }
    LaunchedEffect(resumeSequence, clock.value.toLocalDate(), clock.value.hour, clock.value.minute, lessons, closedLessonDays, subjects, temporaryBellOverrides, scheduleChanges, prefs.schoolClass, prefs.awayDays) {
        val date = clock.value.toLocalDate()
        if (date.toEpochDay() in prefs.awayDays) {
            app.lesson.system.LessonLiveUpdate.end(context)
            return@LaunchedEffect
        }
        val baseSchedule = timetable.lessonsOn(date, date.toEpochDay() in closedLessonDays, bellsByDay[date.toEpochDay()])
        val effectiveSchedule = ScheduleChangeResolver.effective(baseSchedule, subjects, date, prefs.schoolClass, scheduleChanges)
        val schedule = effectiveSchedule.lessons
        fun displayedSubject(item: LessonEntity) = effectiveSchedule.replacementSubjectsByLessonId[item.id]
            ?: subjects.firstOrNull { it.id == item.subjectId }
        val state = LessonTimetable.contextState(schedule, clock.value.hour * 60 + clock.value.minute)
        if (state is LessonContextState.Active) {
            val next = state.nextLesson
            val nextName = next?.let { item -> displayedSubject(item)?.name }
            val breakMinutes = next?.let { item ->
                (item.startMinute - (state.lesson.startMinute + state.lesson.durationMinutes)).coerceAtLeast(0)
            }
            val breakDescription = when {
                breakMinutes == null -> w.t("Last lesson", "Последний урок", "Ultima lecție")
                breakMinutes == 0 -> w.t("No break before next lesson", "Перемены до следующего урока нет", "Fără pauză până la următoarea lecție")
                else -> w.t(
                    "Break ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(next!!.startMinute)} · $breakMinutes min",
                    "Перемена ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(next!!.startMinute)} · $breakMinutes мин",
                    "Pauză ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(next!!.startMinute)} · $breakMinutes min"
                )
            }
            app.lesson.system.LessonLiveUpdate.update(
                context = context,
                subject = displayedSubject(state.lesson)?.name.orEmpty(),
                summary = w.t(
                    "Next · ${nextName ?: "No next lesson"}\n$breakDescription",
                    "Далее · ${nextName ?: "уроков нет"}\n$breakDescription",
                    "Urmează · ${nextName ?: "nimic"}\n$breakDescription"
                ),
                secondsRemaining = (state.remainingMinutes * 60 - clock.value.second).coerceAtLeast(0),
                progress = LessonTimetable.progressAt(state.lesson, clock.value.hour * 60 + clock.value.minute, clock.value.second),
                remainingLabel = w.t("Remaining", "До конца", "Rămân")
            )
        } else if (state is LessonContextState.Upcoming) {
            val item = state.lesson
            val subject = displayedSubject(item)?.name.orEmpty()
            val until = (item.startMinute * 60 - (clock.value.hour * 3600 + clock.value.minute * 60 + clock.value.second)).coerceAtLeast(0)
            val nowMinute = clock.value.hour * 60 + clock.value.minute
            val previous = schedule.lastOrNull { it.startMinute + it.durationMinutes <= nowMinute }
            val breakTotal = previous?.let { item.startMinute - (it.startMinute + it.durationMinutes) }?.coerceAtLeast(0) ?: 0
            val breakElapsed = if (breakTotal > 0) (breakTotal * 60 - until).coerceIn(0, breakTotal * 60) else 0
            // Avoid ambient all-day notifications. Show the next class only when imminent;
            // once the school day is underway, keep its actual break countdown visible.
            if (previous != null || until <= 15 * 60) {
                app.lesson.system.LessonLiveUpdate.update(
                    context = context,
                    subject = subject,
                    summary = w.t("Starts · ${time(item.startMinute)}\nBreak before class", "Начало · ${time(item.startMinute)}\nСейчас перемена", "Începe · ${time(item.startMinute)}\nPauză"),
                    secondsRemaining = until,
                    progress = if (breakTotal > 0) breakElapsed.toFloat() / (breakTotal * 60) else 0f,
                    remainingLabel = if (breakTotal > 0) w.t("Break", "Перемена", "Pauză") else w.t("Starts in", "До начала", "Începe în")
                )
            } else app.lesson.system.LessonLiveUpdate.end(context)
        } else app.lesson.system.LessonLiveUpdate.end(context)
    }
    LaunchedEffect(prefs.silenceDuringLessons, dndAccess, lessons, closedLessonDays, temporaryBellOverrides,
        scheduleChanges, prefs.schoolClass, prefs.awayDays, subjects, clock.value.toLocalDate(), clock.value.hour, clock.value.minute) {
        val day = clock.value.toLocalDate()
        val base = timetable.lessonsOn(day, day.toEpochDay() in closedLessonDays, bellsByDay[day.toEpochDay()])
        val scheduled = ScheduleChangeResolver.effective(base, subjects, day, prefs.schoolClass, scheduleChanges).lessons
        val inClass = day.toEpochDay() !in prefs.awayDays && LessonTimetable.contextState(scheduled, clock.value.hour * 60 + clock.value.minute) is LessonContextState.Active
        LessonSilence.syncNow(context, inClass, prefs.silenceDuringLessons, dndAccess)
    }
    val savedLessonTimes = remember(lessons) { lessons.map { it.startMinute to it.durationMinutes }.distinct().sortedBy { it.first }.take(8) }
    val today = remember { derivedStateOf { clock.value.toLocalDate() } }.value
    val selectedDate = if (tab == 1) plannerDate else today.toEpochDay()
    var form by rememberSaveable { mutableStateOf<EditRequest?>(null) }; var parentForm by rememberSaveable{mutableStateOf<EditRequest?>(null)}
    val editorStates=rememberSaveableStateHolder()
    fun finishForm(){form?.let{editorStates.removeState(editorKey(it))};form=parentForm;parentForm=null}
     var addMenu by rememberSaveable { mutableStateOf(false) }
    var mainMenu by rememberSaveable{mutableStateOf(false)}
    val drawerAnimation = remember { Animatable(0f) }
    var drawerDrag by remember { mutableStateOf<Float?>(null) }
    var drawerDragging by remember { mutableStateOf(false) }
    var drawerVelocity by remember { mutableFloatStateOf(0f) }
    var drawerAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val reduceDrawerMotion by rememberUpdatedState(prefs.reducedMotion)
    val drawerProgress = remember {
        {
            if (reduceDrawerMotion) {
                if (mainMenu) 1f else 0f
            } else {
                (drawerDrag ?: drawerAnimation.value).coerceIn(0f, 1f)
            }
        }
    }
    val drawerVisible by remember { derivedStateOf { mainMenu || drawerAnimation.isRunning || drawerProgress() > 0f } }
    val drawerBackdrop = rememberDrawerBackdrop(drawerVisible && !reduceDrawerMotion)
    fun closeDrawer() {
        mainMenu = false
        drawerDragging = false
    }
    LaunchedEffect(mainMenu, drawerDragging, prefs.reducedMotion) {
        if (drawerDragging) return@LaunchedEffect
        val velocity = if (drawerDrag != null) drawerVelocity else drawerAnimation.velocity
        drawerDrag?.let {
            drawerAnimation.snapTo(it)
            drawerDrag = null
        }
        val target = if (mainMenu) 1f else 0f
        if (prefs.reducedMotion) drawerAnimation.snapTo(target)
        else drawerAnimation.animateTo(
            target, spring(dampingRatio = .9f, stiffness = 310f), initialVelocity = velocity,
        )
        if (!mainMenu) {
            val action = drawerAction
            drawerAction = null
            action?.invoke()
        }
    }
    var indexingIds by remember { mutableStateOf(emptySet<Long>()) }
    var readingPage by rememberSaveable { mutableIntStateOf(0) }
    var importSubject by rememberSaveable { mutableStateOf<Long?>(null) }
    var readingBookId by rememberSaveable { mutableStateOf<Long?>(null) }
    var aiOpen by rememberSaveable { mutableStateOf(false) }
    var chatOpen by rememberSaveable { mutableStateOf(false) }
    var lessWearOpen by rememberSaveable { mutableStateOf(false) }
    var studyPackSeed by rememberSaveable(stateSaver = studyPackSeedSaver) { mutableStateOf<StudyPackSeed?>(null) }
    var studyPackOralPrompt by rememberSaveable { mutableStateOf<String?>(null) }
    var smartTodayOpen by rememberSaveable { mutableStateOf(false) }
    var smartTodayFromNotification by rememberSaveable { mutableStateOf(false) }
    val smartTodayVm: SmartTodayViewModel = viewModel()
    LaunchedEffect(smartTodayRequest) {
        if (smartTodayRequest != 0) smartTodayFromNotification = true
    }
    LaunchedEffect(smartTodayVm, w.language, resumeSequence, notificationPromptActive) {
        LessonLiveUpdate.observeSmartToday(context, smartTodayVm.state, w)
    }
    val smartNow = clock.value
    val smartDate = smartNow.toLocalDate()
    val smartBusy = remember(smartDate, lessons, closedLessonDays, prefs.awayDays, prefs.extraClasses,
        prefs.schoolClass, temporaryBellOverrides, subjects, scheduleChanges) {
        val day = smartDate.toEpochDay()
        val base = timetable.lessonsOn(smartDate, day in closedLessonDays || day in prefs.awayDays,
            bellsByDay[day])
        val effective = ScheduleChangeResolver.effective(base, subjects, smartDate, prefs.schoolClass, scheduleChanges)
        effective.lessons.map { it.startMinute to it.startMinute + it.durationMinutes } +
            prefs.extraClasses.mapNotNull { it.timeOn(day)?.let { time -> time.startMinute to time.endMinute } }
    }
    val freeStudyMinutes = SmartTodayRules.availableMinutes(smartNow.hour * 60 + smartNow.minute, smartNow.second, smartBusy)
    LaunchedEffect(smartDate, freeStudyMinutes, w.language, smartBusy) {
        smartTodayVm.setEnvironment(smartDate, freeStudyMinutes, w.language, smartBusy)
    }
    var aiLessonContext by rememberSaveable { mutableStateOf<String?>(null) }
    var aiLessonSubjectId by rememberSaveable { mutableStateOf<Long?>(null) }
    var aiReaderPage by rememberSaveable { mutableStateOf<ReaderPdfPage?>(null) }
    var aiLessonSessionKey by rememberSaveable { mutableStateOf("") }
    var quickLessonPage by rememberSaveable { mutableIntStateOf(-1) }
    var lessonFocusPausedFor by rememberSaveable { mutableStateOf<String?>(null) }
    var quickAccessFromFocus by rememberSaveable { mutableStateOf(false) }
    val holidayStore = remember(context) { context.getSharedPreferences("school-holidays", android.content.Context.MODE_PRIVATE) }
    var holidayRanges by remember { mutableStateOf(holidayStore.getStringSet("ranges", emptySet()).orEmpty().toSet()) }
    val todayDay = today.toEpochDay()
    fun parseHoliday(value: String): LongRange? {
        val start = value.substringBefore(':').toLongOrNull() ?: return null
        val end = value.substringAfter(':').toLongOrNull() ?: return null
        return (start..end).takeIf { end - start in 0L..365L }
    }
    val knownHolidays = remember(holidayRanges) { holidayRanges.mapNotNull(::parseHoliday).sortedBy { it.first } }
    val upcomingHoliday = knownHolidays.firstOrNull { it.last >= todayDay }
    var holidayPicker by rememberSaveable { mutableStateOf(false) }
    var editingHolidayKey by rememberSaveable { mutableStateOf<String?>(null) }
    var updatingHolidays by remember { mutableStateOf(false) }
    fun updateHolidays(newRange: LongRange?) {
        if (updatingHolidays) return
        val previous = editingHolidayKey
        val newKey = newRange?.let { "${it.first}:${it.last}" }
        val updated = (holidayRanges - listOfNotNull(previous).toSet()) + listOfNotNull(newKey)
        val previousDays = previous?.let(::parseHoliday)
        val retained = updated.mapNotNull(::parseHoliday)
        val owned = holidayStore.getStringSet("owned-days", emptySet()).orEmpty().mapNotNull(String::toLongOrNull).toSet()
        val release = owned.filterTo(mutableSetOf()) { day ->
            previousDays?.contains(day) == true && retained.none { day in it }
        }
        updatingHolidays = true
        vm.updateHolidayDays(newRange, release, onSaved = { acquired ->
            holidayRanges = updated
            holidayStore.edit().putStringSet("ranges", updated)
                .putStringSet("owned-days", ((owned - release) + acquired).map(Long::toString).toSet()).apply()
            holidayPicker = false
            editingHolidayKey = null
        }, onFinished = { updatingHolidays = false })
    }
    var gradeForecastOpen by rememberSaveable { mutableStateOf(false) }
    var forecastSubject by rememberSaveable { mutableLongStateOf(0L) }
    val gradeForecastTitle = w.t("Grade calculator", "Калькулятор оценок", "Calculator de note")
    var calculatorOpen by rememberSaveable { mutableStateOf(false) }
    var mathInput by rememberSaveable { mutableStateOf<String?>(null) }
    var mathStartWithCamera by rememberSaveable { mutableStateOf(false) }
    var mathChatPrompt by rememberSaveable { mutableStateOf<String?>(null) }
    var mathSourceChatId by rememberSaveable { mutableStateOf<String?>(null) }
    fun openMath(initial: String, chatId: String? = null) {
        destinationStates.removeState("lesscalc-solver")
        mathInput = initial
        mathSourceChatId = chatId
        mathStartWithCamera = false
    }
    fun closeMath() {
        destinationStates.removeState("lesscalc-solver")
        mathInput = null
        mathSourceChatId = null
        mathStartWithCamera = false
    }
    var lessCardsOpen by rememberSaveable { mutableStateOf(false) }
    var alarmLessOpen by rememberSaveable { mutableStateOf(false) }
    var lessUpdateOpen by rememberSaveable { mutableStateOf(false) }
    // Dismiss one delivery, not its target: tapping the same notification again must still open it.
    var dismissedUpdateSequence by rememberSaveable { mutableIntStateOf(0) }
    val activeUpdateLink = lessUpdateLink?.takeUnless { it.sequence == dismissedUpdateSequence }
    var diaryScanOpen by rememberSaveable { mutableStateOf(false) }
    var scheduleChangesOpen by rememberSaveable { mutableStateOf(false) }
    var scheduleScanOpen by rememberSaveable { mutableStateOf(false) }
    var scheduleOcrText by rememberSaveable { mutableStateOf("") }
    var homeWidgetsOpen by rememberSaveable { mutableStateOf(false) }
    var stepSuggestionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var aiInitialPrompt by rememberSaveable { mutableStateOf("") }
    fun openAssignmentStudyPack(task: HomeworkEntity) {
        val kind = if (task.kind == "EXAM") AiSourceKind.EXAM else AiSourceKind.ASSIGNMENT
        studyPackSeed = StudyPackSeed(
            subject = subjects.firstOrNull { it.id == task.subjectId }?.name.orEmpty(),
            subjectId = task.subjectId,
            topic = task.text.trim().take(240),
            deadline = if (task.hasDeadline) LocalDate.ofEpochDay(task.dueEpochDay).toString() else "",
            sources = listOf(AiSourceRef(kind, task.id.toString(), task.text.trim().take(160))),
        )
    }
    fun openBookStudyPack(book: BookEntity, page: Int? = null) {
        val markerTopic = readStudyPosition(context, book)?.takeIf { page == null || it.page == page }?.topic.orEmpty()
        val pageRef = page?.minus(1)?.takeIf { it in 0..100_000 }?.let {
            AiSourceRef(AiSourceKind.TEXTBOOK, book.id.toString(), book.title.trim().take(160), AiPage(it))
        }
        studyPackSeed = StudyPackSeed(
            subject = subjects.firstOrNull { it.id == book.subjectId }?.name.orEmpty(),
            subjectId = book.subjectId,
            topic = markerTopic.ifBlank { book.title }.take(240),
            sources = listOfNotNull(pageRef),
            bookId = book.id,
        )
    }
    fun openStudyPackProvider() {
        aiLessonContext = null
        aiLessonSubjectId = null
        aiInitialPrompt = ""
        aiOpen = true
    }
    fun closeStudyPackOralChat() {
        destinationStates.removeState(STUDY_PACK_ORAL_DESTINATION)
        studyPackOralPrompt = null
    }
    fun closeStudyPack() {
        closeStudyPackOralChat()
        destinationStates.removeState(STUDY_PACK_DESTINATION)
        studyPackSeed = null
    }
    val calculatorTitle = w.t("Calculator", "Калькулятор", "Calculator")
    var query by rememberSaveable { mutableStateOf("") }; var filter by rememberSaveable { mutableIntStateOf(0) }
    var backupPassword by remember { mutableStateOf("") }
    var exportPasswordDialog by remember { mutableStateOf(false) }
    var encryptedImport by remember { mutableStateOf<String?>(null) }
    var portableImport by remember { mutableStateOf<PortableLessonBackup.Snapshot?>(null) }
    var pendingImport by remember { mutableStateOf<Pair<String, BackupData>?>(null) }
    var pendingDiaryPlan by remember { mutableStateOf<DiaryDraft?>(null) }
    var diaryReceipt by remember { mutableStateOf<DiaryImportPlan?>(null) }
    var extraClassDialog by rememberSaveable { mutableStateOf(false) }
    var extraClassTitle by rememberSaveable { mutableStateOf("") }
    var extraClassDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var extraClassDayDrafts by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun extraDraft(index: Int) = extraClassDayDrafts.getOrNull(index)?.let(ExtraClassDayDraft::decode)
        ?: ExtraClassDayDraft(index == 7, "16:00", "17:00", false, false)
    fun updateExtraDraft(index: Int, value: ExtraClassDayDraft) {
        extraClassDayDrafts = ArrayList((0..7).map { day ->
            (if (day == index) value else extraDraft(day)).encode()
        })
    }
    var extraClassLocation by rememberSaveable { mutableStateOf("") }
    var extraClassEditId by rememberSaveable { mutableStateOf<Long?>(null) }
    var extraClassRepeat by rememberSaveable { mutableStateOf(ExtraClassRepeat.WEEKLY) }
    var extraClassRepeatPicker by remember { mutableStateOf(false) }
    var extraClassToDelete by remember { mutableStateOf<ExtraClassEntry?>(null) }
    var extraClassDatePicker by remember { mutableStateOf(false) }
    var extraClassError by remember { mutableStateOf<String?>(null) }
    var pendingSubjectDelete by remember { mutableStateOf<SubjectEntity?>(null) }
    var busy by remember { mutableStateOf(false) }; var confirmRecovery by remember{mutableStateOf(false)}
    fun failure() { scope.launch { snackbar.showSnackbar(w.t("Operation failed. Please try again.","Не удалось выполнить действие. Повторите попытку.","Operația a eșuat. Încearcă din nou.")) } }
    fun requestDndAccess() {
        runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
    }
    fun openExtraClass(date: LocalDate, entry: ExtraClassEntry? = null) {
        extraClassEditId = entry?.id
        extraClassTitle = entry?.title.orEmpty()
        extraClassDate = (entry?.let { LocalDate.ofEpochDay(it.dateEpochDay) } ?: date).toString()
        val anchor = LocalDate.parse(extraClassDate).dayOfWeek.value
        val previous = entry?.let {
            ExtraClassTime(it.startMinute, it.endMinute, it.approximateStart, it.approximateEnd)
        }
        extraClassDayDrafts = ArrayList((1..8).map { day ->
            val slot = if (day == 8) entry?.timeOn(date.toEpochDay()) ?: previous
                else if (entry == null || entry.weeklyTimes.isEmpty()) previous.takeIf { day == anchor }
                else entry.weeklyTimes[day]
            ExtraClassDayDraft(
                selected = day == 8 || slot != null || entry == null && day == anchor,
                start = slot?.let { time(it.startMinute) } ?: "16:00",
                end = slot?.let { time(it.endMinute) } ?: "17:00",
                approximateStart = slot?.approximateStart ?: false,
                approximateEnd = slot?.approximateEnd ?: false,
            ).encode()
        })
        extraClassLocation = entry?.location.orEmpty()
        extraClassRepeat = entry?.repeat ?: ExtraClassRepeat.WEEKLY
        extraClassError = null
        extraClassDialog = true
    }
    fun add(type:String) {
        addMenu = false
        if (type == "extra_class") {
            openExtraClass(if (tab == 1) LocalDate.ofEpochDay(plannerDate) else today)
            return
        }
        // A grade cannot be linked until at least one subject exists; route the first tap to setup.
        form = EditRequest(if (type == "grade" && subjects.isEmpty()) "subject" else type)
    }
    val undoAction by vm.undo.collectAsStateWithLifecycle()
    LaunchedEffect(undoAction){undoAction?.let{action->if(snackbar.showSnackbar(w.deleted,w.undo,duration=SnackbarDuration.Long)==SnackbarResult.ActionPerformed)vm.restore(action)else vm.dismissUndo(action)}}
    LaunchedEffect(vm,w.language){vm.errors.collect{snackbar.showSnackbar(w.t("Could not read or save data. Check storage and try again.","Не удалось прочитать или сохранить данные. Проверьте свободное место.","Datele nu au putut fi citite sau salvate. Verifică spațiul disponibil."))}}
    fun remove(entity:Any){vm.remove(entity)}
    var swapLessonId by rememberSaveable { mutableStateOf<Long?>(null) }
    fun toggle(item: HomeworkEntity) {
        scope.launch {
            try {
                vm.dao.setHomeworkCompleted(item.id, !item.completed)
                if (prefs.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                snackbar.currentSnackbarData?.dismiss()
                if (snackbar.showSnackbar(
                        if (item.completed) w.t("Assignment reopened", "Задание возвращено", "Tema a fost redeschisă")
                        else w.t("Assignment done", "Задание выполнено", "Tema a fost finalizată"),
                        actionLabel = w.t("Undo", "Отменить", "Anulează"),
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    ) == SnackbarResult.ActionPerformed) {
                    vm.dao.setHomeworkCompleted(item.id, item.completed)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { failure() }
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val password = backupPassword
        backupPassword = ""
        if (uri != null && password.isNotEmpty()) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val archive = PortableLessonBackup.export(context, vm.repository, password)
                    context.contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(archive.toByteArray(Charsets.UTF_8))
                    } ?: error("No output stream")
                }
                snackbar.showSnackbar(w.t("Backup saved", "Копия сохранена", "Copie salvată"))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failure()
            } finally { busy = false }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(8192)
                        val output = java.io.ByteArrayOutputStream()
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(output.size() + count <= PortableLessonBackup.MAX_FILE_BYTES)
                            output.write(buffer, 0, count)
                        }
                        output.toString("UTF-8")
                    } ?: error("No input stream")
                }
                portableImport = null
                if (withContext(Dispatchers.IO) { PortableLessonBackup.isEncrypted(text) }) {
                    backupPassword = ""
                    encryptedImport = text
                } else {
                    pendingImport = text to withContext(Dispatchers.IO) { LessonRepository.parseBackup(text) }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failure()
            } finally { busy = false }
        }
    }
    val bookImport=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri->if(uri!=null) scope.launch {
        try { withContext(Dispatchers.IO) { context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION); var title=w.t("Document","Документ","Document"); context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst())title=it.getString(0) }; vm.dao.upsertBook(BookEntity(id=(java.util.UUID.randomUUID().mostSignificantBits and 0x1FFFFFFFFFFFFFL).coerceAtLeast(1),title=title.take(500),uri=uri.toString(),mimeType=context.contentResolver.getType(uri)?:"application/octet-stream",subjectId=importSubject)) } } catch(e:Exception){failure()}
    } }
    val requestedBook = readingBookId?.let { id ->
        val books by vm.books.collectDestinationState()
        books?.firstOrNull { it.id == id }
    }
    val currentInputs = AppPageInputs(
        activeUpdateLink, requestedBook, studyPackSeed, studyPackOralPrompt,
        mathInput, mathChatPrompt, quickLessonPage, aiOpen, aiLessonContext, aiLessonSubjectId, aiReaderPage, aiInitialPrompt,
        settings,
    )
    val route = when {
        activeUpdateLink?.card != null -> AppPage.LinkedCards
        lessUpdateOpen || activeUpdateLink?.reminderId != null -> AppPage.Reminders
        alarmLessOpen -> AppPage.Alarms
        (smartTodayFromNotification || smartTodayOpen && !aiOpen) && currentInputs.book == null -> AppPage.SmartToday
        homeWidgetsOpen -> AppPage.HomeWidgets
        scheduleScanOpen -> AppPage.ScheduleScan
        scheduleChangesOpen -> AppPage.Substitutions
        diaryScanOpen -> AppPage.DiaryScan
        studyPackSeed != null && studyPackOralPrompt == null && !aiOpen -> AppPage.StudyPack
        mathInput != null && mathChatPrompt == null && !aiOpen -> AppPage.MathSolver
        currentInputs.book?.mimeType?.startsWith("image/") == true && studyPackSeed == null -> AppPage.Image
        currentInputs.book != null && studyPackSeed == null -> AppPage.Document
        lessCardsOpen -> AppPage.Cards
        quickLessonPage >= 0 && aiLessonContext != null && aiLessonSubjectId != null -> AppPage.QuickLesson
        lessWearOpen -> AppPage.Wear
        (chatOpen || studyPackOralPrompt != null || mathChatPrompt != null) && !aiOpen -> AppPage.Chat
        gradeForecastOpen -> AppPage.Grades
        aiOpen || calculatorOpen -> AppPage.Tools
        showOnboarding -> AppPage.Guide
        else -> AppPage.Home
    }
    // Children keep ownership of Back so nested editors and dialogs close first.
    val returnPage = when (route) {
        AppPage.Home -> null
        AppPage.ScheduleScan -> if (scheduleChangesOpen) AppPage.Substitutions else AppPage.Home
        AppPage.Document, AppPage.Image -> if (smartTodayOpen || smartTodayFromNotification) AppPage.SmartToday else AppPage.Home
        AppPage.Chat -> when {
            mathChatPrompt != null -> AppPage.MathSolver
            studyPackOralPrompt != null -> AppPage.StudyPack
            else -> AppPage.Home
        }
        AppPage.Tools -> when {
            smartTodayOpen -> AppPage.SmartToday
            studyPackOralPrompt != null || mathChatPrompt != null || chatOpen -> AppPage.Chat
            studyPackSeed != null -> AppPage.StudyPack
            mathInput != null -> AppPage.MathSolver
            else -> AppPage.Home
        }
        else -> AppPage.Home
    }
    fun closeSmartToday() {
        smartTodayFromNotification = false
        smartTodayOpen = false
    }
    GraphiteNavigation(
        page = route,
        backPage = returnPage,
        backEnabled = route == AppPage.SmartToday,
        onBack = ::closeSmartToday,
        useGlass = false,
    ) pageContent@{ page ->
    val pageActive = LocalLessonPageActive.current
    // Retain inputs cleared by close callbacks until the outgoing page finishes drawing.
    var savedInputs by remember { mutableStateOf(currentInputs) }
    if (pageActive) SideEffect { savedInputs = currentInputs }
    val inputs = if (pageActive) currentInputs else savedInputs
    val updateLink = inputs.updateLink
    val readingBook = inputs.book
    val pack = inputs.studyPack
    val oralPrompt = inputs.oralPrompt
    val mathProblem = inputs.mathProblem
    val currentMathPrompt = inputs.mathPrompt
    if (page == AppPage.LinkedCards) {
        androidx.compose.runtime.key(updateLink?.sequence) {
            LessCardsScreen(vm.database.lessCardsDao(), prefs, reviewTarget = updateLink?.card,
                onBack = { if (pageActive && updateLink != null) dismissedUpdateSequence = updateLink.sequence })
        }
        return@pageContent
    }
    if (page == AppPage.Reminders) {
        key(updateLink?.sequence) {
            LessUpdateScreen(vm.database.lessCardsDao(), updateLink?.reminderId) {
                if (pageActive) {
                    lessUpdateOpen = false
                    if (updateLink != null) dismissedUpdateSequence = updateLink.sequence
                }
            }
        }
        return@pageContent
    }
    if (page == AppPage.Alarms) {
        BackHandler(enabled = pageActive) { alarmLessOpen = false }
        AlarmLessScreen(onBack = { alarmLessOpen = false })
        return@pageContent
    }
    if (page == AppPage.SmartToday) {
        destinationStates.SaveableStateProvider("smart-today") {
            SmartTodayScreen(
                smartTodayVm,
                onBack = ::closeSmartToday,
                parentHandlesBack = true,
                onManageProvider = {
                    smartTodayFromNotification = false
                    smartTodayOpen = true
                    openStudyPackProvider()
                },
                onOpenTextbook = { bookId, pageNumber ->
                    readingBookId = bookId
                    readingPage = (pageNumber - 1).coerceAtLeast(0)
                },
            )
        }
        return@pageContent
    }
    if (page == AppPage.HomeWidgets) {
        BackHandler(enabled = pageActive) { homeWidgetsOpen = false }
        Scaffold(topBar = { LessonHeader(title = w.t("Home screen", "Главный экран", "Ecran principal"), navigationIcon = {
            LessonIconButton(onClick = { homeWidgetsOpen = false }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi")) }
        }) }) { padding -> Box(Modifier.padding(padding)) {
            HomeWidgetsScreen(
                value = prefs.homeWidgets,
                onChange = { order -> vm.preferences(prefs.copy(homeWidgets = order, homeTimetable = "schedule" in order, homeAssignments = "assignments" in order)) },
                sizes = prefs.homeWidgetSizes,
                onSizeChange = { id, size -> vm.preferences(prefs.copy(homeWidgetSizes = prefs.homeWidgetSizes + (id to size))) },
                customTitle = prefs.customHomeWidgetTitle,
                customBody = prefs.customHomeWidgetBody,
                onCustomWidgetSave = { title, body -> vm.preferences(prefs.copy(customHomeWidgetTitle = title, customHomeWidgetBody = body)) },
                onOpenAiSettings = { homeWidgetsOpen = false; aiOpen = true }
            )
        } }
        return@pageContent
    }
    if (page == AppPage.ScheduleScan) {
        BackHandler(enabled = pageActive) { scheduleScanOpen = false }
        Scaffold(topBar = { LessonHeader(title = w.t("Scan replacement notice", "Сканирование замен", "Scanează înlocuirile"), navigationIcon = {
            LessonIconButton(onClick = { scheduleScanOpen = false }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi")) }
        }) }) { padding -> Box(Modifier.padding(padding)) {
            DiaryScanScreen(purpose = DiaryScanPurpose.SCHEDULE_CHANGES, onBack = { scheduleScanOpen = false }, onAnalyze = { scheduleOcrText = it; scheduleScanOpen = false; scheduleChangesOpen = true })
        } }
        return@pageContent
    }
    if (page == AppPage.Substitutions) {
        BackHandler(enabled = pageActive) { scheduleChangesOpen = false }
        Scaffold(topBar = { LessonHeader(title = w.t("Substitutions", "Замены уроков", "Înlocuiri de orar"), navigationIcon = {
            LessonIconButton(onClick = { scheduleChangesOpen = false }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi")) }
        }) }) { padding -> Box(Modifier.padding(padding)) {
            ScheduleChangesScreen(changes = scheduleChanges, schoolClass = prefs.schoolClass,
                onClassChange = { vm.preferences(prefs.copy(schoolClass = it)) },
                lessonsForSelectedDay = { date ->
                    val dayLessons = timetable.lessonsOn(date, date.toEpochDay() in closedLessonDays,
                        bellsByDay[date.toEpochDay()]
                    )
                    ScheduleChangeResolver.effective(dayLessons, subjects, date, prefs.schoolClass, scheduleChanges).lessons.size
                }, scannedText = scheduleOcrText,
                onScan = { scheduleScanOpen = true }, onSave = vm::saveScheduleChange,
                onDelete = vm::deleteScheduleChange, onBack = { scheduleChangesOpen = false })
        } }
        return@pageContent
    }
    fun saveDiaryDraft(plan: DiaryImportPlan, corrections: Map<String, String>) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val (result, correctionsSaved) = withContext(Dispatchers.IO) {
                    val result = plan.write(vm.database)
                    result to runCatching { DiaryHandwriting.remember(context, corrections) }.isSuccess
                }
                pendingDiaryPlan = null
                diaryScanOpen = false
                LessonWidget.refresh(context)
                diaryReceipt = result.inserted
                if (!correctionsSaved) scope.launch {
                    snackbar.showSnackbar(w.t("Could not save word corrections.", "Исправления слов не удалось сохранить.", "Corecturile nu au putut fi salvate."))
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failure()
            } finally {
                busy = false
            }
        }
    }

    if (page == AppPage.DiaryScan) {
        BackHandler(enabled = pageActive) { diaryScanOpen = false }
        Scaffold(topBar = { LessonHeader(title = w.t("Diary scan", "Сканирование дневника", "Scanare agendă"), navigationIcon = {
            LessonIconButton(onClick = { diaryScanOpen = false }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi")) }
        }) }) { padding -> Box(Modifier.padding(padding)) {
            DiaryScanScreen(onBack = { diaryScanOpen = false }, knownSubjects = subjects.map { it.name },
                onDraft = { rows ->
                    fun subjectAt(date: LocalDate, number: Int): String? {
                        val day = date.toEpochDay()
                        val scheduled = timetable.lessonsOn(date, day in closedLessonDays || day in prefs.awayDays,
                            bellsByDay[day],
                        )
                        val effective = ScheduleChangeResolver.effective(scheduled, subjects, date, prefs.schoolClass, scheduleChanges)
                        val lesson = scheduled.getOrNull(number - 1) ?: return null
                        if (effective.lessons.none { it.id == lesson.id }) return null
                        val replacement = effective.replacementSubjectsByLessonId[lesson.id]?.name
                        return subjects.firstOrNull { it.name.equals(replacement, true) }?.name
                            ?: subjects.firstOrNull { it.id == lesson.subjectId }?.name
                    }
                    val reference = LocalDate.now()
                    val draftRows = rows.map { reconcileDiarySubject(it, reference, ::subjectAt) }
                    pendingDiaryPlan = DiaryDraft.fromRows(
                        draftRows, lessons.isNotEmpty(), prefs.gradeScale, subjects.mapTo(hashSetOf()) { it.name },
                    )
                })
        } }
        pendingDiaryPlan?.let { draft ->
            DiaryDraftDialog(draft, busy, onClose = { pendingDiaryPlan = null }, onSave = ::saveDiaryDraft)
        }
        return@pageContent
    }
    if (page == AppPage.StudyPack) {
        destinationStates.SaveableStateProvider(STUDY_PACK_DESTINATION) {
            StudyPackScreen(
                seed = requireNotNull(pack),
                onBack = ::closeStudyPack,
                onManageProvider = ::openStudyPackProvider,
                onOral = { prompt -> studyPackOralPrompt = prompt.take(4000) },
            )
        }
        return@pageContent
    }
    if (page == AppPage.MathSolver) {
        destinationStates.SaveableStateProvider("lesscalc-solver") {
            MathSolverDestination(
                initial = requireNotNull(mathProblem), schoolClass = prefs.schoolClass, onBack = ::closeMath,
                startWithCamera = mathStartWithCamera,
                onManageProvider = ::openStudyPackProvider,
                onAsk = { prompt ->
                    destinationStates.removeState("lesscalc-step-chat")
                    mathChatPrompt = prompt.take(4000)
                },
                onOpenStudyPack = { studyPackSeed = StudyPackSeed() },
            )
        }
        return@pageContent
    }
    if (page == AppPage.Image) {
        val book = requireNotNull(readingBook)
        if (pageActive) app.lesson.ai.LocalLessonImageViewer(Uri.parse(book.uri), book.title, close = { readingBookId = null })
        return@pageContent
    }
    if (page == AppPage.Document) {
        val readingBook = requireNotNull(readingBook)
        val homeworkPosition = rememberHomeworkStudyPosition(readingBook, homework, vm.database)
        Scaffold { padding ->
            Box(Modifier.padding(padding)) {
                DocumentReader(readingBook, handleBack = pageActive, onBack = { readingBookId = null }, initialPage = readingPage, onAskAtPosition = { position ->
                    scope.launch {
                        val smartRun = smartTodayVm.state.value.run?.takeUnless { it.finished }
                        if ((smartTodayOpen || smartTodayFromNotification) && smartRun != null) {
                            val page = position.page
                            if (page != null && page in 1..100_001) {
                                try {
                                    LessonChatStore(context).addSource(smartTodayChatId(smartRun.startedAt, smartRun.position),
                                        AiSourceRef(AiSourceKind.TEXTBOOK, readingBook.id.toString(),
                                            readingBook.title.take(160).ifBlank { w.t("Textbook", "Учебник", "Manual") }, AiPage(page - 1), position.section))
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) { failure() }
                            }
                            readingBookId = null
                            return@launch
                        }
                        // Keep the PDF as a reference until the user actually asks a question.
                        val textDocument = readingBook.mimeType.equals("text/plain", true) || readingBook.title.endsWith(".txt", true)
                        val selectedPage = if (textDocument) null else {
                            position.page?.let { ReaderPdfPage.from(readingBook, it, position.section) }
                                ?: run { failure(); return@launch }
                        }
                        val excerpt = position.page?.takeIf { textDocument }?.let { page ->
                            try {
                                vm.dao.bookTextPage(readingBook.id, page)?.text?.let { text ->
                                    if (position.section == null) text else app.lesson.ai.NotesRetriever.sectionExcerpt(
                                        position.section, app.lesson.ai.StudyNote(readingBook.id, readingBook.title, text, readingBook.id, page),
                                    )?.text
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (_: Exception) { null }
                        }
                        aiReaderPage = selectedPage
                        aiInitialPrompt = ""
                        aiLessonContext = if (selectedPage != null) position.topic else buildString {
                            append(readingBook.title)
                            position.page?.let { append(" · " + w.t("Page $it", "Страница $it", "Pagina $it")) }
                            if (position.topic.isNotBlank()) append("\n" + position.topic)
                            if (!excerpt.isNullOrBlank()) append("\n" + excerpt.take(3000))
                        }
                        aiLessonSubjectId = readingBook.subjectId
                        readingBookId = null
                        aiOpen = true
                    }
                }, onStudyPack = { page ->
                    if (page != null) readingPage = page - 1
                    openBookStudyPack(readingBook, page)
                }, homeworkPosition = homeworkPosition)
            }
        }
        return@pageContent
    }
    if (page == AppPage.Cards) {
        LessCardsScreen(vm.database.lessCardsDao(), prefs, onBack = { lessCardsOpen = false })
        return@pageContent
    }
    if (page == AppPage.QuickLesson) {
        BackHandler(enabled = pageActive) { quickLessonPage = if (quickLessonPage == 1) 0 else -1 }
        val page = inputs.quickPage
        Scaffold(snackbarHost = { LessonSnackbarHost(snackbar) }, topBar = {
            LessonHeader(title = if (page == 0) w.t("Lesson quick access", "Быстрый доступ", "Acces rapid") else w.t("Lesson study assistant", "Помощник по уроку", "Asistent pentru lecție"), navigationIcon = {
                LessonIconButton(onClick = { quickLessonPage = if (page == 1) 0 else -1 }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi"))
                }
            })
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (page == 0) LessonQuickAccessScreen(
                    aiLessonSessionKey, inputs.lessonContext.orEmpty(),
                    onLeaveLesson = if (quickAccessFromFocus) ({
                        lessonFocusPausedFor = aiLessonSessionKey
                        quickLessonPage = -1
                        tab = 0
                    }) else null,
                ) { quickLessonPage = 1 }
                else LessonStudyAssistantScreen(
                    sessionKey = aiLessonSessionKey,
                    lessonContext = inputs.lessonContext.orEmpty(),
                    subjectId = requireNotNull(inputs.lessonSubjectId),
                    subjectName = subjects.firstOrNull { it.id == inputs.lessonSubjectId }?.name.orEmpty(),
                    relatedTopics = homework.filter { it.subjectId == inputs.lessonSubjectId && (it.kind == "EXAM" || !it.completed) }
                        .sortedWith(compareByDescending<HomeworkEntity> { it.kind == "EXAM" }.thenBy { it.dueEpochDay })
                        .take(6)
                        .map { (if (it.kind == "EXAM") w.t("Test topic: ", "Контрольная: ", "Subiect test: ") else w.t("Homework: ", "Домашнее задание: ", "Temă: ")) + it.text },
                    onManageModel = { quickLessonPage = -1; aiOpen = true },
                    onAppBackground = { quickLessonPage = -1 },
                    onOpenBook = { bookId, pageNumber ->
                        quickLessonPage = -1
                        readingBookId = bookId
                        readingPage = (pageNumber - 1).coerceAtLeast(0)
                    }
                )
            }
        }
        return@pageContent
    }
    if (page == AppPage.Wear) {
        BackHandler(enabled = pageActive) { lessWearOpen = false }
        LessWearScreen(onBack = { lessWearOpen = false }, onOpenTimetable = { lessWearOpen = false; tab = 1 })
        return@pageContent
    }
    if (page == AppPage.Chat) {
        val closeChat: () -> Unit = when {
            currentMathPrompt != null -> ({ mathChatPrompt = null; destinationStates.removeState("lesscalc-step-chat") })
            oralPrompt != null -> ::closeStudyPackOralChat
            else -> ({ chatOpen = false })
        }
        BackHandler(enabled = pageActive, onBack = closeChat)
        Scaffold(topBar = {
            if (currentMathPrompt != null || oralPrompt != null) LessonHeader(
                title = if (currentMathPrompt != null) w.t("Discuss a step", "Обсудить шаг", "Discută un pas")
                    else w.t("Oral practice", "Устная тренировка", "Exersare orală"),
                navigationIcon = {
                    LessonIconButton(onClick = closeChat) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi"))
                    }
                },
            )
        }) { padding ->
            destinationStates.SaveableStateProvider(when {
                currentMathPrompt != null -> "lesscalc-step-chat"
                oralPrompt != null -> STUDY_PACK_ORAL_DESTINATION
                else -> "standalone-ai-chat"
            }) {
                Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                    LessonChatScreen(
                        onManageProvider = ::openStudyPackProvider,
                        onStudyPack = if (oralPrompt == null && currentMathPrompt == null) ({ studyPackSeed = StudyPackSeed() }) else null,
                        initialPrompt = currentMathPrompt ?: oralPrompt,
                        initialChatId = mathSourceChatId.takeIf { currentMathPrompt != null },
                        onSolveMath = if (currentMathPrompt == null && oralPrompt == null) ::openMath else null,
                        onClose = closeChat,
                        onOpenTextbook = { bookId, pageNumber ->
                            readingBookId = bookId
                            readingPage = (pageNumber - 1).coerceAtLeast(0)
                        },
                        welcomeQuestion = { chatId ->
                            lessonChatGreeting(prefs.studentName, homework, subjects, smartNow, chatId, w)
                        },
                    )
                }
            }
        }
        return@pageContent
    }
    if (page == AppPage.Grades) {
        BackHandler(enabled = pageActive) { gradeForecastOpen = false }
        Scaffold(topBar = {
            LessonHeader(title = gradeForecastTitle, navigationIcon = {
                LessonIconButton(onClick = { gradeForecastOpen = false }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.cancel)
                }
            })
        }) { padding ->
            destinationStates.SaveableStateProvider("grade-calculator") {
                val grades = vm.grades.collectDestinationState().value
                Box(Modifier.padding(padding)) {
                    if (grades == null) DestinationLoading()
                    else GradeForecast(subjects, grades, forecastSubject, prefs.gradeScale)
                }
            }
        }
        return@pageContent
    }
    if (page == AppPage.Tools) {
        val close = { if (!aiOpen) calculatorOpen = false; aiOpen = false; aiLessonContext = null; aiLessonSubjectId = null; aiReaderPage = null; stepSuggestionId = null; aiInitialPrompt = "" }
        BackHandler(enabled = pageActive, onBack = close)
        Scaffold(snackbarHost = { LessonSnackbarHost(snackbar) }, topBar = {
            LessonHeader(title = if (inputs.aiProvider) "AI Engine" else calculatorTitle, navigationIcon = {
                LessonIconButton(onClick = close) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi"))
                }
            })
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (inputs.aiProvider) AiScreen(
                    lessonContext = inputs.lessonContext,
                    lessonSubjectId = inputs.lessonSubjectId,
                    readerPage = inputs.readerPage,
                    initialPrompt = inputs.initialPrompt,
                    onInitialPromptConsumed = { aiInitialPrompt = "" },
                    onAutoAnalysisResult = analysis@{ answer ->
                        val target = stepSuggestionId ?: return@analysis
                        close()
                        val steps = HomeworkSteps.parseSuggestion(answer)
                        val task = homework.firstOrNull { it.id == target }
                        if (task != null && steps.isNotEmpty()) {
                            form = EditRequest("homework", task, proposedSteps = steps.joinToString("\n"))
                        } else scope.launch {
                            snackbar.showSnackbar(w.t("No usable subtasks. Try again or add them manually.",
                                "Не удалось разобрать подзадачи. Попробуйте ещё раз или добавьте их вручную.",
                                "Subsarcinile nu au putut fi citite. Încearcă din nou sau adaugă-le manual."))
                        }
                    },
                    onOpenBook = { bookId, pageNumber ->
                        close()
                        readingBookId = bookId
                        readingPage = (pageNumber - 1).coerceAtLeast(0)
                    })
                else destinationStates.SaveableStateProvider("calculator") {
                    val history by vm.calculatorHistory.collectAsStateWithLifecycle()
                    CalculatorScreen(prefs, history, vm::saveCalculation,
                        onSolveProblem = { openMath(it) }, onScanProblem = {
                            openMath("")
                            mathStartWithCamera = true
                        })
                }
            }
        }
        return@pageContent
    }
    val currentDay = clock.value.toLocalDate()
    val currentEpoch = currentDay.toEpochDay()
    val currentClosed = currentEpoch in closedLessonDays || currentEpoch in prefs.awayDays
    val currentBell = bellsByDay[currentEpoch]
    val currentSchedule = remember(timetable, currentDay, currentClosed, currentBell, subjects, prefs.schoolClass, scheduleChanges) {
        val scheduled = timetable.lessonsOn(currentDay, currentClosed, currentBell)
        ScheduleChangeResolver.effective(scheduled, subjects, currentDay, prefs.schoolClass, scheduleChanges)
    }
    val currentLessonState = LessonTimetable.contextState(currentSchedule.lessons, clock.value.hour * 60 + clock.value.minute)
    val activeLessonNow = (currentLessonState as? LessonContextState.Active)?.lesson
    fun openQuickLesson(lesson: LessonEntity, fromFocus: Boolean = false) {
        quickAccessFromFocus = fromFocus
        aiLessonSubjectId = lesson.subjectId
        val scheduleForLesson = timetable.lessonsOn(currentDay, currentDay.toEpochDay() in closedLessonDays, bellsByDay[currentDay.toEpochDay()])
        val subjectName = ScheduleChangeResolver.effective(scheduleForLesson, subjects, currentDay, prefs.schoolClass, scheduleChanges).replacementSubjectsByLessonId[lesson.id]?.name
            ?: subjects.firstOrNull { it.id == lesson.subjectId }?.name.orEmpty()
        aiLessonContext = "$subjectName · ${time(lesson.startMinute)}–${time(lesson.startMinute + lesson.durationMinutes)}"
        aiLessonSessionKey = lessonFocusKey(lesson.id, currentDay)
        quickLessonPage = 0
    }
    val lessonKey = activeLessonNow?.let { lessonFocusKey(it.id, currentDay) }
    val focusPaused = lessonKey != null && lessonFocusPausedFor == lessonKey
    val activeLessonFocus = !focusPaused && tab == 0 && activeLessonNow != null && !settings && !aiOpen && quickLessonPage < 0 &&
        !diaryScanOpen && !calculatorOpen && form == null && readingBookId == null &&
        currentDay.toEpochDay() !in prefs.awayDays
    val showDock = !settings && !activeLessonFocus
    val dockBackdrop = rememberDockBackdrop(showDock)
    var compactDock by remember { mutableStateOf(false) }
    val dockProgress = animateFloatAsState(
        targetValue = if (compactDock) 1f else 0f,
        animationSpec = if (prefs.reducedMotion) snap() else spring(dampingRatio = .78f, stiffness = 360f),
        label = "dock-collapse",
    )
    val density = LocalDensity.current
    val dockScrollConnection = remember(tab, showDock, density) {
        object : NestedScrollConnection {
            private var distance = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!showDock || tab !in 0..2) return Offset.Zero
                if (available.y > 0.5f) {
                    // A downward pull at the start of the list always restores the full dock.
                    compactDock = false
                    distance = 0f
                } else if (source == NestedScrollSource.UserInput && kotlin.math.abs(consumed.y) > 0.5f) {
                    val delta = consumed.y
                    if (distance * delta < 0f) distance = 0f
                    distance += delta
                    val collapseThreshold = with(density) { 34.dp.toPx() }
                    val expandThreshold = with(density) { 24.dp.toPx() }
                    if (distance <= -collapseThreshold || distance >= expandThreshold) {
                        compactDock = distance < 0f
                        distance = 0f
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                distance = 0f
                return Velocity.Zero
            }
        }
    }
    LaunchedEffect(tab, showDock) { compactDock = false }
    val backOffset = remember { Animatable(0f) }
    var fingerBackOffset by remember { mutableFloatStateOf(0f) }
    var trackingBack by remember { mutableStateOf(false) }
    var backReturn by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val rtlNavigation = LocalLayoutDirection.current == LayoutDirection.Rtl
    val tabEase = CubicBezierEasing(.25f, 1f, .5f, 1f)
    PredictiveBackHandler(enabled = pageActive && !drawerVisible && !settings && tab != 0) { events ->
        val heldPosition = if (trackingBack) fingerBackOffset else backOffset.value
        backReturn?.cancel()
        backOffset.stop()
        fingerBackOffset = heldPosition
        var start: Float? = null
        trackingBack = true
        try {
            events.collect { event ->
                val initial = start ?: event.touchX.also { start = it }
                fingerBackOffset = if (prefs.reducedMotion) 0f else heldPosition + event.touchX - initial
            }
            fingerBackOffset = 0f
            backOffset.snapTo(0f)
            tab = 0
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            val position = fingerBackOffset
            if (position != 0f) backReturn = scope.launch {
                backOffset.snapTo(position)
                trackingBack = false
                backOffset.animateTo(0f, spring(dampingRatio = .91f, stiffness = 420f))
            } else trackingBack = false
            throw cancelled
        } finally {
            if (fingerBackOffset == 0f) trackingBack = false
        }
    }
    if (holidayPicker) HolidayCalendar(
        today,
        initialRange = editingHolidayKey?.let(::parseHoliday),
        onRemove = if (editingHolidayKey == null) null else ({ updateHolidays(null) }),
        onDismiss = { if (!updatingHolidays) holidayPicker = false },
    ) { start, end -> updateHolidays(start..end) }
    BackHandler(enabled = pageActive && drawerVisible) { closeDrawer() }
    if (page == AppPage.Guide) {
        LessonOnboardingScreen(
            preferences = prefs,
            initialName = onboardingName,
            initialClass = onboardingClass,
            onComplete = { name, schoolClass, theme, accent, gradeScale ->
                onboardingOpen = false
                onboardingSeen = true
                context.getSharedPreferences("lesson-first-run", android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean("product-tour-seen", true).apply()
                onboardingName = name
                onboardingClass = schoolClass
                vm.preferences(prefs.copy(
                    studentName = name,
                    schoolClass = schoolClass,
                    theme = theme,
                    accent = accent ?: prefs.accent,
                    customAccentColor = if (accent == null) prefs.customAccentColor else null,
                    profileSetupComplete = true,
                    gradeScale = gradeScale,
                ))
            },
        )
        return@pageContent
    }

    val homeworkPageControls = if (tab == 1 && !settings && form == null && !drawerVisible && !addMenu) {
        val books by vm.books.collectDestinationState()
        rememberHomeworkPageControls(vm.database, books.orEmpty(), onOpen = { page ->
            readingPage = requireNotNull(page.source.page).pdfIndex
            readingBookId = page.book.id
        }, onMessage = { message -> scope.launch { snackbar.showSnackbar(message) } })
    } else null

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clipToBounds()) {
    Box(Modifier.fillMaxSize().graphicsLayer {
        val backTranslation = if (trackingBack) fingerBackOffset else backOffset.value
        val drawerShift = if (reduceDrawerMotion) 0f else drawerPageShift(size.width, drawerProgress(), rtlNavigation)
        translationX = backTranslation + drawerShift
        clip = true
    }.lessonDrawerBackdrop(drawerBackdrop)) {
    GraphiteNavigation(
        page = inputs.settingsShown,
        backPage = if (inputs.settingsShown) false else null,
        backEnabled = !drawerVisible,
        onBack = { settings = false },
    ) { showSettings ->
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(dockScrollConnection).lessonDockBackdrop(dockBackdrop)
            .background(MaterialTheme.colorScheme.background),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = {
            LessonSnackbarHost(snackbar, Modifier.padding(bottom = if (showDock) lessonDockClearance() else 0.dp))
        },
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        Column(
            Modifier.fillMaxSize()
                // Let the timetable scroll beneath the floating dock and into the gesture inset.
                // Its own list content padding keeps the final row reachable above the dock.
                .padding(
                    start = padding.calculateLeftPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                    end = padding.calculateRightPadding(layoutDirection),
                    bottom = if (!showSettings && !activeLessonFocus) 0.dp else padding.calculateBottomPadding()
                )
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 900.dp)
                .fillMaxHeight()
        ) {
            if (!activeLessonFocus) {
            val title = if (showSettings) w.settings else listOf(w.today, w.planner, w.progress, w.library)[tab]
            val detail = if (!showSettings && tab == 0) {
                remember(today, w.locale) {
                    today.format(DateTimeFormatter.ofPattern("EEE, d MMM", w.locale))
                        .replaceFirstChar { it.titlecase(w.locale) }
                }
            } else null
            LessonMainHeader(title, detail) {
                if (showSettings) {
                    LessonIconButton(onClick = { settings = false }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.cancel)
                    }
                } else {
                    if (tab == 0) LessonIconButton(onClick = { homeWidgetsOpen = true }) {
                        Icon(Icons.Outlined.Widgets, w.t("Customize home screen", "Настроить главный экран", "Configurează ecranul principal"))
                    }
                    if (subjects.isNotEmpty() || tab >= 2) LessonIconButton(onClick = { addMenu = true }) {
                        Icon(Icons.Outlined.Add, w.add, tint = MaterialTheme.colorScheme.primary)
                    }
                    var more by remember { mutableStateOf(false) }
                    Box {
                        LessonIconButton(onClick = { more = true }) {
                            Icon(Icons.Outlined.MoreHoriz, w.t("More actions", "Другие действия", "Alte acțiuni"))
                        }
                        LessonOverflowMenu(expanded = more, onDismissRequest = { more = false }) {
                            LessonDropdownMenuItem(
                                text = { Text(w.t("Scan diary", "Сканировать дневник", "Scanează agenda")) },
                                leadingIcon = { Icon(Icons.Outlined.DocumentScanner, null) },
                                onClick = { more = false; diaryScanOpen = true },
                            )
                            LessonDropdownMenuItem(
                                text = { Text(w.settings) },
                                leadingIcon = { Icon(Icons.Outlined.Tune, null) },
                                onClick = { more = false; settings = true },
                            )
                        }
                    }
                }
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if(showSettings) {
                SettingsScreen(prefs,{vm.preferences(it)},onExport={backupPassword="";exportPasswordDialog=true},onImport={import.launch(arrayOf("application/json","text/plain"))},canRecover=vm.repository.hasRecoverySnapshot(),onRecover={confirmRecovery=true},dndAccessGranted=dndAccess,onRequestDndAccess={requestDndAccess()},onRequestPreciseSchedule={
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) runCatching {
                        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                    }
                },temporaryBellOverrides=temporaryBellOverrides,onSetTemporaryBellOverrideRange=vm::setTemporaryBellOverrideRange,onDeleteTemporaryBellOverride=vm::clearTemporaryBellOverride,hasTimetableData=lessons.isNotEmpty(),onOpenHomeWidgets={homeWidgetsOpen=true},onOpenAiProvider={settings=false;aiOpen=true;aiLessonContext=null;aiLessonSubjectId=null},onReplayGuide={onboardingName=prefs.studentName;onboardingClass=prefs.schoolClass;onboardingOpen=true},onSaveProfile=vm::saveProfile,onOpenUpdates={updatesOpen=true},
                    onOpenTimetable = { settings = false; tab = 1 })
            } else {
                val bellOverridesByDay = remember(temporaryBellOverrides) { temporaryBellOverrides.associateBy { it.epochDay } }
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        if (prefs.reducedMotion) fadeIn(tween(90)) togetherWith fadeOut(tween(90))
                        else {
                            val direction = (if (targetState > initialState) 1 else -1) * if (rtlNavigation) -1 else 1
                            (fadeIn(tween(140, easing = tabEase)) + slideInHorizontally(tween(140, easing = tabEase)) { direction * it / 40 }) togetherWith
                                (fadeOut(tween(100, easing = tabEase)) + slideOutHorizontally(tween(140, easing = tabEase)) { -direction * it / 40 })
                        }
                    },
                    label = "main-tab-transition"
                ) { destinationTab ->
                // AnimatedContent keeps both tabs composed during the crossfade; each destination
                // therefore needs its own saveable-state key even though Today and Planner share UI.
                destinationStates.SaveableStateProvider(destinationTab.toString()) { when(destinationTab) {
                    0, 1 -> {
                        // Keep one list and one accessibility tree when the selected day changes.
                        val displayedDay = if (destinationTab == 1) plannerDate else today.toEpochDay()
                        PlannerScreen(
                        subjects, lessons, homework, displayedDay,
                        temporaryBellOverrides = bellOverridesByDay,
                        onOpenHolidays = { editingHolidayKey = null; holidayPicker = true },
                        holidayPeriods = knownHolidays,
                        onEditHoliday = { period ->
                            editingHolidayKey = "${period.first}:${period.last}"
                            holidayPicker = true
                        },
                        holidayRange = upcomingHoliday,
                        onHolidayHomework = { day -> form = EditRequest("homework", initialDueDay = day) },

                        onExtraHomework = { extra, day ->
                            val subjectId = subjects.firstOrNull { it.name.equals(extra.title.trim(), ignoreCase = true) }?.id
                            form = EditRequest("homework", initialSubjectId = subjectId ?: 0L, initialDueDay = day)
                        },
                        onDate = { plannerDate = it; if (tab == 0) tab = 1 },
                        todayMode = destinationTab == 0,
                        daySwipeEnabled = destinationTab == 1 && displayedDay == plannerDate,
                        onAdd = { add(it) }, onEdit = { form = it }, onDelete = { remove(it) },
                        onReorderLesson = { swapLessonId = it.id },
                        onSuggestSteps = { task ->
                            stepSuggestionId = task.id
                            aiLessonSubjectId = task.subjectId
                            aiLessonContext = null
                            aiInitialPrompt = AiPromptRegistry.homeworkSteps(w.locale.displayLanguage, task.text)
                            aiOpen = true
                        },
                        onCheckStep = { task, index, checked ->
                            scope.launch {
                                try {
                                    val steps = HomeworkSteps.decode(task.stepsJson).toMutableList()
                                    steps[index] = steps[index].copy(done = checked)
                                    vm.dao.updateHomeworkSteps(task.id, task.stepsJson, HomeworkSteps.encode(steps))
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) { failure() }
                            }
                        },
                        assignmentView = prefs.assignmentView,
                        onAssignmentView = { vm.saveAssignmentView(it) },
                        onAssignmentDeadline = { task, day ->
                            scope.launch {
                                try { vm.dao.setHomeworkDueDay(task.id, day) }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (_: Exception) { failure() }
                            }
                        },
                        onAssignmentImportance = { task, importance ->
                            scope.launch {
                                try { vm.dao.setHomeworkImportance(task.id, importance) }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (_: Exception) { failure() }
                            }
                        },
                        onAddAssignmentStep = { task, text ->
                            scope.launch {
                                try {
                                    val steps = HomeworkSteps.decode(task.stepsJson)
                                    if (steps.size < HomeworkSteps.limit && steps.none { it.text == text }) {
                                        if (vm.dao.updateHomeworkSteps(task.id, task.stepsJson,
                                                HomeworkSteps.encode(steps + HomeworkStep(text))) == 0) failure()
                                    }
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Exception) { failure() }
                            }
                        },
                        onToggle = { toggle(it) }, clock = clock, closedLessonDays = closedLessonDays,
                        onSetLessonDayClosed = { day, closed ->
                            val owned = holidayStore.getStringSet("owned-days", emptySet()).orEmpty()
                            holidayStore.edit().putStringSet("owned-days", owned - day.toString()).apply()
                            vm.setLessonDayClosed(day, closed)
                        },
                        // The enclosing full-screen Box owns this gesture so side gutters on
                        // wide screens and all nested lesson content use the same hit area.
                        quickLessonGestureEnabled = prefs.quickLessonGesture,
                        onStudyLesson = { openQuickLesson(it) },
                        onQuickAccess = { openQuickLesson(it, fromFocus = true) },
                        showLessonFocus = !focusPaused,
                        // The outgoing page/day must not own Back or a second exit action.
                        onLeaveLessonFocus = if (activeLessonFocus && pageActive && !drawerVisible && displayedDay == currentEpoch) {
                            { lessonFocusPausedFor = lessonKey }
                        } else null,
                        onResumeLessonFocus = { lessonFocusPausedFor = null },
                        onPrepareExam = ::openAssignmentStudyPack,
                        onAssignmentStudyPack = ::openAssignmentStudyPack,
                        onAssignmentMath = { openMath(it.text) },
                        homeworkPageAction = { task ->
                            if (destinationTab == 1 && displayedDay == plannerDate) {
                                homeworkPageControls?.let { HomeworkPageIcon(task, it) }
                            }
                        },
                        smartToday = { SmartTodayCard(smartTodayVm) { smartTodayOpen = true } },
                        onTodayStudyPack = { subject ->
                            studyPackSeed = StudyPackSeed(subject = subject?.name.orEmpty(), subjectId = subject?.id)
                        },
                        onContinueExamBreak = { task, endedLesson ->
                            aiLessonSubjectId = task.subjectId
                            val subjectName = subjects.firstOrNull { it.id == task.subjectId }?.name.orEmpty()
                            val due = task.dueEpochDay.takeUnless { it == NO_HOMEWORK_DEADLINE }
                                ?.let { LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofPattern("d MMMM yyyy", w.locale)) }
                                ?: w.t("No due date", "Без срока", "Fără termen")
                            aiLessonContext = "EXAM_PREP:$subjectName · ${task.text} · $due · break after ${time(endedLesson.startMinute)}–${time(endedLesson.startMinute + endedLesson.durationMinutes)}"
                            aiLessonSessionKey = "exam:${task.id}"
                            quickLessonPage = 1
                        },
                        showHomeTimetable = prefs.homeTimetable,
                        showHomeAssignments = prefs.homeAssignments,
                        homeAssignmentsFirst = prefs.homeAssignmentsFirst,
                        scheduleChanges = scheduleChanges,
                        schoolClass = prefs.schoolClass,
                        homeWidgetOrder = prefs.homeWidgets,
                        homeWidgetSizes = prefs.homeWidgetSizes,
                        customHomeWidgetTitle = prefs.customHomeWidgetTitle,
                        customHomeWidgetBody = prefs.customHomeWidgetBody,
                        extraClasses = prefs.extraClasses,
                        onAddExtraClass = { openExtraClass(LocalDate.ofEpochDay(displayedDay)) },
                        onEditExtraClass = { openExtraClass(LocalDate.ofEpochDay(displayedDay), it) },
                        onDeleteExtraClass = { id -> extraClassToDelete = prefs.extraClasses.firstOrNull { it.id == id } },
                        awayDays = prefs.awayDays,
                        onToggleAway = { epochDay ->
                            val updated = if (epochDay in prefs.awayDays) prefs.awayDays - epochDay else prefs.awayDays + epochDay
                            vm.preferences(prefs.copy(awayDays = updated))
                            app.lesson.system.LessonWidget.refresh(context)
                        },
                        onOpenHomeWidget = { id -> when (id) {
                            "schedule", "assignments" -> { plannerDate = today.toEpochDay(); tab = 1 }
                            "substitutions" -> scheduleChangesOpen = true
                            "quick_ai" -> { aiLessonContext = null; aiLessonSubjectId = null; aiOpen = true }
                            "ai_custom" -> { aiInitialPrompt = "Раскрой и обнови виджет «${prefs.customHomeWidgetTitle}»: ${prefs.customHomeWidgetBody}"; aiLessonContext = null; aiLessonSubjectId = null; aiOpen = true }
                            "lesscards" -> lessCardsOpen = true
                            "grades" -> tab = 2
                            "notes" -> tab = 3
                            "exams" -> homework.filter { it.kind == "EXAM" && !it.completed && it.dueEpochDay != NO_HOMEWORK_DEADLINE && it.dueEpochDay >= today.toEpochDay() }
                                .minByOrNull { it.dueEpochDay }?.let(::openAssignmentStudyPack)
                        } }
                    )
                    }
                    2 -> {
                        val grades = vm.grades.collectDestinationState().value
                        if (grades == null) DestinationLoading()
                        else ProgressScreen(subjects, grades, onAdd = { add(it) }, onEdit = { form = it },
                            onDelete = { remove(it) }, onForecast = { forecastSubject = it; gradeForecastOpen = true })
                    }
                    3 -> {
                        val notes = vm.notes.collectDestinationState().value
                        val books = vm.books.collectDestinationState().value
                        val bookIndexes = vm.bookIndexes.collectDestinationState().value
                        if (notes == null || books == null || bookIndexes == null) DestinationLoading()
                        else LibraryScreen(
                            notes, books, subjects, query, { query = it },
                            indexes = bookIndexes, indexingIds = indexingIds,
                            onAdd = { add("note") },
                            onImport = { id -> importSubject = id; bookImport.launch(arrayOf("application/pdf", "text/plain", "image/*", "application/epub+zip", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")) },
                            onEdit = { form = EditRequest("note", it) },
                            onNoteAssignment = { draft -> if (form == null) form = draft },
                            onDelete = { remove(it) },
                            onBookStudyPack = { openBookStudyPack(it) },
                            onOpen = { book, page ->
                                if (book.mimeType.equals("application/pdf", ignoreCase = true) ||
                                    book.title.endsWith(".pdf", ignoreCase = true) ||
                                    book.mimeType.equals("text/plain", ignoreCase = true) ||
                                    book.title.endsWith(".txt", ignoreCase = true)) {
                                    readingPage = if (page < 0) lastReadPage(context, book) ?: readStudyPosition(context, book)?.page?.minus(1) ?: 0 else page
                                    readingBookId = book.id
                                } else {
                                    try {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW)
                                                .setDataAndType(Uri.parse(book.uri), book.mimeType)
                                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        )
                                    } catch (e: Exception) { failure() }
                                }
                            },
                            onAssign = { book, subject -> scope.launch {
                                try { vm.dao.setBookSubject(book.id, subject) } catch (e: Exception) { failure() }
                            } },
                            onIndex = { book ->
                                if (book.id !in indexingIds) {
                                    indexingIds = indexingIds + book.id
                                    scope.launch {
                                        try {
                                            val result = LocalDocumentText.extract(context, Uri.parse(book.uri), book.mimeType, book.title)
                                            val status = when (result) {
                                                is DocumentTextExtraction.Success -> BookTextIndexStatus.READY
                                                DocumentTextExtraction.NoText -> BookTextIndexStatus.NO_TEXT
                                                DocumentTextExtraction.Unsupported -> BookTextIndexStatus.UNSUPPORTED
                                                else -> BookTextIndexStatus.FAILED
                                            }
                                            val extracted = (result as? DocumentTextExtraction.Success)?.pages.orEmpty()
                                            val pages = extracted.mapNotNull {
                                                it.text.take(BookTextPage.MAX_PAGE_CHARACTERS).takeIf(String::isNotBlank)
                                                    ?.let { text -> BookTextPage(it.pageIndex + 1, text) }
                                            }
                                            val truncated = (result as? DocumentTextExtraction.Success)?.truncated == true ||
                                                extracted.any { it.text.length > BookTextPage.MAX_PAGE_CHARACTERS }
                                            vm.repository.replaceBookTextIndex(book, status, pages, truncated)
                                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                        catch (e: Exception) { failure() }
                                        finally { indexingIds = indexingIds - book.id }
                                    }
                                }
                            },
                            search = { text, subject -> vm.repository.searchBookText(text, subjectId = subject) },
                            onAi = { aiOpen = true },
                            onGradeForecast = { forecastSubject = 0L; gradeForecastOpen = true }
                        )
                    }
                } }
                }
            }
        }
    }
    if (!showSettings && !activeLessonFocus) {
        LessonDock(
            modifier = Modifier.align(Alignment.BottomCenter),
            collapseProgress = dockProgress,
            backdrop = dockBackdrop,
            selected = if (tab < 3) tab else -1,
            onSelect = { tab = it; query = "" },
            onMenu = { mainMenu = true },
            reducedMotion = prefs.reducedMotion,
            menuOpen = mainMenu,
        )
    }
    }
    }
    }
    if (drawerVisible) LessonMenu(
        options = listOf(
            LessonMenuOption(
                w.t(if (today.toEpochDay() in prefs.awayDays) "I'm recovered" else "Pause lessons · I'm sick", if (today.toEpochDay() in prefs.awayDays) "Я выздоровел" else "Я болею сегодня", if (today.toEpochDay() in prefs.awayDays) "M-am însănătoșit" else "Pauză · sunt bolnav"),
                if (today.toEpochDay() in prefs.awayDays) Icons.Outlined.CheckCircle else Icons.Outlined.EventBusy
            ) {
                val day = today.toEpochDay()
                vm.preferences(prefs.copy(awayDays = if (day in prefs.awayDays) prefs.awayDays - day else prefs.awayDays + day))
                mainMenu = false
            },
            LessonMenuOption(w.library, Icons.Outlined.AutoStories, selected = tab == 3) { tab = 3 },
            LessonMenuOption("LessNotes", Icons.Outlined.Insights) { forecastSubject = 0L; gradeForecastOpen = true },
            LessonMenuOption("LessCards", Icons.Outlined.Style) { lessCardsOpen = true },
            LessonMenuOption("AlarmLess", Icons.Outlined.Alarm) { alarmLessOpen = true },
            LessonMenuOption("LessUpdate", Icons.Outlined.Notifications) { lessUpdateOpen = true },
            LessonMenuOption("Smart Today", Icons.Outlined.AutoAwesome) { smartTodayOpen = true },
            LessonMenuOption(calculatorTitle, Icons.Outlined.Calculate) { calculatorOpen = true },
            LessonMenuOption(w.t("AI Chat", "Чат с ИИ", "Chat cu AI"), Icons.Outlined.ChatBubbleOutline) { chatOpen = true },
            LessonMenuOption("LessWear", Icons.Outlined.Watch) { lessWearOpen = true },
            LessonMenuOption("AI Engine", Icons.Outlined.AutoAwesome) { aiLessonContext = null; aiLessonSubjectId = null; aiOpen = true },
            LessonMenuOption(w.t("Scan school diary", "Сканировать дневник", "Scanează agenda"), Icons.Outlined.DocumentScanner) { diaryScanOpen = true },
            LessonMenuOption(w.t("App guide", "Обучение", "Ghidul aplicației"), Icons.Outlined.MenuBook) { onboardingName=prefs.studentName;onboardingClass=prefs.schoolClass;onboardingOpen=true },
            LessonMenuOption(w.t("Substitutions", "Замены уроков", "Înlocuiri de orar"), Icons.Outlined.Schedule) { scheduleChangesOpen = true },
            LessonMenuOption(w.t("Arrange home widgets", "Настроить виджеты главной", "Configurează widgeturile"), Icons.Outlined.Widgets) { homeWidgetsOpen = true },
            LessonMenuOption(w.settings, Icons.Outlined.Tune, selected = settings) { settings = true },
            LessonMenuOption(w.add, Icons.Outlined.Add) { addMenu = true }
        ),
        progress = drawerProgress,
        backdrop = drawerBackdrop,
        isOpen = mainMenu,
        isDragging = drawerDragging,
        onDragStart = {
            drawerDrag = drawerProgress()
            drawerVelocity = 0f
            drawerDragging = true
        },
        onDrag = { delta ->
            drawerDrag?.let { if (drawerDragging) drawerDrag = (it + delta).coerceIn(0f, 1f) }
        },
        onDragEnd = { velocity ->
            if (drawerDragging) {
                drawerVelocity = velocity.coerceIn(-3f, 3f)
                if ((drawerDrag ?: drawerProgress()) < .72f || velocity < -.8f) closeDrawer()
                else drawerDragging = false
            }
        },
        onDismiss = { closeDrawer() },
        onSelect = { entry ->
            drawerAction = entry.open
            closeDrawer()
        },
    )
    }
    if(addMenu) ModalBottomSheet(onDismissRequest={addMenu=false},containerColor=MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal=24.dp).padding(bottom=32.dp)) {
            Text(w.t("Make room for learning","Всё для учёбы","Totul pentru studiu"),fontSize=24.sp,fontWeight=FontWeight.Medium)
            Spacer(Modifier.height(12.dp))
            listOf(
                "subject" to w.subject,
                "lesson" to w.lesson,
                "homework" to w.homework,
                "grade" to w.grade,
                "note" to w.note,
                "extra_class" to w.t("Extra class", "Дополнительное занятие", "Lecție suplimentară")
            ).forEach{(type,title)->
                ListItem(headlineContent={Text(title)},leadingContent={Icon(when(type){"subject"->Icons.Outlined.Palette;"lesson","extra_class"->Icons.Outlined.Schedule;"homework"->Icons.AutoMirrored.Outlined.Assignment;"grade"->Icons.Outlined.Insights;else->Icons.AutoMirrored.Outlined.Notes},null)},modifier=Modifier.clickable {add(type)},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
            }
        }
    }
    form?.let { savedRequest ->
        val request = if (savedRequest.editing && savedRequest.entity == null) {
            val id = savedRequest.recordId
            savedRequest.copy(entity = when (savedRequest.type) {
                "subject" -> subjects.firstOrNull { it.id == id }
                "lesson" -> lessons.firstOrNull { it.id == id }
                "homework" -> homework.firstOrNull { it.id == id }
                "grade" -> vm.grades.collectDestinationState().value?.firstOrNull { it.id == id }
                "note" -> vm.notes.collectDestinationState().value?.firstOrNull { it.id == id }
                else -> null
            })
        } else savedRequest
        if(!request.editing||request.entity!=null) editorStates.SaveableStateProvider(editorKey(request)) { EditSheet(request,subjects,selectedDate,onDismiss={finishForm()},onSave={entity->
        when(entity) {is SubjectEntity->vm.dao.upsertSubject(entity);is LessonEntity->vm.dao.upsertLesson(entity);is HomeworkEntity->vm.dao.upsertHomework(entity);is GradeEntity->vm.dao.upsertGrade(entity);is NoteEntity->vm.dao.upsertNote(entity)}
        if (entity is SubjectEntity || entity is LessonEntity) LessonWidget.refresh(context)
    },onAddSubject={parentForm=request;form=EditRequest("subject")},onDeleteSubject={pendingSubjectDelete=it},timePresets=savedLessonTimes, defaultGradeScale = prefs.gradeScale, nextLessonDay = { subjectId ->
        (1L..62L).firstNotNullOfOrNull { offset ->
            val day = today.plusDays(offset)
            val epoch = day.toEpochDay()
            val scheduled = timetable.lessonsOn(day, epoch in closedLessonDays || epoch in prefs.awayDays,
                bellsByDay[epoch])
            ScheduleChangeResolver.effective(scheduled, subjects, day, prefs.schoolClass, scheduleChanges)
                .lessons.any { it.subjectId == subjectId }.let { if (it) epoch else null }
        }
    }, nextHomeworkLessonDay = { subjectId ->
        rememberNextAssignmentLesson(
            subjectId, clock.value, lessons, subjects, closedLessonDays, prefs.awayDays,
            bellsByDay, scheduleChanges, prefs.schoolClass,
        )
    }) } }
    swapLessonId?.let { id ->
        val first = lessons.firstOrNull { it.id == id }
        if (first != null) {
            val candidates = lessons.filter { it.id != id && it.dayOfWeek == first.dayOfWeek &&
                it.recurrence == first.recurrence && it.startMinute != first.startMinute }.sortedBy { it.startMinute }
            LessonDialog(
                scrollBody = false,
                onDismissRequest = { swapLessonId = null },
                title = { Text(w.t("Swap with…", "Поменять местами с…", "Schimbă locul cu…")) },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        if (candidates.isEmpty()) Text(w.t("There are no other lessons with this repeat pattern on that day.",
                            "На этот день нет других уроков с таким повтором.", "În acea zi nu sunt alte lecții cu aceeași repetare."))
                        candidates.forEach { other ->
                            val name = subjects.firstOrNull { it.id == other.subjectId }?.name.orEmpty()
                            LessonTextButton(onClick = {
                                swapLessonId = null
                                scope.launch {
                                    try {
                                        vm.swapLessonSlots(first, other)
                                        snackbar.showSnackbar(w.t("Lessons swapped", "Уроки поменялись местами", "Lecțiile au fost schimbate"))
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) { failure() }
                                }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text("${time(other.startMinute)} · $name")
                            }
                        }
                    }
                },
                confirmButton = { LessonTextButton(onClick = { swapLessonId = null }) { Text(w.cancel) } },
            )
        }
    }
    diaryReceipt?.let { DiaryReceiptDialog(it, onClose = { diaryReceipt = null }) }
    if (extraClassDialog) LessonDialog(
        scrollBody = false,
        onDismissRequest = { extraClassDialog = false },
        title = { Text(if (extraClassEditId != null) w.edit else w.t("Add an extra class", "Добавить дополнительное занятие", "Adaugă o lecție suplimentară")) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LessonTextField(extraClassTitle, { extraClassTitle = it.take(100); extraClassError = null }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(w.t("Activity or subject", "Занятие или предмет", "Activitate sau disciplină")) })
                LessonOutlinedButton(onClick = { extraClassDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                    Text((if (extraClassRepeat == ExtraClassRepeat.ONCE) w.t("Date", "Дата", "Data")
                        else w.t("Series starts", "Начало серии", "Începutul seriei")) + " · " +
                        LocalDate.parse(extraClassDate).format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", w.locale)))
                }
                Box {
                    LessonOutlinedButton(onClick = { extraClassRepeatPicker = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(extraClassRepeat.label(w))
                    }
                    LessonDropdownMenu(expanded = extraClassRepeatPicker, onDismissRequest = { extraClassRepeatPicker = false }) {
                        ExtraClassRepeat.entries.forEach { repeat ->
                            LessonDropdownMenuItem(text = { Text(repeat.label(w)) }, onClick = {
                                extraClassRepeat = repeat
                                extraClassRepeatPicker = false
                            })
                        }
                    }
                }
                if (extraClassRepeat == ExtraClassRepeat.ONCE) {
                    ExtraClassTimesEditor(extraDraft(7)) { updateExtraDraft(7, it); extraClassError = null }
                } else {
                    Text(w.t("Days of the week", "Дни недели", "Zilele săptămânii"), style = MaterialTheme.typography.titleSmall)
                    (0..6).chunked(4).forEach { days ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            days.forEach { index ->
                                val draft = extraDraft(index)
                                val day = DayOfWeek.of(index + 1)
                                LessonFilterChip(
                                    selected = draft.selected,
                                    onClick = { updateExtraDraft(index, draft.copy(selected = !draft.selected)); extraClassError = null },
                                    label = { Text(day.getDisplayName(TextStyle.SHORT, w.locale)) },
                                )
                            }
                        }
                    }
                    (0..6).filter { extraDraft(it).selected }.forEach { index ->
                        val day = DayOfWeek.of(index + 1).getDisplayName(TextStyle.FULL, w.locale)
                        Text(day.replaceFirstChar { it.titlecase(w.locale) }, style = MaterialTheme.typography.titleSmall)
                        ExtraClassTimesEditor(extraDraft(index)) { updateExtraDraft(index, it); extraClassError = null }
                    }
                }
                LessonTextField(extraClassLocation, { extraClassLocation = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(w.t("Place (optional)", "Место (необязательно)", "Loc (opțional)")) })
                extraClassError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            LessonButton(enabled = extraClassTitle.isNotBlank(), onClick = {
                runCatching {
                    val date = LocalDate.parse(extraClassDate.trim())
                    val weekly = if (extraClassRepeat == ExtraClassRepeat.ONCE) emptyMap()
                        else (0..6).filter { extraDraft(it).selected }.associate { it + 1 to extraDraft(it).toTime() }
                    val slot = if (extraClassRepeat == ExtraClassRepeat.ONCE) extraDraft(7).toTime()
                        else requireNotNull(weekly.values.firstOrNull())
                    ExtraClassEntry(
                        id = extraClassEditId ?: System.currentTimeMillis().coerceAtLeast(1L),
                        dateEpochDay = date.toEpochDay(),
                        title = extraClassTitle.trim(),
                        startMinute = slot.startMinute,
                        endMinute = slot.endMinute,
                        location = extraClassLocation.trim(),
                        repeat = extraClassRepeat,
                        weeklyTimes = weekly,
                        approximateStart = slot.approximateStart,
                        approximateEnd = slot.approximateEnd,
                    )
                }.onSuccess { item ->
                    vm.preferences(prefs.copy(extraClasses = (prefs.extraClasses.filterNot { it.id == item.id } + item).takeLast(50)))
                    extraClassDialog = false
                }.onFailure { extraClassError = w.t("Choose at least one day and enter valid times. The end must be after the start.", "Выбери хотя бы один день и проверь время. Окончание должно быть позже начала.", "Alege cel puțin o zi și verifică orele. Sfârșitul trebuie să fie după început.") }
            }) { Text(w.save) }
        },
        dismissButton = { LessonTextButton(onClick = { extraClassDialog = false }) { Text(w.cancel) } }
    )
    if (extraClassDatePicker) LessonCalendar(LocalDate.parse(extraClassDate), today,
        onDismiss = { extraClassDatePicker = false }) {
        extraClassDate = LocalDate.ofEpochDay(it).toString()
        extraClassDatePicker = false
    }
    extraClassToDelete?.let { entry ->
        LessonDialog(
            onDismissRequest = { extraClassToDelete = null },
            title = { Text(if (entry.repeat == ExtraClassRepeat.ONCE) w.delete else w.t("Delete the series?", "Удалить все повторы?", "Ștergi seria?")) },
            text = { Text(entry.title) },
            confirmButton = { LessonTextButton(onClick = {
                vm.preferences(prefs.copy(extraClasses = prefs.extraClasses.filterNot { it.id == entry.id }))
                extraClassToDelete = null
            }) { Text(w.delete) } },
            dismissButton = { LessonTextButton(onClick = { extraClassToDelete = null }) { Text(w.cancel) } },
        )
    }
    if(confirmRecovery)LessonDialog(onDismissRequest={if(!busy)confirmRecovery=false},title={Text(w.t("Undo last restore?","Отменить восстановление?","Anulezi ultima restaurare?"))},text={Text(w.t("Your current school data will be replaced by the snapshot from before the last restore.","Текущие учебные данные будут заменены копией, сохранённой перед последним восстановлением.","Datele curente vor fi înlocuite cu copia de dinaintea ultimei restaurări."))},confirmButton={LessonTextButton(enabled=!busy,onClick={scope.launch{busy=true;try{vm.repository.restorePrevious();confirmRecovery=false;LessonWidget.refresh(context);snackbar.showSnackbar(w.t("Previous data restored","Прежние данные восстановлены","Datele anterioare au fost restabilite"))}catch(e:Exception){failure()}finally{busy=false}}}){Text(w.undo)}},dismissButton={LessonTextButton(enabled=!busy,onClick={confirmRecovery=false}){Text(w.cancel)}})
    pendingSubjectDelete?.let { subject->LessonDialog(onDismissRequest={pendingSubjectDelete=null},title={Text(w.t("Delete subject?","Удалить предмет?","Ștergi disciplina?"))},text={Text(subject.name+"\n"+w.t("Linked lessons, assignments and grades will also be deleted. You can undo this action.","Связанные уроки, задания и оценки тоже будут удалены. Действие можно отменить.","Lecțiile, temele și notele asociate vor fi șterse. Poți anula acțiunea."))},confirmButton={LessonTextButton(onClick={pendingSubjectDelete=null;finishForm();remove(subject)}){Text(w.delete)}},dismissButton={LessonTextButton(onClick={pendingSubjectDelete=null}){Text(w.cancel)}}) }
    if (exportPasswordDialog || encryptedImport != null) {
        val creating = exportPasswordDialog
        fun dismissBackupPassword() {
            if (!busy) {
                exportPasswordDialog = false
                encryptedImport = null
                backupPassword = ""
            }
        }
        LessonDialog(
            onDismissRequest = ::dismissBackupPassword,
            title = { Text(w.t("Backup password", "Пароль резервной копии", "Parola copiei")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (creating) Text(w.t(
                        "Use at least 8 characters. You will need this password to restore your API keys and data.",
                        "Минимум 8 символов. Этот пароль понадобится, чтобы восстановить данные и API-ключи.",
                        "Folosește cel puțin 8 caractere. Parola va fi necesară pentru a restaura datele și cheile API.",
                    ))
                    LessonTextField(
                        value = backupPassword, onValueChange = { backupPassword = it.take(256) },
                        enabled = !busy, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                        ),
                        label = { Text(w.t("Password", "Пароль", "Parolă")) },
                    )
                }
            },
            confirmButton = {
                LessonTextButton(enabled = !busy && backupPassword.length >= 8, onClick = {
                    if (creating) {
                        exportPasswordDialog = false
                        export.launch("Lesson-${LocalDate.now()}.json")
                    } else {
                        val archive = encryptedImport
                        val password = backupPassword
                        if (archive != null) scope.launch {
                            busy = true
                            try {
                                val (snapshot, preview) = withContext(Dispatchers.IO) {
                                    val decoded = PortableLessonBackup.open(archive, password)
                                    decoded to LessonRepository.parseBackup(decoded.school)
                                }
                                portableImport = snapshot
                                pendingImport = snapshot.school to preview
                                encryptedImport = null
                                backupPassword = ""
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                backupPassword = ""
                                scope.launch { snackbar.showSnackbar(w.t(
                                    "Wrong password or invalid backup.", "Неверный пароль или повреждённая копия.", "Parolă greșită sau copie invalidă.",
                                )) }
                            } finally { busy = false }
                        }
                    }
                }) { Text(if (creating) w.save else w.t("Unlock", "Открыть копию", "Deblochează")) }
            },
            dismissButton = { LessonTextButton(onClick = ::dismissBackupPassword) { Text(w.cancel) } },
        )
    }
    pendingImport?.let { (json, preview) -> LessonDialog(onDismissRequest={if(!busy)pendingImport=null},title={Text(w.t("Restore backup?","Восстановить копию?","Restabilești copia?"))},text={Text("${preview.subjects.size} · ${w.subject}\n${preview.lessons.size} · ${w.lesson}\n${preview.homework.size} · ${w.homework}\n${preview.grades.size} · ${w.grade}\n${preview.notes.size} · ${w.note}\n${preview.lessonDayClosures.size} · ${w.lessonDayClosures}\n\n"+w.t("This replaces all school data. Export a current backup first. Linked files must still be accessible on this device.","Все учебные данные будут заменены. Сначала сохраните текущую копию. Файлы должны быть доступны на этом устройстве.","Toate datele școlare vor fi înlocuite. Exportă întâi o copie curentă. Fișierele trebuie să fie accesibile pe acest dispozitiv."))},confirmButton={LessonTextButton(enabled=!busy,onClick={scope.launch{busy=true;try{withContext(Dispatchers.IO){
        vm.repository.importJson(json)
        portableImport?.let { PortableLessonBackup.restore(context, it) }
    };portableImport=null;pendingImport=null;LessonWidget.refresh(context);snackbar.showSnackbar(w.t("Backup restored","Копия восстановлена","Copie restabilită"))}catch(e:Exception){failure()}finally{busy=false}}}){Text(w.t("Replace data","Заменить данные","Înlocuiește datele"))}},dismissButton={LessonTextButton(enabled=!busy,onClick={pendingImport=null;portableImport=null}){Text(w.cancel)}}) }

    }
}

@Composable fun SectionTitle(title:String,action:String?=null,onAction:()->Unit={}) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null) LessonTextButton(onClick = onAction) { Text(action) }
    }
}
@Composable fun EmptyPanel(title:String,description:String,button:String,onClick:()->Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical=12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.Outlined.AutoStories,null,tint=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp));Text(title.replace('\n',' '),style=MaterialTheme.typography.titleLarge,fontSize=21.sp,lineHeight=27.sp,letterSpacing=(-.4).sp)
        }
        Spacer(Modifier.height(8.dp));Text(description,fontSize=14.sp,color=MaterialTheme.colorScheme.onSurfaceVariant,lineHeight=21.sp)
        Spacer(Modifier.height(8.dp));LessonTextButton(
            onClick=onClick,
            modifier=Modifier.fillMaxWidth(),
            contentPadding=PaddingValues(horizontal=12.dp,vertical=10.dp)
        ) {
            Icon(Icons.Outlined.Add,null,modifier=Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(button,modifier=Modifier.weight(1f),softWrap=true)
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant,modifier=Modifier.padding(top=8.dp))
    }
}

@Composable
private fun LessonSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState, modifier) { data ->
        Snackbar(
            snackbarData = data,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            actionColor = MaterialTheme.colorScheme.primary,
            dismissActionContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable fun ItemMenu(onEdit:()->Unit,onDelete:()->Unit, extra: Pair<String, () -> Unit>? = null, actions: List<Pair<String, () -> Unit>> = emptyList(), modifier: Modifier = Modifier) {
    val w=LocalWords.current;var open by remember{mutableStateOf(false)}
    Box { LessonIconButton(onClick={open=true}, modifier = modifier){Icon(Icons.Outlined.MoreHoriz,w.t("More actions","Действия","Mai multe acțiuni"))}
        LessonOverflowMenu(expanded=open,onDismissRequest={open=false}) {
            LessonDropdownMenuItem(text={Text(w.edit)},onClick={open=false;onEdit()})
            (actions + listOfNotNull(extra)).forEach { (label, action) ->
                LessonDropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })
            }
            LessonDropdownMenuItem(text={Text(w.delete)},onClick={open=false;onDelete()})
        }
    }
}
fun time(minute:Int):String = "%02d:%02d".format(minute/60,minute%60)
