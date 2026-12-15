package app.lesson.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import app.lesson.ai.sectionTitle
import kotlinx.coroutines.launch
import app.lesson.data.BookEntity
import app.lesson.library.DocumentTextExtraction
import app.lesson.library.LocalDocumentText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import java.io.Closeable

private class PdfSession(val renderer: PdfRenderer) : Closeable {
    val pageCount = renderer.pageCount
    override fun close() = renderer.close()
}

private enum class PdfProblem { OPEN_FAILED, PAGE_UNAVAILABLE }

/** A real offline PDF reader. Only one rendered page is retained; zoom is a GPU transform. */
@Composable internal fun DocumentReader(
    book: BookEntity,
    onBack: () -> Unit,
    initialPage: Int = 0,
    handleBack: Boolean = true,
    onAskAtPosition: ((BookStudyPosition) -> Unit)? = null,
    onStudyPack: ((Int?) -> Unit)? = null,
    homeworkPosition: BookStudyPosition? = null,
) {
    if (book.mimeType.equals("text/plain", true) || book.title.endsWith(".txt", true)) {
        TextDocumentReader(book, onBack, handleBack, onAskAtPosition, onStudyPack, homeworkPosition)
        return
    }
    val w=LocalWords.current;val context=LocalContext.current
    var page by rememberSaveable(book.uri){mutableIntStateOf(initialPage.coerceAtLeast(0))}
    var attempt by remember(book.uri) { mutableIntStateOf(0) }
    var session by remember(book.uri, attempt) { mutableStateOf<PdfSession?>(null) }
    var bitmap by remember(book.uri, attempt, page) { mutableStateOf<Bitmap?>(null) }
    var problem by remember(book.uri, attempt, page) { mutableStateOf<PdfProblem?>(null) }
    val loading = bitmap == null && problem == null
    var zoom by remember(page){mutableFloatStateOf(1f)};var panX by remember(page){mutableFloatStateOf(0f)};var panY by remember(page){mutableFloatStateOf(0f)}
    BackHandler(enabled = handleBack, onBack=onBack)
    LaunchedEffect(book.uri, attempt) {
        var opened: PdfSession? = null
        try {
            withContext(Dispatchers.IO) {
                opened = PdfSession(LocalDocumentText.openPdfRenderer(context, Uri.parse(book.uri)))
            }
            val current = checkNotNull(opened)
            check(current.pageCount > 0)
            // A provider may return a shorter file at the same URI. Keep the requested
            // index for Retry and let finally close this renderer without publishing it.
            if (page !in 0 until current.pageCount) {
                problem = PdfProblem.PAGE_UNAVAILABLE
                return@LaunchedEffect
            }
            session = current
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = PdfProblem.OPEN_FAILED
        } catch (_: OutOfMemoryError) {
            problem = PdfProblem.OPEN_FAILED
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                opened?.let { current -> synchronized(current) { current.close() } }
            }
        }
    }
    LaunchedEffect(session, page) {
        val current = session ?: return@LaunchedEffect
        val requestedPage = page
        try {
            val rendered=withContext(Dispatchers.IO){synchronized(current){
                current.renderer.openPage(requestedPage).use{pdfPage->
                    val scale=minOf(1440f/pdfPage.width,4096f/pdfPage.height);val width=(pdfPage.width*scale).toInt().coerceAtLeast(1);val height=(pdfPage.height*scale).toInt().coerceAtLeast(1)
                    Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also{it.eraseColor(android.graphics.Color.WHITE);pdfPage.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)}
                }
            }}
            if (page != requestedPage || session !== current) return@LaunchedEffect
            bitmap = rendered
            saveLastReadPage(context, book, requestedPage)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = PdfProblem.OPEN_FAILED
        } catch (_: OutOfMemoryError) {
            problem = PdfProblem.OPEN_FAILED
        }
    }
    val pages = session?.pageCount ?: 0
    val ready = bitmap != null && problem == null
    Column(Modifier.fillMaxSize()) {
        ReaderHeader(book.title, onBack, onStudyPack?.let { open -> { open(page + 1) } }, studyPackEnabled = ready)
        Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
            if (problem != null) Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                val missingPage = problem == PdfProblem.PAGE_UNAVAILABLE
                val number = page.toLong() + 1
                Text(if (missingPage) w.t(
                    "Page $number is unavailable in this PDF. Restore the original file and try again.",
                    "В этом PDF нет страницы $number. Верните исходный файл и нажмите «Повторить».",
                    "Pagina $number nu este disponibilă în acest PDF. Restabilește fișierul original și încearcă din nou."
                ) else w.t(
                    "This PDF could not be opened. Check file access, encryption and available memory.",
                    "Не удалось открыть PDF. Проверьте доступ к файлу, защиту паролем и свободную память.",
                    "PDF-ul nu a putut fi deschis. Verifică accesul, criptarea și memoria disponibilă."
                ))
                LessonTextButton(onClick = { attempt++ }) { Text(w.t("Try again", "Повторить", "Încearcă din nou")) }
                if (missingPage) LessonTextButton(onClick = { page = 0; attempt++ }) {
                    Text(w.t("Open first page", "Открыть первую страницу", "Deschide prima pagină"))
                }
                LessonTextButton(onClick = onBack) { Text(w.library) }
            }
            else bitmap?.let{image->Image(image.asImageBitmap(),w.t("Page","Страница","Pagina")+" ${page+1}",modifier=Modifier.fillMaxSize().pointerInput(page){detectTransformGestures{_,pan,scale,_->zoom=(zoom*scale).coerceIn(1f,4f);panX=if(zoom>1) (panX+pan.x).coerceIn(-size.width*(zoom-1)/2,size.width*(zoom-1)/2)else 0f;panY=if(zoom>1)(panY+pan.y).coerceIn(-size.height*(zoom-1)/2,size.height*(zoom-1)/2)else 0f}}.graphicsLayer{scaleX=zoom;scaleY=zoom;translationX=panX;translationY=panY})}
            if(loading)CircularProgressIndicator()
        }
        if (ready) {
            homeworkPosition?.let { marker ->
                val target = marker.page?.minus(1)?.takeIf { it in 0 until pages }
                if (target != null) HomeworkStudyPositionButton(marker, { page = target }, onAskAtPosition?.let { { it(marker) } })
            }
            StudyPositionButton(book, page + 1, onAskAtPosition)
        }
        PdfReaderControls(
            page = page, pages = pages, loading = loading, canResetZoom = zoom != 1f,
            onPrevious = { page-- },
            onResetZoom = { zoom = 1f; panX = 0f; panY = 0f },
            onNext = { page++ },
        )
    }
}

