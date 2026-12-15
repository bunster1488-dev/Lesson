package app.lesson.lesscards

import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonTextField
import app.lesson.lessupdate.CardReviewTarget
import androidx.activity.compose.BackHandler
import app.lesson.ui.LocalLessonPageActive
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.ui.ItemMenu
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonHeader
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalLessonReducedMotion
import app.lesson.ui.LocalWords
import app.lesson.ui.LocalLessonMarkColor
import app.lesson.ui.Preferences
import app.lesson.ui.SectionTitle
import app.lesson.ui.Words
import app.lesson.ui.lessonOutcomeHaptic
import app.lesson.ui.lessonTabShape
import app.lesson.ui.rememberLessonTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun LessCardsScreen(dao: LessCardsDao, prefs: Preferences, handleRootBack: Boolean = true, reviewTarget: CardReviewTarget? = null, onBack: () -> Unit) {
    val words = LocalWords.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val reviewHaptics by rememberUpdatedState(prefs.haptics)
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
    // Keep the same question visible while Room updates, including when the
    // next card is already observable but this write has no receipt yet.
    var reviewInFlightCard by remember { mutableStateOf<LessCardsCardEntity?>(null) }
    val current = reviewInFlightCard ?: pending.firstOrNull()
    // Key the disclosed answer to its actual persisted card revision. Rotation can
    // restore the screen before Room emits; it must not reveal the next question.
    var revealedCardId by rememberSaveable { mutableLongStateOf(0L) }
    var revealedReviewCount by rememberSaveable { mutableLongStateOf(-1L) }
    val revealed = current?.let { it.id == revealedCardId && it.reviewCount == revealedReviewCount } == true
    var reviewWritePending by rememberSaveable { mutableStateOf(false) }
    var reviewRemainingAtWrite by remember { mutableIntStateOf(0) }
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
                attempts = 0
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
            queue != null -> {
                reviewWritePending = false
                revealedCardId = 0L
                queue = null
            }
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

    fun write(onFailure: () -> Unit = {}, action: suspend () -> Unit) {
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
                onFailure()
            } finally {
                saving = false
            }
        }
    }

    BackHandler(enabled = LocalLessonPageActive.current && (handleRootBack || queue != null || deckId != 0L || editing != null || saving), onBack = ::goBack)
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        LessCardsHeader(
            title = if (queue != null) words.t("Review", "Повторение", "Recapitulare") else deck?.name ?: "LessCards",
            review = queue != null,
            saving = saving,
            onBack = ::goBack,
        )

        if (reviewUnavailable) {
            Text(words.t("This card is unavailable or is no longer due.", "Карточка недоступна или уже повторена.",
                "Fișa nu este disponibilă sau a fost deja recapitulată."), Modifier.padding(horizontal = 20.dp))
        }
        if (failed && editing == null) {
            Text(words.error, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error)
        }
        if (queue != null && reviewWritePending && saving) {
            Text(words.t("Saving review…", "Сохраняем ответ…", "Salvăm răspunsul…"),
                Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            queue != null && reviewWritePending && !saving -> {
                // A restored screen cannot know whether its cancelled coroutine
                // observed a successful write. Never replay it, infer a review
                // from due state, or celebrate. The deck reads committed Room rows.
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    item {
                        ReviewCardStack(Modifier.widthIn(max = 576.dp)) {
                            Text(words.t("Review status unknown", "Статус ответа неизвестен", "Salvarea răspunsului nu e confirmată"),
                                Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                            Text(words.t("Return to the deck to see which cards are due.",
                                "Вернитесь в колоду, чтобы увидеть, какие карточки ещё нужно повторить.",
                                "Revino la set ca să vezi ce fișe mai trebuie repetate."))
                            LessonButton(onClick = ::goBack, modifier = Modifier.fillMaxWidth()) {
                                Text(words.t("Return to deck", "Вернуться в колоду", "Înapoi la set"))
                            }
                        }
                    }
                }
            }
            queue != null -> LessCardsReview(
                card = current,
                reviewDay = reviewDay,
                revealed = revealed,
                remaining = if (reviewWritePending) reviewRemainingAtWrite else pending.size,
                total = initialCount,
                attempts = attempts,
                // Room can remove the last due card before recordReview returns.
                confirmed = queue?.isEmpty() == true && attempts > 0 && !saving && !failed,
                saving = saving,
                reducedMotion = prefs.reducedMotion || LocalLessonReducedMotion.current,
                onReveal = {
                    current?.takeUnless { saving || reviewWritePending }?.let {
                        revealedCardId = it.id
                        revealedReviewCount = it.reviewCount
                    }
                },
                onFinish = ::goBack,
                onRate = { rating ->
                    current?.takeIf { !saving && !reviewWritePending &&
                        it.id == revealedCardId && it.reviewCount == revealedReviewCount }?.let { card ->
                        val state = LessCardsSchedule.review(card, reviewDay, rating)
                        val nextDay = state.nextDay(reviewDay, rating)
                        val rest = pending.drop(1).map { it.id }
                        reviewRemainingAtWrite = pending.size
                        reviewInFlightCard = card
                        reviewWritePending = true
                        write(onFailure = {
                            reviewWritePending = false
                            reviewInFlightCard = null
                        }) {
                            check(dao.recordReview(
                                card.id, reviewDay, nextDay, state.interval, state.stability,
                                state.difficulty, state.lapseCount, card.reviewCount
                            ) == 1)
                            queue = (if (rating == LessCardsRating.AGAIN) rest + card.id else rest).toLongArray()
                            attempts++
                            revealedCardId = 0L
                            reviewWritePending = false
                            reviewInFlightCard = null
                            view.lessonOutcomeHaptic(enabled = reviewHaptics, succeeded = true)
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
                    val addLabel = words.t("Add card", "Добавить карточку", "Adaugă o fișă")
                    ReviewCardStack {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CardStackIcon()
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(words.dueCount(dueCards.size), style = MaterialTheme.typography.titleLarge)
                                Text(words.cardCount(deckCards.size), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (deckCards.isEmpty()) {
                            Text(words.t("Add a question and its answer to start studying.", "Добавьте вопрос и ответ, чтобы начать учиться.", "Adaugă o întrebare și un răspuns pentru a începe."),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LessonButton(onClick = { openEditor("card") }, modifier = Modifier.fillMaxWidth()) { Text(addLabel) }
                        } else {
                            LinearProgressIndicator(
                                progress = { (deckCards.size - dueCards.size).toFloat() / deckCards.size },
                                modifier = Modifier.fillMaxWidth()
                            )
                            LessonButton(
                                onClick = {
                                    reviewDay = today
                                    initialCount = dueCards.size
                                    attempts = 0
                                    revealedCardId = 0L
                                    queue = dueCards.map { it.id }.toLongArray()
                                },
                                enabled = dueCards.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(words.t("Review due cards", "Повторить карточки", "Recapitulează fișele scadente")) }
                        }
                    }
                    if (deckCards.isNotEmpty()) {
                        LessonOutlinedButton(onClick = { openEditor("card") }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                            Text(addLabel)
                        }
                    }
                }
                items(deckCards, key = { it.id }) { card ->
                    Surface(
                        onClick = { openEditor("card", card.id) },
                        shape = lessonTabShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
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
                val cardsByDeck = remember(cards) { cards.groupingBy { it.deckId }.eachCount() }
                if (decks.isEmpty()) Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ReviewCardStack(Modifier.widthIn(max = 560.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CardStackIcon(Modifier.size(width = 54.dp, height = 48.dp))
                            Text(
                                words.t("Cards for review", "Карточки для повторения", "Fișe de recapitulare"),
                                Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        Text(
                            words.t(
                                "Group questions and answers by subject to review them together.",
                                "Объединяйте вопросы и ответы по предметам, чтобы повторять их вместе.",
                                "Grupează întrebările și răspunsurile după disciplină ca să le recapitulezi împreună.",
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LessonButton(onClick = { openEditor("deck") }, modifier = Modifier.fillMaxWidth()) {
                            Text(words.t("Create your first deck", "Создать первую колоду", "Creează primul set"))
                        }
                    }
                } else LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        SectionTitle(words.t("Decks", "Колоды", "Seturi"),
                            words.t("Create deck", "Создать колоду", "Creează un set")) { openEditor("deck") }
                    }
                    items(decks, key = { it.id }) { item ->
                        val cardCount = cardsByDeck[item.id] ?: 0
                        val dueCount = dueByDeck[item.id] ?: 0
                        Surface(
                            onClick = { deckId = item.id },
                            shape = lessonTabShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CardStackIcon()
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(words.t("$dueCount ready to review · $cardCount total", "К повторению: $dueCount · всего: $cardCount", "De repetat: $dueCount · total: $cardCount"),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                ItemMenu({ openEditor("deck", item.id) }, { openEditor("deleteDeck", item.id) })
                            }
                        }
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
                LessonDialog(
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
    LessonDialog(
        scrollBody = false,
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
    confirmed: Boolean,
    saving: Boolean,
    reducedMotion: Boolean,
    onReveal: () -> Unit,
    onFinish: () -> Unit,
    onRate: (LessCardsRating) -> Unit
) {
    val words = LocalWords.current
    val colors = MaterialTheme.colorScheme
    // Center a single reading column on wide/foldable layouts without
    // introducing a second scrolling region or shrinking any touch target.
    val column = Modifier.widthIn(max = 576.dp).fillMaxWidth()
    key(card?.id, card?.reviewCount) {
        val list = rememberLazyListState()
        val answerInsets = with(LocalDensity.current) { 14.dp.roundToPx() + 8.dp.roundToPx() }
        var revealRequested by remember { mutableStateOf(false) }
        var answerHeaderHeight by remember { mutableIntStateOf(0) }
        var answerFirstLineHeight by remember { mutableIntStateOf(0) }
        val inkExtent = rememberLessCardsRevealInk(revealRequested && revealed, reducedMotion)
        LaunchedEffect(revealed, revealRequested) {
            if (!revealed || !revealRequested) return@LaunchedEffect
            // The button becomes the answer at the same keyed position. Move
            // only if the first lines would be clipped; never scroll to ratings
            // or fight a swipe. This single snap also respects reduced motion.
            val layout = snapshotFlow {
                val layout = list.layoutInfo
                layout.takeIf {
                    it.totalItemsCount == 4 && (it.visibleItemsInfo.none { item -> item.key == "answer" } ||
                        (answerHeaderHeight > 0 && answerFirstLineHeight > 0))
                }
            }.first { it != null } ?: return@LaunchedEffect
            val slot = layout.visibleItemsInfo.firstOrNull { it.key == "answer" }
            val readable = slot != null && slot.offset >= layout.viewportStartOffset &&
                layout.viewportEndOffset - slot.offset >= minOf(slot.size, answerInsets + answerHeaderHeight + answerFirstLineHeight)
            if (!readable && !list.isScrollInProgress) list.scrollToItem(index = 2)
        }
        LazyColumn(
            Modifier.fillMaxSize().testTag("lesscards_review"),
            state = list,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "review-progress") {
                val completed = (total - remaining).coerceIn(0, total)
                Column(column, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            words.t("$remaining remaining", "Осталось карточек: $remaining", "$remaining fișe rămase"),
                            Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant
                        )
                        Text(
                            "$completed / $total", style = MaterialTheme.typography.labelLarge, color = colors.onSurface,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { if (total == 0) 0f else completed.toFloat() / total },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        trackColor = colors.surfaceContainerHighest,
                    )
                }
            }
            if (card == null) {
                item(key = "review-outcome") {
                    ReviewCardStack(column) {
                        if (saving) {
                            Text(words.t("Saving review…", "Сохраняем ответ…", "Salvăm răspunsul…"),
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.titleLarge)
                        } else {
                            Text(
                                if (confirmed) words.t("Review complete", "Повторение завершено", "Recapitulare încheiată")
                                else words.t("No cards left to review", "Нет карточек для повторения", "Nu mai sunt fișe de recapitulat"),
                                Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge
                            )
                            if (confirmed) {
                                Text(words.t("$total cards · $attempts answers", "Карточек: $total · Ответов: $attempts", "$total fișe · $attempts răspunsuri"),
                                    color = colors.onSurfaceVariant)
                            }
                            LessonButton(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
                                LessCardsCompletionMark(confirmed, reducedMotion)
                                Text(words.t("Done", "Готово", "Gata"))
                            }
                        }
                    }
                }
            } else {
                item(key = "question") {
                    ReviewCardStack(column) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            LessCardsRevealInk(extent = { 1f })
                            Text(words.t("Question", "Вопрос", "Întrebare"), Modifier.semantics { heading() },
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                        }
                        Text(card.front, style = MaterialTheme.typography.titleMedium)
                    }
                }
                item(key = "answer") {
                    if (revealed) {
                        // Commit the answer's text and height immediately. The
                        // accent's only animated state is read at draw time.
                        LessCardsAnswer(card.back, inkExtent, column,
                            onHeaderHeight = { answerHeaderHeight = it },
                            onFirstLineHeight = { answerFirstLineHeight = it },
                        )
                    } else {
                        LessonButton(
                            onClick = { revealRequested = true; onReveal() },
                            modifier = column.heightIn(min = 48.dp),
                            enabled = !saving,
                        ) { Text(words.t("Show answer", "Показать ответ", "Arată răspunsul")) }
                    }
                }
                if (revealed) {
                    item(key = "ratings") {
                        Column(column, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(words.t("Rate your recall", "Оцените ответ", "Evaluează răspunsul"),
                                Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                            LessCardsRatingButtons(card, reviewDay, saving, onRate)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LessCardsCompletionMark(confirmed: Boolean, reducedMotion: Boolean, modifier: Modifier = Modifier) {
    if (!confirmed) return
    val reveal = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) reveal.snapTo(1f)
        else reveal.animateTo(1f, tween(180, easing = LinearOutSlowInEasing))
    }
    val motion = if (reducedMotion) Modifier else Modifier.graphicsLayer {
        alpha = reveal.value
        scaleX = .75f + .25f * reveal.value
        scaleY = scaleX
    }
    Icon(Icons.Outlined.Check, contentDescription = null, modifier = modifier.padding(end = 8.dp).size(20.dp).then(motion))
}

@Composable
internal fun LessCardsRatingButtons(
    card: LessCardsCardEntity,
    reviewDay: Long,
    saving: Boolean,
    onRate: (LessCardsRating) -> Unit,
) {
    val words = LocalWords.current
    val colors = MaterialTheme.colorScheme
    // Equal neutral weight: no rating is presented as the recommended one.
    val ratingColors = ButtonDefaults.buttonColors(containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurface)
    val choices = remember(card, reviewDay, words.language) {
        LessCardsRating.entries.map { rating ->
            val days = if (rating == LessCardsRating.AGAIN) 0 else LessCardsSchedule.review(card, reviewDay, rating).interval
            Triple(rating, words.ratingLabel(rating), words.intervalLabel(days))
        }
    }
    val titleStyle = MaterialTheme.typography.labelLarge
    val intervalStyle = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val widestLine = remember(choices, titleStyle, intervalStyle, measurer) {
        choices.maxOf { (_, title, interval) ->
            maxOf(measurer.measure(title, titleStyle).size.width, measurer.measure(interval, intervalStyle).size.width)
        }
    }
    // LessonButton reserves 22 dp per side. Allow for pixel rounding at fractional densities.
    val minimumWidth = with(LocalDensity.current) { widestLine.toDp() } + 44.dp + 2.dp
    val gap = 8.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= minimumWidth * 2 + gap) 2 else 1
        val detailStyle = if (maxWidth < minimumWidth) intervalStyle.copy(letterSpacing = 0.sp) else intervalStyle
        Column(Modifier.fillMaxWidth().focusGroup(), verticalArrangement = Arrangement.spacedBy(gap)) {
            choices.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { (rating, title, interval) ->
                        LessonButton(
                            onClick = { onRate(rating) }, enabled = !saving, hapticOnPress = false,
                            modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                            colors = ratingColors,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(title, modifier = Modifier.fillMaxWidth(), style = titleStyle, textAlign = TextAlign.Center)
                                Text(interval, modifier = Modifier.fillMaxWidth(), style = detailStyle, textAlign = TextAlign.Center,
                                    color = if (saving) LocalContentColor.current else colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewCardStack(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().drawWithCache {
        val inset = 8.dp.toPx()
        val offset = 6.dp.toPx()
        val height = (size.height - offset * 2).coerceAtLeast(0f)
        val corner = CornerRadius(20.dp.toPx())
        onDrawBehind {
            drawRoundRect(colors.surfaceContainerHigh, Offset(inset * 2, offset * 2),
                Size((size.width - inset * 4).coerceAtLeast(0f), height), corner)
            drawRoundRect(colors.surfaceContainerHighest, Offset(inset, offset),
                Size((size.width - inset * 2).coerceAtLeast(0f), height), corner)
        }
    }.padding(bottom = 12.dp)) {
        Surface(shape = lessonTabShape(24.dp), color = colors.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
private fun CardStackIcon(modifier: Modifier = Modifier.size(width = 38.dp, height = 36.dp)) {
    val colors = MaterialTheme.colorScheme
    val ink = LocalLessonMarkColor.current
    Box(modifier.drawWithCache {
        val width = size.width
        val height = size.height
        val sheet = Size(width * .78f, height * .70f)
        val radius = CornerRadius(5.dp.toPx())
        onDrawBehind {
            drawRoundRect(colors.surfaceContainerHighest, Offset(width * .21f, height * .25f), sheet, radius)
            drawRoundRect(colors.surfaceBright, Offset.Zero, sheet, radius)
            drawRoundRect(ink, Offset(width * .15f, height * .20f), Size(width * .30f, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
            drawRoundRect(ink.copy(alpha = .6f), Offset(width * .15f, height * .35f),
                Size(width * .22f, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
        }
    })
}

@Composable
internal fun rememberLessCardsRevealInk(animate: Boolean, reducedMotion: Boolean): () -> Float {
    // Own the clock outside lazy items; revisiting an answer by scrolling
    // cannot replay the reveal. A restored answer has animate=false.
    val extent = remember(animate) { Animatable(if (animate && !reducedMotion) .24f else 1f) }
    LaunchedEffect(animate, reducedMotion) {
        if (!animate || reducedMotion) extent.snapTo(1f)
        else if (extent.value < 1f) extent.animateTo(1f, tween(150, easing = LinearOutSlowInEasing))
    }
    return remember(extent) { { extent.value } }
}

@Composable
internal fun LessCardsRevealInk(extent: () -> Float, modifier: Modifier = Modifier) {
    val ink = LocalLessonMarkColor.current
    // Keep the accent's layout bounds constant and read animation state only at draw time.
    Canvas(modifier.size(width = 17.dp, height = 3.dp)) {
        drawRoundRect(
            color = ink, size = Size(size.width * extent(), size.height),
            cornerRadius = CornerRadius(size.height * .5f),
        )
    }
}

@Composable
private fun LessCardsAnswer(
    answer: String,
    inkExtent: () -> Float,
    modifier: Modifier,
    onHeaderHeight: (Int) -> Unit,
    onFirstLineHeight: (Int) -> Unit,
) {
    val words = LocalWords.current
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = lessonTabShape(16.dp), color = colors.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.onSizeChanged { onHeaderHeight(it.height) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                LessCardsRevealInk(inkExtent)
                Text(words.t("Answer", "Ответ", "Răspuns"), Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            }
            Text(answer, style = MaterialTheme.typography.bodyLarge, onTextLayout = {
                if (it.lineCount > 0) onFirstLineHeight(kotlin.math.ceil(it.getLineBottom(0)).toInt())
            })
        }
    }
}

@Composable
private fun LessCardsHeader(title: String, review: Boolean, saving: Boolean, onBack: () -> Unit) {
    val words = LocalWords.current
    val typography = MaterialTheme.typography
    val header: @Composable () -> Unit = {
        LessonHeader(title) {
            LessonIconButton(onClick = onBack, enabled = !saving) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, words.t("Back", "Назад", "Înapoi"),
                    tint = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
    // Fold Sans gives the review title room even on a 320 dp display with
    // 200% text. Do not cap user font scale or change other screens' headers.
    if (review) MaterialTheme(typography = typography.copy(headlineSmall = typography.titleMedium), content = header)
    else header()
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
