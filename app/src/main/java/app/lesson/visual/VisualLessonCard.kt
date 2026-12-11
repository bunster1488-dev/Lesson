package app.lesson.visual

import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonFilterChip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.ui.LessCalcGraph
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonSlider
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalLessonHaptics
import app.lesson.ui.LocalLessonReducedMotion
import app.lesson.ui.LocalWords
import app.lesson.ui.Words
import app.lesson.system.WearStudyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.NumberFormat
import java.util.UUID

private val sceneSaver = Saver<VisualSpec, String>(
    save = { it.json().toString() },
    restore = { runCatching { VisualSpec.parse(JSONObject(it)) }.getOrNull() },
)
private val positionSaver = Saver<VisualPosition, String>(
    save = { it.json().toString() },
    restore = { runCatching { VisualPosition.read(JSONObject(it)) }.getOrNull() },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VisualLessonCard(initial: VisualSpec, onAsk: ((String) -> Unit)? = null, saved: SavedVisual? = null) {
    val words = LocalWords.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = remember(context) { VisualLibrary(context) }
    var scene by rememberSaveable(initial, stateSaver = sceneSaver) { mutableStateOf(initial) }
    var position by rememberSaveable(initial, saved?.id, stateSaver = positionSaver) {
        mutableStateOf(saved?.position ?: VisualPosition(section = initial.section, diagonal = initial.diagonals))
    }
    val id = rememberSaveable(initial, saved?.id) { saved?.id ?: UUID.randomUUID().toString() }
    val motion = LocalLessonReducedMotion.current
    val haptics = LocalLessonHaptics.current
    val haptic = LocalHapticFeedback.current
    var full by rememberSaveable { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var savedPosition by remember { mutableStateOf(saved?.let { initial to it.position }) }
    var error by remember { mutableStateOf(false) }
    var wearing by remember { mutableStateOf(false) }
    var wearResult by remember { mutableStateOf<WearStudyStore.Result?>(null) }
    val diagram = rememberGraphicsLayer()

    val livePosition by rememberUpdatedState(position)
    fun change(next: VisualPosition) { position = next }
    fun tick() { if (haptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }

    LaunchedEffect(playing, motion, position.stage) {
        if (playing && !motion && position.stage < 2) {
            delay(800)
            change(livePosition.copy(stage = livePosition.stage + 1))
        } else if (playing) playing = false
    }
    val title = scene.title.ifBlank { words.visualTitle(scene.kind) }
    val format = remember(words.language) { NumberFormat.getNumberInstance(words.locale).apply {
        maximumFractionDigits = 3
        isGroupingUsed = false
    } }
    val graph = remember(scene) { scene.graph() }
    val number: (Double) -> String = { format.format(it) }
    val body: @Composable () -> Unit = {
        if (full) LessonTextButton(onClick = { full = false }) { Text(words.t("Close", "Закрыть", "Închide")) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (!full) LessonIconButton(onClick = { full = true }) {
                Icon(Icons.Outlined.OpenInFull, words.t("Full screen", "На весь экран", "Ecran complet"))
            }
        }
        Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).drawWithContent {
            diagram.record { this@drawWithContent.drawContent() }
            drawLayer(diagram)
        }) {
            if (graph != null) {
                LessCalcGraph(graph, viewport = position.graph, onViewportChanged = { change(position.copy(graph = it)) })
            } else {
                VisualGeometryCanvas(scene, position, title,
                    Modifier.fillMaxWidth().height(if (full) 320.dp else 235.dp)
                        .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .testTag("lesson_visual_canvas"), ::change)
            }
        }
        if (graph == null) {
            VisualMeasurements(scene, position, number)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                LessonTextButton(onClick = { change(position.copy(zoom = (position.zoom * 1.25f).coerceAtMost(4f))) }) {
                    Text(words.t("Zoom in", "Приблизить", "Mărește"))
                }
                LessonTextButton(onClick = { change(position.copy(zoom = (position.zoom / 1.25f).coerceAtLeast(.5f))) }) {
                    Text(words.t("Zoom out", "Отдалить", "Micșorează"))
                }
                if (scene.kind.solid) LessonTextButton(onClick = {
                    tick()
                    change(position.copy(yaw = (position.yaw + .5f) % 6.2831855f))
                }) { Text(words.t("Rotate", "Повернуть", "Rotește")) }
                LessonTextButton(onClick = {
                    change(position.copy(yaw = .65f, pitch = .52f, zoom = 1f, panX = 0f, panY = 0f, face = -1))
                }) { Text(words.t("Reset view", "Сбросить вид", "Resetează vederea")) }
            }
        }

        for (control in scene.controls) {
            val value = scene.value(control.id)
            val label = words.visualParameter(scene.kind, control.id)
            Text(label + "  " + number(value) + words.visualUnit(scene.unit), style = MaterialTheme.typography.bodyMedium)
            LessonSlider(value.toFloat(), onValueChange = {
                scene = scene.update(control.id, it.toDouble())
            }, valueRange = control.min.toFloat()..control.max.toFloat(),
                steps = if (control.id == "n") 8 else 0, onValueChangeFinished = ::tick,
                modifier = Modifier.semantics { contentDescription = label }.testTag("visual_parameter_" + control.id))
        }
        if (graph == null) {
            val labelAllowed = scene.kind !in listOf(VisualKind.SPHERE, VisualKind.CYLINDER, VisualKind.CONE)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (labelAllowed && scene.shows("vertices")) LessonFilterChip(position.labels, { change(position.copy(labels = !position.labels)); tick() },
                    label = { Text(words.t("Vertices", "Вершины", "Vârfuri")) })
                if (scene.kind.solid) {
                    if (scene.shows("hidden")) LessonFilterChip(position.hidden, { change(position.copy(hidden = !position.hidden)); tick() },
                        label = { Text(words.t("Hidden edges", "Скрытые рёбра", "Muchii ascunse")) })
                    if (scene.shows("section")) LessonFilterChip(position.section, { change(position.copy(section = !position.section, stage = 2)); tick() },
                        label = { Text(words.t("Section", "Сечение", "Secțiune")) })
                }
                if (scene.kind.supportsDiagonal && scene.shows("diagonal")) LessonFilterChip(position.diagonal, {
                    val show = !position.diagonal
                    val step = if (show && scene.kind.quadrilateral) position.stage.coerceAtLeast(1) else position.stage
                    change(position.copy(diagonal = show, stage = step)); tick()
                }, label = { Text(if (scene.kind.quadrilateral) words.t("Diagonals", "Диагонали", "Diagonale")
                    else words.t("Diagonal", "Диагональ", "Diagonală")) })
            }
            if (position.section && scene.kind.solid && scene.shows("section")) {
                val label = words.t("Section height", "Высота сечения", "Înălțimea secțiunii")
                Text(label + "  " + number(position.level * 100.0) + "%", style = MaterialTheme.typography.bodyMedium)
                LessonSlider(position.level, { change(position.copy(level = it, stage = 2)) }, valueRange = .02f..0.98f,
                    onValueChangeFinished = ::tick, modifier = Modifier.semantics { contentDescription = label })
            }
            Text(scene.stageLabels.getOrNull(position.stage) ?: words.visualStage(scene.kind, position.stage), style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                LessonTextButton(enabled = position.stage > 0, onClick = {
                    playing = false; tick(); change(position.copy(stage = position.stage - 1))
                }) { Text(words.t("Previous", "Назад", "Anterior")) }
                LessonTextButton(enabled = position.stage < 2, onClick = {
                    playing = false; tick(); change(position.copy(stage = position.stage + 1))
                }) { Text(words.t("Next step", "Следующий шаг", "Pasul următor")) }
                if (!motion) LessonTextButton(onClick = {
                    if (playing) playing = false else { change(position.copy(stage = 0)); playing = true }
                }) { Text(if (playing) words.t("Pause", "Пауза", "Pauză") else words.t("Play steps", "Воспроизвести шаги", "Redă pașii")) }
            }
        }
        HorizontalDivider()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val currentSaved = savedPosition == (scene to position)
            LessonOutlinedButton(enabled = !saving && !currentSaved, onClick = {
                val state = scene to position
                saving = true
                error = false
                scope.launch {
                    try { library.save(SavedVisual(id, scene, position)); savedPosition = state }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { error = true }
                    finally { saving = false }
                }
            }) { Text(if (currentSaved) words.t("Saved", "Сохранено", "Salvat") else words.save) }
            LessonTextButton(enabled = !wearing, onClick = {
                wearing = true
                scope.launch {
                    try {
                        val bitmap = diagram.toImageBitmap().asAndroidBitmap()
                        wearResult = withContext(Dispatchers.IO) {
                            WearStudyStore(context).sendBitmap(title, "", bitmap)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        wearResult = WearStudyStore.Result.ERROR
                    } finally {
                        wearing = false
                    }
                }
            }) { Text(words.t("Send to LessWear", "Отправить в LessWear", "Trimite la LessWear")) }
            onAsk?.let { ask ->
                LessonTextButton(onClick = {
                    val focus = if (position.face >= 0) words.t("face", "грань", "fața") + " " + (position.face + 1)
                        else if (position.section) words.t("section", "сечение", "secțiune") + " " + number(position.level * 100.0) + "%"
                        else if (scene.kind.quadrilateral && position.diagonal && position.stage > 0) words.t("the diagonals", "диагонали", "diagonalele")
                        else if (scene.kind == VisualKind.ANGLE) words.t("angle", "угол", "unghiul") + " " + number(scene.value("θ")) + "°"
                        else if (graph != null) title else words.visualStage(scene.kind, position.stage)
                    full = false
                    ask(words.t("Explain ", "Объясни ", "Explică ") + focus + "\n" + scene.reference(position.diagonal && position.stage > 0))
                }) { Text(words.t("Ask about this", "Спросить об этом", "Întreabă despre aceasta")) }
            }
        }
        if (error) Text(words.t("Could not save the scene", "Не удалось сохранить сцену", "Scena nu a putut fi salvată"),
            color = MaterialTheme.colorScheme.error)
        wearResult?.let { result ->
            Text(when (result) {
                WearStudyStore.Result.QUEUED -> words.t("Image queued for the band", "Изображение в очереди на браслет", "Imaginea așteaptă transferul")
                WearStudyStore.Result.SHARING_OFF -> words.t("Saved in LessWear. Turn on sharing to send it.",
                    "Сохранено в LessWear. Для отправки включите обмен.", "Salvată în LessWear. Activează transferul.")
                else -> words.t("Could not prepare the image for LessWear", "Не удалось подготовить изображение для LessWear",
                    "Imaginea nu a putut fi pregătită pentru LessWear")
            }, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (full) {
        Dialog(onDismissRequest = { full = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)) { body() }
            }
        }
    } else {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { body() }
        }
    }
}

