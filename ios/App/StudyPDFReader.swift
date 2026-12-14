import LessonCore
import PDFKit
import SwiftUI

@MainActor
struct StudyPDFReader: View {
    let language: LessonLanguage
    let source: URL
    let requestedPage: Int?
    let save: (StudyMaterial) -> Bool

    @Environment(\.dismiss) private var dismiss
    @State private var material: StudyMaterial
    @State private var document: PDFDocument?
    @State private var page: Int
    @State private var pageInput = ""
    @State private var command: PageCommand?
    @State private var loadFailed = false
    @State private var showNavigation = false
    @State private var message: String?
    @State private var query = ""
    @State private var search: Search?
    @State private var matches: [Hit] = []
    @State private var searching = false
    @State private var contextTask: Task<Void, Never>?
    @State private var preparingContext = false
    @State private var pickingContext = false
    @State private var conversation: PageConversation?

    init(language: LessonLanguage, source: URL, material: StudyMaterial, requestedPage: Int?,
         save: @escaping (StudyMaterial) -> Bool) {
        self.language = language
        self.source = source
        self.requestedPage = requestedPage
        self.save = save
        _material = State(initialValue: material)
        _page = State(initialValue: material.lastPage)
    }

    private struct PageCommand: Equatable {
        let id = UUID()
        let index: Int
    }

    private struct Search: Equatable, Sendable {
        let id = UUID()
        let query: String
        let recognizeScans: Bool
    }

    private struct PageConversation: Identifiable {
        let id: UUID
        let attachment: Data?
    }