@Composable
internal fun PdfReaderControls(
    page: Int,
    pages: Int,
    loading: Boolean,
    canResetZoom: Boolean,
    onPrevious: () -> Unit,
    onResetZoom: () -> Unit,
    onNext: () -> Unit,
) {
    val w = LocalWords.current
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        LessonIconButton(onPrevious, Modifier.size(48.dp), enabled = pages > 0 && page > 0 && !loading) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, w.t("Previous page", "Предыдущая страница", "Pagina precedentă"))
        }
        // Measure both arrows and the zoom reset before wrapping the page counter.
        Text(
            if (pages == 0) "—" else "PDF · ${page + 1} / $pages",
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).semantics {
                if (pages > 0) contentDescription = w.t("Page", "Страница", "Pagina") + " ${page + 1} / $pages"
            },
        )
        LessonTextButton(enabled = canResetZoom, onClick = onResetZoom) { Text("100%") }
        LessonIconButton(onNext, Modifier.size(48.dp), enabled = page < pages - 1 && !loading) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, w.t("Next page", "Следующая страница", "Pagina următoare"))
        }
    }
}

@Composable
private fun TextDocumentReader(
    book: BookEntity,
    onBack: () -> Unit,
    handleBack: Boolean,
    onAskAtPosition: ((BookStudyPosition) -> Unit)?,
    onStudyPack: ((Int?) -> Unit)?,
    homeworkPosition: BookStudyPosition?,
) {
    val words = LocalWords.current
    val context = LocalContext.current
    var content by remember(book.uri) { mutableStateOf<String?>(null) }
    var failed by remember(book.uri) { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var textLayout by remember(book.uri) { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(book.uri) {
        when (val result = LocalDocumentText.extract(context, Uri.parse(book.uri), "text/plain", book.title)) {
            is DocumentTextExtraction.Success -> content = result.pages.joinToString("\n\n") { it.text }
            else -> failed = true
        }
    }
    BackHandler(enabled = handleBack, onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        ReaderHeader(book.title, onBack, onStudyPack?.let { open -> { open(null) } })
        if (content != null) {
            homeworkPosition?.let { marker ->
                HomeworkStudyPositionButton(marker, onOpen = {
                    val text = content.orEmpty()
                    val title = marker.topic.substringAfter(" · ", marker.topic)
                    val offset = marker.section?.let {
                        app.lesson.ai.NotesRetriever.sectionHeading(it, text)?.range?.first
                    } ?: Regex("""(?m)^.*$""").findAll(text).firstOrNull {
                        sectionTitle(it.value).equals(title, true) || it.value.trim().equals(title, true)
                    }?.range?.first
                    val y = offset?.let { index -> textLayout?.let { it.getLineTop(it.getLineForOffset(index)).toInt() } }
                    if (y != null) scope.launch { scroll.scrollToItem(0, y) }
                }, onAsk = onAskAtPosition?.let { { it(marker) } })
            }
            StudyPositionButton(book, null, onAskAtPosition)
        }
        when {
            content != null -> SelectionContainer {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), state = scroll) {
                    item { Text(content.orEmpty(), style = MaterialTheme.typography.bodyLarge, onTextLayout = { textLayout = it }) }
                }
            }
            failed -> Text(
                words.t("This text file could not be opened.", "Не удалось открыть текстовый файл.", "Fișierul text nu a putut fi deschis."),
                Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error
            )
            else -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun ReaderHeader(title: String, onBack: () -> Unit, onStudyPack: (() -> Unit)?, studyPackEnabled: Boolean = true) {
    val words = LocalWords.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LessonIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, words.library) }
        Text(title, modifier = Modifier.weight(1f), maxLines = 2)
        if (onStudyPack != null) LessonIconButton(enabled = studyPackEnabled, onClick = onStudyPack) {
            Icon(Icons.Outlined.FolderOpen, words.t("Study Pack", "Учебный набор", "Pachet de studiu"))
        }
    }
}
