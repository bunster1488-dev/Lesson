import LessonCore
import PDFKit
import SwiftUI
import UniformTypeIdentifiers

struct LibraryScreen: View {
    let language: LessonLanguage
    var requestedPage: Int? = nil

    @State private var materials: [StudyMaterial] = []
    @State private var query = ""
    @State private var selected: StudyMaterial?
    @State private var draft: StudyMaterial?
    @State private var title = ""
    @State private var note = ""
    @State private var importing = false
    @State private var showNotes = false
    @State private var isCopying = false
    @State private var loaded = false
    @State private var failure: String?
    @State private var deleteTarget: StudyMaterial?

    private var catalogFile: LessonLocalFile<[StudyMaterial]> {
        .init(url: URL.lessonStudyDirectory.appendingPathComponent("library.json"))
    }

    private var matching: [StudyMaterial] {
        let search = query.trimmingCharacters(in: .whitespacesAndNewlines)
        return search.isEmpty ? materials : materials.filter {
            $0.title.localizedCaseInsensitiveContains(search) || $0.note.localizedCaseInsensitiveContains(search)
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if let failure { StudyMessage(text: failure) }
                if loaded {
                    overview
                    if let draft { editPanel(draft) }
                    ForEach(matching) { material in materialRow(material) }
                    if matching.isEmpty && draft == nil {
                        StudyMessage(text: materials.isEmpty
                            ? language.text("Добавьте PDF или текстовый файл.", "Adaugă un PDF sau un fișier text.", "Add a PDF or text file.")
                            : language.text("Ничего не найдено.", "Niciun rezultat.", "No matching materials."))
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .task { load() }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.pdf, .plainText]) { outcome in
            switch outcome {
            case .success(let url): Task { await importFile(url) }
            case .failure: failure = fileIssue
            }
        }
        .sheet(item: $selected) { material in
            switch material.kind {
            case .pdf:
                StudyPDFReader(
                    language: language,
                    source: url(for: material),
                    material: material,
                    requestedPage: requestedPage,
                    save: { update($0) }
                )
            case .text:
                StudyTextReader(language: language, source: url(for: material), title: material.title)
            }
        }
        .sheet(isPresented: $showNotes) {
            NavigationStack {
                LessonNotesScreen(language: language)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(language.text("Закрыть", "Închide", "Close")) { showNotes = false }
                        }
                    }
                    .background(LessonStyle.canvas.ignoresSafeArea())
            }
        }
        .confirmationDialog(
            language.text("Удалить материал?", "Ștergi materialul?", "Delete material?"),
            isPresented: Binding(get: { deleteTarget != nil }, set: { if !$0 { deleteTarget = nil } }),
            titleVisibility: .visible,
            presenting: deleteTarget
        ) { item in
            Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive) { delete(item) }
        } message: { item in
            Text(item.title)
        }
    }

    private var overview: some View {
        StudyPanel {
            StudyHeading(title: language.text("Библиотека", "Bibliotecă", "Library"), icon: "books.vertical")
            if let requestedPage {
                StudyMessage(text: language.text("Выберите учебник для страницы \(requestedPage).",
                                                 "Alege manualul pentru pagina \(requestedPage).",
                                                 "Choose a textbook to open page \(requestedPage)."))
            }
            if !materials.isEmpty {
                StudyEntry(label: language.text("Поиск материалов", "Caută materiale", "Find materials"), text: $query)
            }
            Button {
                importing = true
            } label: {
                Label(language.text("Добавить PDF или текст", "Adaugă PDF sau text", "Add PDF or text"), systemImage: "doc.badge.plus")
            }
            .buttonStyle(StudyActionStyle(prominent: true))
            .disabled(isCopying)
            Button {
                showNotes = true
            } label: {
                Label(language.text("Мои заметки", "Notițele mele", "My notes"), systemImage: "square.and.pencil")
            }
            .buttonStyle(StudyActionStyle())
            if isCopying { ProgressView(language.text("Сохраняю файл", "Salvez fișierul", "Saving file")) }
        }
    }

    private func editPanel(_ item: StudyMaterial) -> some View {
        StudyPanel {
            StudyEntry(label: language.text("Название", "Titlu", "Title"), text: $title)
            StudyEntry(label: language.text("Заметка к материалу", "Notiță despre material", "Material note"), text: $note, multiline: true)
            HStack {
                Button(language.text("Сохранить", "Salvează", "Save")) {
                    let cleaned = title.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !cleaned.isEmpty, cleaned.count <= 250, note.count <= 50_000 else {
                        failure = language.text("Проверьте название и длину заметки.", "Verifică titlul și lungimea notiței.", "Check the title and note length.")
                        return
                    }
                    var updated = item
                    updated.title = cleaned
                    updated.note = note
                    if update(updated) { draft = nil }
                }
                .buttonStyle(StudyActionStyle(prominent: true))
                Button(language.text("Отмена", "Anulează", "Cancel")) { draft = nil }
                    .buttonStyle(StudyActionStyle())
            }
        }
    }

    private func materialRow(_ material: StudyMaterial) -> some View {
        StudyPanel {
            Button {
                selected = material
            } label: {
                HStack(alignment: .firstTextBaseline) {
                    Image(systemName: "book.closed")
                        .foregroundStyle(LessonStyle.accent)
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 5) {
                        Text(material.title).font(.headline)
                        if material.kind == .pdf {
                            let number = material.lastPage + 1
                            StudyMessage(text: language.text("Страница \(number)", "Pagina \(number)", "Page \(number)"))
                        }
                        if !material.note.isEmpty {
                            Text(material.note).lineLimit(2).foregroundStyle(LessonStyle.muted)
                        }
                    }
                    Spacer(minLength: 8)
                    Image(systemName: "chevron.right")
                        .foregroundStyle(LessonStyle.accent)
                        .accessibilityHidden(true)
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityAction(named: Text(language.text("Редактировать", "Editează", "Edit"))) { edit(material) }
            .accessibilityAction(named: Text(language.text("Удалить", "Șterge", "Delete"))) { deleteTarget = material }
            .contextMenu {
                Button(language.text("Редактировать", "Editează", "Edit")) { edit(material) }
                Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive) { deleteTarget = material }
            }
        }
    }

    private var fileIssue: String {
        language.text("Файл недоступен или слишком велик. Выберите PDF до 100 МБ или текст UTF‑8 до 5 МБ.",
                      "Fișierul este inaccesibil sau prea mare. Alege un PDF de până la 100 MB ori text UTF‑8 de până la 5 MB.",
                      "The file is unavailable or too large. Choose a PDF up to 100 MB or UTF‑8 text up to 5 MB.")
    }

    private var storageIssue: String {
        language.text("Не удалось открыть или сохранить библиотеку.", "Biblioteca nu a putut fi deschisă sau salvată.", "The library could not be opened or saved.")
    }

    private func url(for item: StudyMaterial) -> URL {
        URL.lessonStudyDirectory.appendingPathComponent(item.filename)
    }

    private func edit(_ item: StudyMaterial) {
        title = item.title
        note = item.note
        draft = item
        failure = nil
    }

    private func load() {
        guard !loaded else { return }
        do {
            materials = try catalogFile.load(default: [])
            loaded = true
        } catch {
            failure = storageIssue
        }
    }

    @discardableResult
    private func update(_ item: StudyMaterial) -> Bool {
        var next = materials
        if let index = next.firstIndex(where: { $0.id == item.id }) { next[index] = item }
        else { next.insert(item, at: 0) }
        return commit(next)
    }

    private func commit(_ next: [StudyMaterial]) -> Bool {
        do {
            try catalogFile.save(next)
            materials = next
            failure = nil
            return true
        } catch {
            failure = storageIssue
            return false
        }
    }

    private func delete(_ item: StudyMaterial) {
        guard commit(materials.filter { $0.id != item.id }) else { return }
        try? FileManager.default.removeItem(at: url(for: item))
        if draft?.id == item.id { draft = nil }
    }

    private func importFile(_ external: URL) async {
        guard !isCopying else { return }
        isCopying = true
        failure = nil
        defer { isCopying = false }
        let folder = URL.lessonStudyDirectory
        do {
            let imported = try await Task.detached(priority: .userInitiated) {
                try StudyLibraryImport.copy(external, into: folder)
            }.value
            if !update(imported) { try? FileManager.default.removeItem(at: url(for: imported)) }
        } catch {
            failure = fileIssue
        }
    }
}