    private struct Hit: Identifiable, Sendable {
        let id: Int
        let excerpt: String
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if let document {
                    if showNavigation { controls(document) }
                    if let message {
                        StudyMessage(text: message)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                    }
                    PDFCanvas(document: document, command: command, onPage: pageDidChange)
                    if preparingContext {
                        HStack {
                            ProgressView(language.text("Читаю эту страницу", "Citesc pagina", "Reading this page"))
                            Button(language.text("Отмена", "Anulează", "Cancel")) { contextTask?.cancel() }
                                .buttonStyle(StudyActionStyle())
                        }
                        .padding(.horizontal, 12)
                    }
                    pager(document)
                } else if loadFailed {
                    StudyMessage(text: language.text("Не удалось открыть PDF.", "PDF-ul nu a putut fi deschis.", "The PDF could not be opened."))
                        .padding(16)
                } else {
                    ProgressView()
                }
            }
            .navigationTitle(material.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(language.text("Закрыть", "Închide", "Close")) { dismiss() }
                }
                if document != nil {
                    ToolbarItemGroup(placement: .primaryAction) {
                        Button {
                            pickingContext = true
                        } label: {
                            Label(language.text("Спросить ИИ об этой странице", "Întreabă AI despre pagină", "Ask AI about this page"), systemImage: "sparkles")
                        }
                        .disabled(preparingContext)
                        Button {
                            showNavigation.toggle()
                        } label: {
                            Label(language.text("Страница и поиск", "Pagină și căutare", "Page and search"), systemImage: "magnifyingglass")
                        }
                    }
                }
            }
        }
        .task { open() }
        .task(id: material.lastPage) {
            guard document != nil else { return }
            try? await Task.sleep(for: .milliseconds(350))
            guard !Task.isCancelled else { return }
            _ = save(material)
        }
        .task(id: search) {
            guard let search else { return }
            await find(search)
        }
        .confirmationDialog(
            language.text("Что взять в чат?", "Ce aduci în conversație?", "What should go in the chat?"),
            isPresented: $pickingContext,
            titleVisibility: .visible
        ) {
            Button(language.text("Текст страницы", "Textul paginii", "Page text")) { askAboutPage(includeImage: false) }
            Button(language.text("Текст и изображение страницы", "Textul și imaginea paginii", "Page text and image")) { askAboutPage(includeImage: true) }
        } message: {
            Text(language.text("Материал уйдёт провайдеру, когда вы отправите сообщение в чате.",
                               "Materialul ajunge la furnizor când trimiți mesajul în chat.",
                               "The material goes to your provider when you send a message in the chat."))
        }
        .sheet(item: $conversation) { selected in
            IntelligenceTranscript(language: language, conversationID: selected.id,
                                   initialAttachment: selected.attachment, exit: { conversation = nil })
                .background(LessonStyle.canvas.ignoresSafeArea())
        }
        .onDisappear {
            contextTask?.cancel()
            if document != nil { _ = save(material) }
        }
    }

    private func pager(_ document: PDFDocument) -> some View {
        let name = pageName(page, in: document)
        return HStack(spacing: 6) {
            Button {
                go(page - 1)
            } label: {
                Image(systemName: "chevron.left")
            }
            .buttonStyle(StudyActionStyle())
            .disabled(page <= 0)
            .accessibilityLabel(language.text("Предыдущая страница", "Pagina anterioară", "Previous page"))
            Spacer(minLength: 6)
            Text("\(name) / \(document.pageCount)")
                .font(.callout.monospacedDigit())
                .lineLimit(1)
                .truncationMode(.middle)
                .accessibilityLabel(language.text("Страница \(name) из \(document.pageCount)",
                                                 "Pagina \(name) din \(document.pageCount)",
                                                 "Page \(name) of \(document.pageCount)"))
                .accessibilityIdentifier("study.library.page")
            Spacer(minLength: 6)
            Button {
                material.toggleBookmark(page)
                if !save(material) {
                    message = language.text("Не удалось сохранить закладку.", "Marcajul nu a putut fi salvat.", "The bookmark could not be saved.")
                }
            } label: {
                Image(systemName: material.bookmarkedPages.contains(page) ? "bookmark.fill" : "bookmark")
            }
            .buttonStyle(StudyActionStyle())
            .accessibilityLabel(language.text("Закладка страницы", "Marcajul paginii", "Page bookmark"))
            .accessibilityAddTraits(material.bookmarkedPages.contains(page) ? .isSelected : [])
            Button {
                go(page + 1)
            } label: {
                Image(systemName: "chevron.right")
            }
            .buttonStyle(StudyActionStyle())
            .disabled(page + 1 >= document.pageCount)
            .accessibilityLabel(language.text("Следующая страница", "Pagina următoare", "Next page"))
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(LessonStyle.surface)
    }

    private func controls(_ document: PDFDocument) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                StudyEntry(label: language.text("Номер страницы", "Numărul paginii", "Page number"), text: $pageInput)
                    .keyboardType(.numberPad)
                Button(language.text("Перейти к странице", "Mergi la pagină", "Go to page")) {
                    let input = pageInput.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard let page = pageIndex(number: input, document: document) else {
                        message = missingPage
                        return
                    }
                    go(page)
                    showNavigation = false
                }
                .buttonStyle(StudyActionStyle())
                .disabled(pageInput.isEmpty)
                ForEach(material.bookmarkedPages.filter { (0..<document.pageCount).contains($0) }, id: \.self) { bookmark in
                    let name = pageName(bookmark, in: document)
                    Button {
                        go(bookmark)
                        showNavigation = false
                    } label: {
                        Label(language.text("Страница \(name)", "Pagina \(name)", "Page \(name)"), systemImage: "bookmark")
                    }
                    .buttonStyle(StudyActionStyle())
                }
                StudyEntry(label: language.text("Найти в учебнике", "Caută în manual", "Find in textbook"), text: $query)
                Button(language.text("Искать текст", "Caută text", "Search text")) { startSearch(ocr: false) }
                    .buttonStyle(StudyActionStyle(prominent: true))
                    .disabled(query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                Button(language.text("Искать и в сканах", "Caută și în scanări", "Search scanned pages too")) { startSearch(ocr: true) }
                    .buttonStyle(StudyActionStyle())
                    .disabled(query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                if searching {
                    ProgressView(language.text("Ищу по страницам", "Caut în pagini", "Searching pages"))
                    Button(language.text("Остановить поиск", "Oprește căutarea", "Stop search")) {
                        search = nil
                        searching = false
                    }
                    .buttonStyle(StudyActionStyle())
                }
                ForEach(matches) { match in
                    let name = pageName(match.id, in: document)
                    Button {
                        go(match.id)
                        showNavigation = false
                    } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(language.text("Страница \(name)", "Pagina \(name)", "Page \(name)")).font(.headline)
                            Text(match.excerpt).lineLimit(2)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .buttonStyle(StudyActionStyle())
                }
            }
            .padding(12)
        }
        .frame(maxHeight: 260)
        .background(LessonStyle.surface)
    }

    private var missingPage: String {
        language.text("Такой страницы нет в этом файле.", "Această pagină lipsește din fișier.", "This page is outside the document.")
    }

    private func open() {
        guard document == nil, !loadFailed else { return }
        guard let opened = PDFDocument(url: source), !opened.isLocked, opened.pageCount > 0 else {
            loadFailed = true
            return
        }
        document = opened
        if let requestedPage, let matched = pageIndex(number: String(requestedPage), document: opened) {
            go(matched)
        } else {
            go(min(max(0, page), opened.pageCount - 1))
            if requestedPage != nil { message = missingPage }
        }
    }

    private func pageIndex(number: String, document: PDFDocument) -> Int? {
        TextbookPage.index(for: number, pageCount: document.pageCount) { document.page(at: $0)?.label }
    }

    private func pageName(_ index: Int, in document: PDFDocument) -> String {
        TextbookPage.reference(at: index, label: document.page(at: index)?.label)
    }

    private func go(_ index: Int) {
        guard let document, (0..<document.pageCount).contains(index) else { return }
        message = nil
        command = PageCommand(index: index)
        pageDidChange(index)
    }

    private func pageDidChange(_ index: Int) {
        if index != page { contextTask?.cancel() }
        page = index
        material.lastPage = index
    }

    private func askAboutPage(includeImage: Bool) {
        guard !preparingContext, let document, document.page(at: page) != nil else { return }
        let index = page
        let url = source
        let title = material.title
        let name = pageName(index, in: document)
        let reference = language.text("\(title) · стр. \(name)", "\(title) · p. \(name)", "\(title) · p. \(name)")
        preparingContext = true
        message = nil
        contextTask = Task {
            defer { preparingContext = false; contextTask = nil }
            let reader = Task.detached(priority: .userInitiated) {
                try Self.pageEvidence(in: url, index: index, includeImage: includeImage)
            }
            do {
                let evidence = try await withTaskCancellationHandler {
                    try await reader.value
                } onCancel: {
                    reader.cancel()
                }
                try Task.checkCancellation()
                guard !evidence.text.isEmpty || evidence.image != nil else {
                    message = language.text("Не удалось прочитать текст этой страницы.",
                                             "Textul paginii nu a putut fi citit.",
                                             "The text on this page could not be read.")
                    return
                }
                let context = IntelligenceStudyContext(taskID: UUID(), subject: title, task: evidence.text, sourceReference: reference)
                do {
                    let id = try IntelligenceChatStore.shared.open(context, title: reference)
                    conversation = PageConversation(id: id, attachment: evidence.image)
                } catch {
                    message = language.text("Не удалось открыть беседу.", "Conversația nu a putut fi deschisă.", "The conversation could not be opened.")
                }
            } catch is CancellationError {
                return
            } catch {
                message = language.text("Не удалось прочитать текст этой страницы.",
                                         "Textul paginii nu a putut fi citit.",
                                         "The text on this page could not be read.")
            }
        }
    }

    private nonisolated static func pageEvidence(in url: URL, index: Int, includeImage: Bool) throws
        -> (text: String, image: Data?) {
        guard let pdf = PDFDocument(url: url), let page = pdf.page(at: index) else {
            throw StudyImageText.ImageError.unreadable
        }
        let embedded = page.string?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !includeImage && !embedded.isEmpty { return (String(embedded.prefix(4_000)), nil) }

        try Task.checkCancellation()
        guard let image = page.thumbnail(of: CGSize(width: 1_350, height: 1_750), for: .cropBox).jpegData(compressionQuality: 0.86)
        else { throw StudyImageText.ImageError.unreadable }

        let recognized = embedded.isEmpty ? (try? StudyImageText.read(image, math: false).joined(separator: "\n")) ?? "" : embedded
        try Task.checkCancellation()
        let attachment = includeImage ? try IntelligencePhoto.resize(image) : nil
        return (String(recognized.prefix(4_000)), attachment)
    }

    private func startSearch(ocr: Bool) {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !term.isEmpty else { return }
        searching = true
        message = nil
        matches = []
        search = Search(query: term, recognizeScans: ocr)
    }

    private func find(_ request: Search) async {
        let url = source
        let job = Task.detached(priority: .userInitiated) {
            guard let pdf = PDFDocument(url: url) else { throw StudyImageText.ImageError.unreadable }
            var results: [Hit] = []
            for index in 0..<pdf.pageCount {
                try Task.checkCancellation()
                let hit: Hit? = autoreleasepool {
                    guard let page = pdf.page(at: index) else { return nil }
                    if let text = page.string, let excerpt = Self.excerpt(in: text, term: request.query) {
                        return Hit(id: index, excerpt: excerpt)
                    }
                    guard request.recognizeScans,
                          let data = page.thumbnail(of: CGSize(width: 1_350, height: 1_750), for: .cropBox).jpegData(compressionQuality: 0.85),
                          let recognized = try? StudyImageText.read(data, math: false),
                          let excerpt = Self.excerpt(in: recognized.joined(separator: " "), term: request.query)
                    else { return nil }
                    return Hit(id: index, excerpt: excerpt)
                }
                if let hit { results.append(hit) }
                if results.count == 80 { break }
            }
            return results
        }
        do {
            let hits = try await withTaskCancellationHandler {
                try await job.value
            } onCancel: {
                job.cancel()
            }
            try Task.checkCancellation()
            guard search == request else { return }
            matches = hits
            searching = false
            if hits.isEmpty {
                message = language.text("Совпадений нет.", "Nicio potrivire.", "No matches.")
            }
        } catch is CancellationError {
            return
        } catch {
            guard search == request else { return }
            searching = false
            message = language.text("Поиск не завершился.", "Căutarea nu s-a încheiat.", "The search could not finish.")
        }
    }

    private nonisolated static func excerpt(in text: String, term: String) -> String? {
        let normalized = text.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        guard let match = normalized.range(of: term, options: [.caseInsensitive, .diacriticInsensitive]) else { return nil }
        let start = normalized.index(match.lowerBound, offsetBy: -60, limitedBy: normalized.startIndex) ?? normalized.startIndex
        let end = normalized.index(match.upperBound, offsetBy: 70, limitedBy: normalized.endIndex) ?? normalized.endIndex
        return String(normalized[start..<end])
    }

    private struct PDFCanvas: UIViewRepresentable {
        let document: PDFDocument
        let command: PageCommand?
        let onPage: (Int) -> Void

        func makeCoordinator() -> Coordinator { Coordinator(onPage: onPage) }

        func makeUIView(context: Context) -> PDFView {
            let view = PDFView()
            view.autoScales = true
            view.displayMode = .singlePageContinuous
            view.document = document
            NotificationCenter.default.addObserver(context.coordinator, selector: #selector(Coordinator.didTurn(_:)), name: .PDFViewPageChanged, object: view)
            return view
        }

        func updateUIView(_ view: PDFView, context: Context) {
            context.coordinator.onPage = onPage
            guard let command, context.coordinator.commandID != command.id,
                  let target = document.page(at: command.index) else { return }
            let coordinator = context.coordinator
            coordinator.commandID = command.id
            DispatchQueue.main.async {
                guard coordinator.commandID == command.id else { return }
                view.go(to: target)
            }
        }

        static func dismantleUIView(_ view: PDFView, coordinator: Coordinator) {
            NotificationCenter.default.removeObserver(coordinator)
        }

        final class Coordinator: NSObject {
            var onPage: (Int) -> Void
            var commandID: UUID?
            init(onPage: @escaping (Int) -> Void) { self.onPage = onPage }

            @objc func didTurn(_ notification: Notification) {
                guard let view = notification.object as? PDFView, let page = view.currentPage,
                      let index = view.document?.index(for: page), index != NSNotFound else { return }
                DispatchQueue.main.async { self.onPage(index) }
            }
        }
    }
}
