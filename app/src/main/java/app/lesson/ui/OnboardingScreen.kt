package app.lesson.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider

private val guideAccent = Color(0xFF73D7C8)

@Composable
internal fun LessonOnboardingScreen(
    initialName: String,
    initialClass: String,
    onComplete: (name: String, schoolClass: String) -> Unit,
    onClose: () -> Unit
) {
    val words = LocalWords.current
    val hostView = LocalView.current
    var page by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf(initialName) }
    var schoolClass by rememberSaveable { mutableStateOf(initialClass) }
    val pageCount = 5
    val progress by animateFloatAsState((page + 1f) / pageCount, tween(240), label = "guide-progress")
    fun finish() = onComplete(name.trim(), schoolClass.trim())
    BackHandler(enabled = page > 0) { page -= 1 }
    SideEffect {
        (hostView.parent as? DialogWindowProvider)?.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    Surface(Modifier.fillMaxSize(), color = Color(0xFF111214)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("LESSON", style = MaterialTheme.typography.labelLarge, color = Color(0xFFB9C0C3), fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(12.dp))
                Text("${page + 1} / $pageCount", style = MaterialTheme.typography.labelMedium, color = Color(0xFF858C90))
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { finish(); onClose() }) { Text(words.t("Skip", "Пропустить", "Omite"), color = Color(0xFFB9C0C3)) }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().height(3.dp), color = guideAccent, trackColor = Color(0xFF303437))
            Spacer(Modifier.height(24.dp))
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    (fadeIn(tween(160)) + slideInHorizontally(tween(200)) { if (targetState > initialState) it / 18 else -it / 18 }) togetherWith
                        (fadeOut(tween(100)) + slideOutHorizontally(tween(160)) { if (targetState > initialState) -it / 20 else it / 20 })
                },
                label = "lesson-guide-pages",
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { current ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        when (current) {
                            0 -> words.t("Your week, at a glance", "Неделя — целиком", "Săptămâna ta, dintr-o privire")
                            1 -> words.t("A useful Home screen", "Главная по делу", "Un ecran principal util")
                            2 -> words.t("Changes stay in context", "Замены с учётом класса", "Modificări în context")
                            3 -> words.t("Study with your materials", "Учись по своим материалам", "Învață cu materialele tale")
                            else -> words.t("Make Lesson yours", "Настрой Lesson под себя", "Personalizează Lesson")
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        fontSize = 30.sp,
                        lineHeight = 36.sp,
                        color = Color(0xFFF1F0EC),
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        when (current) {
                            0 -> words.t("Seven periods each day. The times and subjects are already saved on this phone and watch.", "Семь уроков каждый день. Время и предметы уже сохранены на телефоне и часах.", "Șapte ore pe zi. Orele și disciplinele sunt salvate pe telefon și ceas.")
                            1 -> words.t("See your lessons and tasks together. During a lesson, swipe down three times in a row on its card or the lesson screen to open quick access.", "Здесь рядом расписание и задания. Во время урока трижды подряд проведи вниз по его карточке или экрану урока — откроется быстрый доступ.", "Vezi lecțiile și sarcinile împreună. În timpul lecției, glisează în jos de trei ori consecutiv pe cardul ei sau pe ecranul lecției pentru acces rapid.")
                            2 -> words.t("Set your class once. Add a replacement by hand or scan the school notice.", "Укажи класс один раз. Замены можно внести вручную или отсканировать объявление.", "Setează clasa o singură dată. Adaugă înlocuiri manual sau scanează anunțul.")
                            3 -> words.t("Import textbooks, search pages and attach a photo when asking your chosen AI provider.", "Импортируй учебник, ищи по страницам и прикрепляй фото к вопросу выбранному AI-провайдеру.", "Importă manuale, caută pagini și atașează fotografii către furnizorul AI ales.")
                            else -> words.t("Reorder and resize Home widgets. Your name and class stay on this device.", "Переставляй и меняй размер виджетов. Имя и класс останутся только на этом устройстве.", "Reordonează și redimensionează widgeturile. Numele și clasa rămân pe acest dispozitiv.")
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFFAAB0B2),
                        lineHeight = 24.sp
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (current > 0) OutlinedButton(onClick = { page -= 1 }, modifier = Modifier.height(48.dp), border = BorderStroke(1.dp, Color(0xFF454A4D))) {
                            Text(words.t("Back", "Назад", "Înapoi"), color = Color(0xFFD7D9D7))
                        }
                        Button(
                            onClick = { if (page < pageCount - 1) page += 1 else { finish(); onClose() } },
                            modifier = (if (current == 0) Modifier.fillMaxWidth() else Modifier.weight(1f)).height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = guideAccent, contentColor = Color(0xFF10201E))
                        ) {
                            Text(if (current == pageCount - 1) words.t("Start using Lesson", "Начать работу", "Începe să folosești Lesson") else words.t("Continue", "Дальше", "Continuă"), fontWeight = FontWeight.Medium)
                        }
                    }
                    GuideIllustration(current, schoolClass, name, { name = it.take(60) }, { schoolClass = it.take(30) })
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.GuideIllustration(page: Int, schoolClass: String, name: String, onName: (String) -> Unit, onClass: (String) -> Unit) {
    val words = LocalWords.current
    Surface(
        Modifier.fillMaxWidth().weight(1f),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF1B1E20),
        border = BorderStroke(1.dp, Color(0xFF303538))
    ) {
        when (page) {
            0 -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Schedule, null, tint = guideAccent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(words.t("Monday", "Понедельник", "Luni"), color = Color(0xFFE6E7E4), fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Text("7 ${words.t("lessons", "уроков", "lecții")}", color = Color(0xFF92999B), style = MaterialTheme.typography.labelMedium)
                }
                listOf(
                    "08:30" to "Химия", "09:25" to "Математика", "10:20" to "История",
                    "11:15" to "Информатика", "12:15" to "Румынский", "13:20" to "Немецкий", "14:15" to "Биология"
                ).forEachIndexed { index, (time, subject) ->
                    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(time, color = if (index == 0) guideAccent else Color(0xFF969DA0), style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(14.dp))
                        Box(Modifier.width(2.dp).height(22.dp).background(if (index == 0) guideAccent else Color(0xFF4A5053)))
                        Spacer(Modifier.width(12.dp))
                        Text(subject, color = Color(0xFFE7E7E4), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            1 -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(words.t("CURRENT LESSON", "СЕЙЧАС УРОК", "LECȚIE ÎN CURS"), color = guideAccent, style = MaterialTheme.typography.labelSmall)
                Text(words.t("Mathematics", "Математика", "Matematică"), color = Color(0xFFF0F0EC), fontSize = 26.sp, fontWeight = FontWeight.Medium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.CalendarMonth, null, tint = Color(0xFFAAB0B2))
                    Text("09:25–10:10", color = Color(0xFFAAB0B2), style = MaterialTheme.typography.bodyMedium)
                }
                LinearProgressIndicator(progress = { .58f }, Modifier.fillMaxWidth().height(3.dp), color = guideAccent, trackColor = Color(0xFF343A3C))
                Text(words.t("Homework · 2 tasks due", "Домашние задания · 2 пункта", "Teme · 2 sarcini"), color = Color(0xFFB7BCBD), style = MaterialTheme.typography.bodyMedium)
                Text(words.t("↓ × 3 · quick lesson access", "↓ × 3 · быстрый доступ к уроку", "↓ × 3 · acces rapid la lecție"), color = guideAccent, style = MaterialTheme.typography.bodyMedium)
            }
            2 -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(words.t("CLASS", "КЛАСС", "CLASA"), color = Color(0xFF92999B), style = MaterialTheme.typography.labelSmall)
                Surface(color = Color(0xFF262B2D), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFF42494B))) {
                    Text(schoolClass.ifBlank { "9A" }, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = Color(0xFFF0F0EC), fontWeight = FontWeight.Medium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.CameraAlt, null, tint = guideAccent)
                    Text(words.t("Scan a replacement notice", "Сканировать объявление о заменах", "Scanează anunțul cu înlocuiri"), color = Color(0xFFE2E4E1))
                }
                Surface(color = Color(0xFF24282A), shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Check, null, tint = guideAccent, modifier = Modifier.size(18.dp))
                        Text(words.t("Lesson 7 · sent home", "Урок 7 · домой", "Lecția 7 · acasă"), color = Color(0xFFD8DBD8), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            3 -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.MenuBook, null, tint = guideAccent)
                    Text(words.t("Your textbook", "Твой учебник", "Manualul tău"), color = Color(0xFFE8E9E5), fontWeight = FontWeight.Medium)
                }
                Surface(color = Color(0xFF24282A), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFF353B3D))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(words.t("Biology · page 84", "Биология · страница 84", "Biologie · pagina 84"), color = Color(0xFFC5CBCC), style = MaterialTheme.typography.labelMedium)
                        Text(words.t("Cell structure and function…", "Строение и функции клетки…", "Structura și funcția celulei…"), color = Color(0xFFE2E4E1), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Surface(color = Color(0xFF272C2E), shape = RoundedCornerShape(12.dp)) {
                    Text(words.t("How does this example work?  [photo]", "Как работает этот пример?  [фото]", "Cum funcționează exemplul?  [poză]"), Modifier.padding(12.dp), color = Color(0xFFCED2D0), style = MaterialTheme.typography.bodyMedium)
                }
                Text(words.t("Choose or connect a provider in AI settings", "Провайдера можно выбрать в настройках AI", "Alege un furnizor în setările AI"), color = Color(0xFF92999B), style = MaterialTheme.typography.labelSmall)
            }
            else -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Widgets, null, tint = guideAccent)
                    Text(words.t("Home widgets", "Виджеты главной", "Widgeturi principale"), color = Color(0xFFE7E9E5), fontWeight = FontWeight.Medium)
                }
                listOf("Расписание", "Домашние задания", "LessCards").forEachIndexed { index, label ->
                    Surface(color = Color(0xFF24282A), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFF353B3D))) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.DragHandle, null, tint = Color(0xFF92999B), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(label, Modifier.weight(1f), color = Color(0xFFDDE0DD), style = MaterialTheme.typography.bodyMedium)
                            Text(listOf("M", "S", "L")[index], color = guideAccent, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                OutlinedTextField(name, onName, Modifier.fillMaxWidth(), label = { Text(words.t("Name", "Имя", "Nume")) }, singleLine = true)
                OutlinedTextField(schoolClass, onClass, Modifier.fillMaxWidth(), label = { Text(words.t("Class", "Класс", "Clasa")) }, singleLine = true)
            }
        }
    }
}