private enum StudyLibraryImport {
    enum FileError: Error { case invalid }

    static func copy(_ source: URL, into folder: URL) throws -> StudyMaterial {
        let granted = source.startAccessingSecurityScopedResource()
        defer { if granted { source.stopAccessingSecurityScopedResource() } }
        let name = source.deletingPathExtension().lastPathComponent
        let values = try source.resourceValues(forKeys: [.contentTypeKey, .isRegularFileKey, .fileSizeKey])
        guard values.isRegularFile == true, let bytes = values.fileSize, bytes > 0 else { throw FileError.invalid }
        let pdf = values.contentType?.conforms(to: .pdf) == true || source.pathExtension.lowercased() == "pdf"
        guard bytes <= (pdf ? 100 : 5) * 1_024 * 1_024 else { throw FileError.invalid }
        let material = StudyMaterial(title: String(name.prefix(250)), kind: pdf ? .pdf : .text)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let copied = folder.appendingPathComponent(material.filename)
        do {
            try FileManager.default.copyItem(at: source, to: copied)
            if pdf {
                guard let document = PDFDocument(url: copied), document.pageCount > 0, !document.isLocked
                else { throw FileError.invalid }
            } else {
                _ = try String(contentsOf: copied, encoding: .utf8)
            }
        } catch {
            try? FileManager.default.removeItem(at: copied)
            throw error
        }
        return material
    }
}

private struct StudyTextReader: View {
    let language: LessonLanguage
    let source: URL
    let title: String
    @Environment(\.dismiss) private var dismiss
    @State private var text: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                if let text {
                    Text(text)
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(16)
                } else {
                    ProgressView().frame(maxWidth: .infinity).padding(16)
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(language.text("Закрыть", "Închide", "Close")) { dismiss() }
                }
            }
        }
        .task {
            let url = source
            let loaded = await Task.detached { try? String(contentsOf: url, encoding: .utf8) }.value
            text = loaded ?? language.text("Не удалось открыть файл.", "Fișierul nu a putut fi deschis.", "The file could not be opened.")
        }
    }
}
