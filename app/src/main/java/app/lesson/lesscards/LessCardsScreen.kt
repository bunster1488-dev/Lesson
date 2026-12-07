package app.lesson.lesscards

import app.lesson.ui.LessonTextField
import app.lesson.lessupdate.CardReviewTarget
import androidx.activity.compose.BackHandler
import app.lesson.ui.LocalLessonPageActive
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.ui.ItemMenu
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import app.lesson.ui.rememberLessonTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun LessCardsScreen(dao: LessCardsDao, prefs: Preferences, handleRootBack: Boolean = true, reviewTarget: CardReviewTarget? = null, onBack: () -> Unit) {
    val words = LocalWords.current
    val scope = rememberCoroutineScope()
    val clock by rememberLessonTime()
    val today = clock.toLocalDate().toEpochDay()
    var retry by remember { mutableIntStateOf(0) }
    val source = remember(dao, retry) {
        combine(dao.observeDecks(), dao.observeCards()) { decks, cards -> Result.success(decks to cards) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(Result.failure(error))
            }
    }
    val data by source.collectAsStateWithLifecycle(initialValue = null)
    val decks = data?.getOrNull()?.first.orEmpty()
    val cards = data?.getOrNull()?.second.orEmpty()
    var deckId by rememberSaveable { mutableLongStateOf(0L) }
    val deck = decks.firstOrNull { it.id == deckId }
    val deckCards = remember(cards, deckId) { cards.filter { it.deckId == deckId } }
    val dueCards = remember(deckCards, today) { deckCards.filter { it.dueEpochDay <= today } }

    var queue by rememberSaveable { mutableStateOf<LongArray?>(null) }
    var reviewDay by rememberSaveable { mutableLongStateOf(0L) }
    var initialCount by rememberSaveable { mutableIntStateOf(0) }
    var attempts by rememberSaveable { mutableIntStateOf(0) }
    val cardsById = remember(deckCards) { deckCards.associateBy { it.id } }
    val pending = remember(queue, cardsById, reviewDay) {
        queue?.asSequence()?.mapNotNull { cardsById[it]?.takeIf { card -> card.dueEpochDay <= reviewDay } }?.toList().orEmpty()
    }
    val current = pending.firstOrNull()
    var revealed by rememberSaveable(current?.id) { mutableStateOf(false) }
    var linkOpened by rememberSaveable { mutableStateOf(false) }
    var reviewUnavailable by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(data, reviewTarget) {
        if (reviewTarget != null && !linkOpened && data?.isSuccess == true) {
            linkOpened = true
            val destinationExists = decks.any { it.id == reviewTarget.deckId }
            val selected = cards.firstOrNull { it.deckId == reviewTarget.deckId && it.id == reviewTarget.cardId }
            if (destinationExists) deckId = reviewTarget.deckId
            if (selected == null || selected.dueEpochDay > today) {
                reviewUnavailable = true
            } else {
                reviewDay = today
                queue = longArrayOf(selected.id)
                initialCount = 1
            }
        }
    }


    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var targetId by rememberSaveable { mutableLongStateOf(0L) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun goBack() {
        if (saving) return
        failed = false
        when {
            queue != null -> queue = null
            deckId != 0L -> deckId = 0L
            else -> onBack()
        }
    }

    fun openEditor(action: String, id: Long = 0) {
        failed = false
        targetId = id
        editing = action
    }

    fun closeEditor() {
        if (!saving) {
            failed = false
            editing = null
        }
    }

    fun write(action: suspend () -> Unit) {
        if (saving) return
        saving = true
        failed = false
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                saving = false
            }
        }
    }

    BackHandler(enabled = LocalLessonPageActive.current && (handleRootBack || queue != null || deckId != 0L || editing != null || saving), onBack = ::goBack)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LessonIconButton(onClick = ::goBack, enabled = !saving) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, words.t("Back", "Назад", "Înapoi"), tint = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                if (queue != null) words.t("Review", "Повторение", "Recapitulare") else deck?.name ?: "LessCards",
                Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (reviewUnavailable) {
            Text(words.t("This card is unavailable or is no longer due.", "Карточка недоступна или уже повторена.",
                "Fișa nu este disponibilă sau a fost deja recapitulată."), Modifier.padding(horizontal = 20.dp))
        }
        if (failed && editing == null) {
            Text(words.error, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error)
        }
        when {
            data == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            data?.isFailure == true -> Column(Modifier.padding(20.dp)) {
                Text(words.t("Could not load your cards.", "Не удалось загрузить карточки.", "Fișele nu au putut fi încărcate."))
                LessonTextButton(onClick = { retry++ }) { Text(words.t("Try again", "Повторить", "Încearcă din nou")) }
            }
            deckId != 0L && deck == null -> Column(Modifier.padding(20.dp)) {
                Text(words.t("This deck is no longer available.", "Эта колода больше недоступна.", "Acest set nu mai este disponibil."))
            }
            queue != null -> LessCardsReview(
                card = current,
                reviewDay = reviewDay,
                revealed = revealed,
                remaining = pending.size,
                total = initialCount,
                attempts = attempts,
                saving = saving,
                reducedMotion = prefs.reducedMotion,
                onReveal = { revealed = true },
                onFinish = ::goBack,
                onRate = { rating ->
                    current?.let { card ->
                        val state = LessCardsSchedule.review(card, reviewDay, rating)
                        val nextDay = state.nextDay(reviewDay, rating)
                        val rest = pending.drop(1).map { it.id }
                        write {
                            check(dao.recordReview(
                                card.id, reviewDay, nextDay, state.interval, state.stability,
                                state.difficulty, state.lapseCount, card.reviewCount
                            ) == 1)
                            queue = (if (rating == LessCardsRating.AGAIN) rest + card.id else rest).toLongArray()
                            attempts++
                            revealed = false
                        }
                    }
                }
            )
            deck != null -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(words.dueCount(dueCards.size), style = MaterialTheme.typography.titleLarge)
                            Text(words.cardCount(deckCards.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LinearProgressIndicator(
                                progress = { if (deckCards.isEmpty()) 0f else ((deckCards.size - dueCards.size).toFloat() / deckCards.size).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    LessonButton(
                        onClick = {
                            reviewDay = today
                            initialCount = dueCards.size
                            attempts = 0
                            revealed = false
                            queue = dueCards.map { it.id }.toLongArray()
                        },
                        enabled = dueCards.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    ) { Text(words.t("Review due cards", "Повторить карточки", "Recapitulează fișele scadente")) }
                    LessonOutlinedButton(onClick = { openEditor("card") }, modifier = Modifier.fillMaxWidth()) {
                        Text(words.t("Add card", "Добавить карточку", "Adaugă o fișă"))
                    }
                    if (deckCards.isEmpty()) {
                        Text(words.t("Add a question and its answer to start studying.", "Добавьте вопрос и ответ, чтобы начать учиться.", "Adaugă o întrebare și un răspuns pentru a începe."))
                    }
                }
                items(deckCards, key = { it.id }) { card ->
                    Surface(
                        onClick = { openEditor("card", card.id) },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).heightIn(min = 48.dp).padding(vertical = 8.dp)) {
                                Text(card.front, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (card.dueEpochDay <= today) words.t("Due now", "Пора повторить", "Disponibilă acum")
                                    else LocalDate.ofEpochDay(card.dueEpochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(words.locale)),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            ItemMenu({ openEditor("card", card.id) }, { openEditor("deleteCard", card.id) })
                        }
                    }
                }
            }
            else -> {
                val dueByDeck = remember(cards, today) { cards.filter { it.dueEpochDay <= today }.groupingBy { it.deckId }.eachCount() }
                if (decks.isEmpty()) Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(Icons.Outlined.Style, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                words.t("Build a deck that sticks", "Создайте колоду для повторения", "Creează un set ușor de repetat"),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                words.t(
                                    "Collect questions and answers by subject. Lesson will bring cards back when it is time to review.",
                                    "Собирайте вопросы и ответы по предметам. Lesson напомнит карточки к повторению в нужный момент.",
                                    "Adună întrebări și răspunsuri pe discipline. Lesson îți va readuce fișele când vine timpul să le repeți."
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LessonButton(onClick = { openEditor("deck") }, modifier = Modifier.fillMaxWidth()) {
                                Text(words.t("Create your first deck", "Создать первую колоду", "Creează primul set"))
                            }
                        }
                    }
                } else LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        LessonButton(onClick = { openEditor("deck") }, modifier = Modifier.fillMaxWidth()) {
                            Text(words.t("Create deck", "Создать колоду", "Creează un set"))
                        }
                        if (decks.isEmpty()) {
                            Text(words.t("Create a deck for the material you want to remember.", "Создайте колоду для материала, который хотите выучить.", "Creează un set pentru materialul pe care vrei să-l reții."))
                        }
                    }
                    items(decks, key = { it.id }) { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                onClick = { deckId = item.id },
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                                    val cardCount = cards.count { it.deckId == item.id }
                                    val dueCount = dueByDeck[item.id] ?: 0
                                    Text(words.t("$dueCount ready to review · $cardCount total", "К повторению: $dueCount · всего: $cardCount", "De repetat: $dueCount · total: $cardCount"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    LinearProgressIndicator(progress = { if (cardCount == 0) 0f else ((cardCount - dueCount).toFloat() / cardCount).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                            ItemMenu({ openEditor("deck", item.id) }, { openEditor("deleteDeck", item.id) })
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (data?.isSuccess == true) {
        val editedDeck = decks.firstOrNull { it.id == targetId }
        val editedCard = cardsById[targetId]
        when (editing) {
            "deck" -> if (targetId == 0L || editedDeck != null) {
                LessCardsEditor(editedDeck?.name.orEmpty(), null, saving, failed, ::closeEditor) { name, _ ->
                    write {
                        val value = LessCardsDeckEntity(targetId, name)
                        if (targetId == 0L) {
                            deckId = dao.upsertDeck(value)
                        } else check(dao.renameDeck(value.id, value.name) == 1)
                        editing = null
                    }
                }
            }
            "card" -> if (deck != null && (targetId == 0L || editedCard != null)) {
                LessCardsEditor(editedCard?.front.orEmpty(), editedCard?.back.orEmpty(), saving, failed, ::closeEditor) { front, back ->
                    write {
                        val value = LessCardsCardEntity(targetId, deck.id, front, requireNotNull(back), today)
                        if (targetId == 0L) dao.upsertCard(value)
                        else check(dao.updateCardText(value.id, value.front, value.back) == 1)
                        editing = null
                    }
                }
            }
            "deleteDeck", "deleteCard" -> {
                val deletingDeck = editing == "deleteDeck"
                AlertDialog(
                    onDismissRequest = ::closeEditor,
                    title = {
                        Text(if (deletingDeck) words.t("Delete deck?", "Удалить колоду?", "Ștergi setul?")
                        else words.t("Delete card?", "Удалить карточку?", "Ștergi fișa?"))
                    },
                    text = {
                        if (failed) Text(words.error, color = MaterialTheme.colorScheme.error)
                        else if (deletingDeck) Text(words.t("All cards in this deck will be deleted.", "Все карточки в этой колоде будут удалены.", "Toate fișele din acest set vor fi șterse."))
                    },
                    confirmButton = {
                        LessonTextButton(enabled = !saving, onClick = {
                            write {
                                if (deletingDeck) dao.deleteDeck(targetId) else dao.deleteCard(targetId)
                                editing = null
                            }
                        }) { Text(words.delete) }
                    },
                    dismissButton = { LessonTextButton(enabled = !saving, onClick = ::closeEditor) { Text(words.cancel) } }
                )
            }
        }
    }
}

@Composable
private fun LessCardsEditor(
    initialFront: String,
    initialBack: String?,
    saving: Boolean,
    failed: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit
) {
    val words = LocalWords.current
    val isCard = initialBack != null
    val maxLength = if (isCard) 4_000 else 200
    var front by rememberSaveable { mutableStateOf(initialFront) }
    var back by rememberSaveable { mutableStateOf(initialBack.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isCard) words.t("Card", "Карточка", "Fișă")
            else words.t("Deck", "Колода", "Set"))
        },
        text = {
            Column(
                Modifier.imePadding().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LessonTextField(
                    front, { if (it.length <= maxLength) front = it }, modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(if (isCard) words.t("Question", "Вопрос", "Întrebare")
                        else words.t("Deck name", "Название колоды", "Numele setului"))
                    }, minLines = if (isCard) 2 else 1, singleLine = !isCard, enabled = !saving
                )
                if (isCard) {
                    LessonTextField(
                        back, { if (it.length <= maxLength) back = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text(words.t("Answer", "Ответ", "Răspuns")) }, minLines = 2, enabled = !saving
                    )
                }
                if (failed) Text(words.error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            LessonTextButton(
                onClick = { onSave(front.trim(), if (isCard) back.trim() else null) },
                enabled = !saving && front.isNotBlank() && (!isCard || back.isNotBlank())
            ) { Text(words.save) }
        },
        dismissButton = { LessonTextButton(enabled = !saving, onClick = onDismiss) { Text(words.cancel) } }
    )
}

@Composable
private fun LessCardsReview(
    card: LessCardsCardEntity?,
    reviewDay: Long,
    revealed: Boolean,
    remaining: Int,
    total: Int,
    attempts: Int,
    saving: Boolean,
    reducedMotion: Boolean,
    onReveal: () -> Unit,
    onFinish: () -> Unit,
    onRate: (LessCardsRating) -> Unit
) {
    val words = LocalWords.current
    key(card?.id) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val completed = (total - remaining).coerceIn(0, total)
                LinearProgressIndicator(
                    progress = { if (total == 0) 0f else completed.toFloat() / total },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    words.t("$remaining remaining", "Осталось карточек: $remaining", "$remaining fișe rămase"),
                    Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (card == null) {
                item {
                    Text(words.t("Review complete", "Повторение завершено", "Recapitulare încheiată"), style = MaterialTheme.typography.headlineSmall)
                    Text(words.t("$total cards · $attempts answers", "Карточек: $total · Ответов: $attempts", "$total fișe · $attempts răspunsuri"))
                    LessonButton(onClick = onFinish) { Text(words.t("Done", "Готово", "Gata")) }
                }
            } else {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(words.t("Question", "Вопрос", "Întrebare"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(card.front, style = MaterialTheme.typography.titleLarge)
                            if (reducedMotion) {
                                if (revealed) LessCardsAnswer(card.back)
                            } else {
                                AnimatedVisibility(
                                    visible = revealed,
                                    enter = fadeIn() + expandVertically() + slideInVertically(initialOffsetY = { it / 3 })
                                ) { LessCardsAnswer(card.back) }
                            }
                        }
                    }
                }
                if (!revealed) {
                    item {
                        LessonButton(onClick = onReveal, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(words.t("Show answer", "Показать ответ", "Arată răspunsul"))
                        }
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LessCardsRating.entries.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { rating ->
                                        val interval = if (rating == LessCardsRating.AGAIN) 0
                                            else LessCardsSchedule.review(card, reviewDay, rating).interval
                                        LessonButton(
                                            onClick = { onRate(rating) }, enabled = !saving,
                                            modifier = Modifier.weight(1f).heightIn(min = 64.dp)
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(words.ratingLabel(rating))
                                                Text(words.intervalLabel(interval), style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LessCardsAnswer(answer: String) {
    val words = LocalWords.current
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text(words.t("Answer", "Ответ", "Răspuns"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(answer, style = MaterialTheme.typography.titleLarge)
    }
}

private fun Words.dueCount(count: Int) =
    t("Due for review: $count", "К повторению: $count", "De recapitulat: $count")

private fun Words.cardCount(count: Int) = when (locale.language) {
    "ru" -> {
        val absolute = kotlin.math.abs(count)
        val form = if (absolute % 10 == 1 && absolute % 100 != 11) "карточка" else if (absolute % 10 in 2..4 && absolute % 100 !in 12..14) "карточки" else "карточек"
        "$count $form в колоде"
    }
    "ro" -> "$count ${if (count == 1) "fișă în set" else "fișe în set"}"
    else -> "$count ${if (count == 1) "card in this deck" else "cards in this deck"}"
}

private fun Words.ratingLabel(rating: LessCardsRating) = when (rating) {
    LessCardsRating.AGAIN -> t("Again", "Снова", "Din nou")
    LessCardsRating.HARD -> t("Hard", "Трудно", "Greu")
    LessCardsRating.GOOD -> t("Good", "Хорошо", "Bine")
    LessCardsRating.EASY -> t("Easy", "Легко", "Ușor")
}

private fun Words.intervalLabel(days: Int): String = when (days) {
    0 -> t("This session", "В этой сессии", "În această sesiune")
    1 -> t("Tomorrow", "Завтра", "Mâine")
    else -> t("In $days days", "Через $days дн.", "Peste $days zile")
}