@Composable
internal fun VisualLibraryButton() {
    val context = LocalContext.current
    val words = LocalWords.current
    var open by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    LessonOutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text(words.t("Saved visuals", "Сохранённые визуализации", "Vizualizări salvate"))
    }
    if (open) {
        val library = remember(context) { VisualLibrary(context) }
        val saved by library.visuals.collectAsStateWithLifecycle(emptyList())
        val scene = saved.firstOrNull { it.id == selected }
        fun back() { if (selected != null) selected = null else open = false }
        Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        LessonTextButton(onClick = ::back) { Text(words.t("Back", "Назад", "Înapoi")) }
                        Text(words.t("Saved visuals", "Сохранённые визуализации", "Vizualizări salvate"),
                            style = MaterialTheme.typography.titleLarge)
                    }
                    if (scene != null) item(scene.id) { VisualLessonCard(scene.scene, saved = scene) }
                    else if (saved.isEmpty()) item { Text(words.t("No saved visuals yet", "Пока нет сохранённых визуализаций", "Nu există vizualizări salvate")) }
                    else items(saved, key = { it.id }) { item ->
                        LessonOutlinedButton(onClick = { selected = item.id }, modifier = Modifier.fillMaxWidth()) {
                            Text(item.scene.title.ifBlank { words.visualTitle(item.scene.kind) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VisualMeasurements(scene: VisualSpec, position: VisualPosition, number: (Double) -> String) {
    val words = LocalWords.current
    val mesh = remember(scene) { if (scene.kind.solid) scene.mesh(.5) else null }
    val plane = remember(scene) { if (!scene.kind.solid) scene.plane(2) else null }
    val unit = words.visualUnit(scene.unit)
    val text = buildList {
        (mesh?.surfaceArea ?: plane?.area)?.let {
            val areaUnit = if (unit.isEmpty()) "" else unit + "²"
            add(words.t("Area", "Площадь", "Arie") + " = " + number(it) + areaUnit)
        }
        plane?.perimeter?.let { add(words.t("Perimeter", "Периметр", "Perimetru") + " = " + number(it) + unit) }
        if (scene.kind.quadrilateral && position.diagonal && position.stage > 0) {
            if (scene.kind.rectangularPlane) plane?.length?.let { add("AC = BD ≈ " + number(it) + unit) }
            else plane?.diagonals?.zip(listOf("AC", "BD"))?.forEach { (diagonal, label) ->
                val length = kotlin.math.sqrt((diagonal.points.last() - diagonal.points.first()).lengthSquared())
                add("$label ≈ " + number(length) + unit)
            }
        }
        mesh?.volume?.let { add(words.t("Volume", "Объём", "Volum") + " = " + number(it)) }
        if (position.face >= 0) add(words.t("Face", "Грань", "Fața") + " " + (position.face + 1))
        if (scene.kind == VisualKind.PYTHAGORAS && position.stage > 1) {
            val a = scene.value("a")
            val b = scene.value("b")
            val sum = triangleLegSquares(a, b)
            add("a² + b² = c²  ·  " + (sum?.let { number(a) + "² + " + number(b) + "² = " + it }.orEmpty()))
            plane?.length?.let { add("c ≈ " + number(it)) }
        }
        if (scene.kind == VisualKind.SEGMENT) add(words.t("Length", "Длина", "Lungime") + " = " + number(scene.value("a")))
        if (scene.kind == VisualKind.POINT) add("A  (" + number(scene.value("x")) + "; " + number(scene.value("y")) + ")")
    }
    if (text.isNotEmpty()) Text(text.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium)
}

private fun Words.visualTitle(kind: VisualKind) = when (kind) {
    VisualKind.POINT -> t("Point", "Точка", "Punct")
    VisualKind.LINE -> t("Line", "Прямая", "Dreaptă")
    VisualKind.SEGMENT -> t("Segment", "Отрезок", "Segment")
    VisualKind.ANGLE -> t("Angle", "Угол", "Unghi")
    VisualKind.TRIANGLE -> t("Triangle", "Треугольник", "Triunghi")
    VisualKind.CIRCLE -> t("Circle", "Окружность", "Cerc")
    VisualKind.POLYGON -> t("Regular polygon", "Правильный многоугольник", "Poligon regulat")
    VisualKind.SQUARE -> t("Square", "Квадрат", "Pătrat")
    VisualKind.RECTANGLE -> t("Rectangle", "Прямоугольник", "Dreptunghi")
    VisualKind.RHOMBUS -> t("Rhombus", "Ромб", "Romb")
    VisualKind.TRAPEZOID -> t("Trapezoid", "Трапеция", "Trapez")
    VisualKind.PYTHAGORAS -> t("Pythagorean theorem", "Теорема Пифагора", "Teorema lui Pitagora")
    VisualKind.CUBE -> t("Cube", "Куб", "Cub")
    VisualKind.BOX -> t("Rectangular prism", "Параллелепипед", "Paralelipiped")
    VisualKind.PRISM -> t("Prism", "Призма", "Prismă")
    VisualKind.PYRAMID -> t("Pyramid", "Пирамида", "Piramidă")
    VisualKind.CYLINDER -> t("Cylinder", "Цилиндр", "Cilindru")
    VisualKind.CONE -> t("Cone", "Конус", "Con")
    VisualKind.SPHERE -> t("Sphere", "Сфера", "Sferă")
    VisualKind.GRAPH -> t("Function graph", "График функции", "Graficul funcției")
}

private fun Words.visualParameter(kind: VisualKind, id: String) = when (id) {
    "a" -> when {
        kind == VisualKind.TRAPEZOID -> t("Bottom base", "Нижнее основание", "Baza de jos")
        kind.quadrilateral -> t("Side a", "Сторона a", "Latura a")
        else -> id
    }
    "b" -> when (kind) {
        VisualKind.TRAPEZOID -> t("Top base", "Верхнее основание", "Baza de sus")
        VisualKind.RECTANGLE -> t("Side b", "Сторона b", "Latura b")
        else -> id
    }
    "x" -> if (kind == VisualKind.TRAPEZOID) t("Top base offset", "Смещение верхнего основания", "Decalajul bazei de sus") else id
    "r" -> t("Radius", "Радиус", "Rază")
    "h" -> t("Height", "Высота", "Înălțime")
    "n" -> t("Number of sides", "Число сторон", "Număr de laturi")
    "θ" -> t("Angle θ", "Угол θ", "Unghiul θ")
    else -> id
}

private fun Words.visualUnit(unit: String?) = when (unit) {
    "mm" -> t(" mm", " мм", " mm")
    "cm" -> t(" cm", " см", " cm")
    "dm" -> t(" dm", " дм", " dm")
    "m" -> t(" m", " м", " m")
    else -> ""
}

private fun Words.visualStage(kind: VisualKind, stage: Int) = when {
    kind == VisualKind.PYTHAGORAS -> when (stage) {
        0 -> t("1 · First leg", "1 · Первый катет", "1 · Prima catetă")
        1 -> t("2 · Squares on the legs", "2 · Квадраты на катетах", "2 · Pătratele pe catete")
        else -> t("3 · Compare the areas", "3 · Сравните площади", "3 · Compară ariile")
    }
    kind.solid -> when (stage) {
        0 -> t("1 · Base", "1 · Основание", "1 · Bază")
        1 -> t("2 · Solid", "2 · Тело", "2 · Corp")
        else -> t("3 · Explore the solid", "3 · Исследуйте тело", "3 · Explorează corpul")
    }
    kind.quadrilateral -> when (stage) {
        0 -> t("1 · First side", "1 · Первая сторона", "1 · Prima latură")
        1 -> t("2 · All four sides", "2 · Все четыре стороны", "2 · Toate cele patru laturi")
        else -> t("3 · Area and perimeter", "3 · Площадь и периметр", "3 · Aria și perimetrul")
    }
    else -> when (stage) {
        0 -> t("1 · Construction", "1 · Построение", "1 · Construcție")
        1 -> t("2 · Elements", "2 · Элементы", "2 · Elemente")
        else -> t("3 · Measurements", "3 · Измерения", "3 · Măsurători")
    }
}
