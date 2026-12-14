import LessonCore
import SwiftUI
import UniformTypeIdentifiers

struct PlannerTransferScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    @State private var exporting = false
    @State private var importing = false
    @State private var reading = false
    @State private var needsConfirmation = false
    @State private var document = PlannerBackupDocument()
    @State private var preview: PlannerData?
    @State private var status: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                LessonHeading(title: language.text("Перенос плана", "Transferul planului", "Transfer planner"),
                              subtitle: language.text("Предметы, расписание, задания и оценки",
                                                      "Materii, orar, sarcini și note", "Subjects, timetable, assignments and grades"))
                PlannerLoadNotice(store: store, language: language)
                Button {
                    prepareExport()
                } label: {
                    Label(language.text("Сохранить копию плана", "Salvează o copie a planului", "Save planner backup"),
                          systemImage: "square.and.arrow.up")
                }
                .buttonStyle(LessonAction(selected: true))
                .disabled(store.loadError != nil)
                Button {
                    importing = true
                } label: {
                    Label(language.text("Открыть копию", "Deschide copia", "Open a backup"), systemImage: "folder")
                }
                .buttonStyle(LessonAction())
                .disabled(reading || store.loadError != nil)
                Text(language.text(
                    "Поддерживаются копии плана iOS и открытые JSON-копии Lesson для Android. Копия содержит данные плана.",
                    "Sunt acceptate copiile planului iOS și copiile JSON necriptate Lesson pentru Android. Copia conține datele planului.",
                    "Supports iOS planner backups and unencrypted Lesson Android JSON backups. The backup contains your planner data."
                ))
                .font(LessonStyle.font(13, relativeTo: .footnote)).foregroundStyle(LessonStyle.muted)
                if reading { ProgressView().tint(LessonStyle.accent) }
                if let preview {
                    VStack(alignment: .leading, spacing: 12) {
                        Text(language.text("Данные в копии", "Datele din copie", "Backup preview")).font(.headline)
                        Label(language.text("Предметы: \(preview.subjects.count)", "Materii: \(preview.subjects.count)", "Subjects: \(preview.subjects.count)"), systemImage: "books.vertical")
                        Label(language.text("Уроки: \(preview.lessons.count)", "Lecții: \(preview.lessons.count)", "Classes: \(preview.lessons.count)"), systemImage: "calendar")
                        Label(language.text("Задания: \(preview.homework.count)", "Sarcini: \(preview.homework.count)", "Assignments: \(preview.homework.count)"), systemImage: "list.bullet")
                        Label(language.text("Оценки: \(preview.grades.count)", "Note: \(preview.grades.count)", "Grades: \(preview.grades.count)"), systemImage: "chart.bar")
                        Button(language.text("Восстановить план", "Restaurează planul", "Restore planner")) {
                            needsConfirmation = true
                        }
                        .buttonStyle(LessonAction(selected: true))
                    }
                    .plannerPanel()
                }
                if let status { Text(status).font(.footnote).foregroundStyle(LessonStyle.muted) }
            }
            .padding(20)
        }
        .fileExporter(isPresented: $exporting, document: document, contentType: .json, defaultFilename: "Lesson-iOS-planner") { result in
            if case .failure = result { showError() }
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json, .data]) { result in
            switch result {
            case let .success(file): read(file)
            case .failure: showError()
            }
        }
        .confirmationDialog(language.text(
            "Заменить текущие данные плана?", "Înlocuiești datele planului curent?", "Replace the current planner data?"
        ), isPresented: $needsConfirmation, titleVisibility: .visible) {
            Button(language.text("Восстановить", "Restaurează", "Restore"), role: .destructive, action: replace)
        }
    }

    private func prepareExport() {
        do {
            document = PlannerBackupDocument(bytes: try PlannerBackup.encode(store.data))
            exporting = true
            status = nil
        } catch { showError() }
    }

    private func read(_ file: URL) {
        reading = true
        preview = nil
        status = nil
        Task {
            defer { reading = false }
            do {
                preview = try await Task.detached(priority: .userInitiated) {
                    let scoped = file.startAccessingSecurityScopedResource()
                    defer { if scoped { file.stopAccessingSecurityScopedResource() } }
                    return try PlannerBackup.decode(PlannerBackup.read(file))
                }.value
            } catch { showError() }
        }
    }

    private func replace() {
        guard let preview else { return }
        do {
            try store.replace(preview)
            self.preview = nil
            status = language.text("План восстановлен", "Planul a fost restaurat", "Planner restored")
        } catch { showError() }
    }

    private func showError() {
        status = language.text("Операция с копией не завершилась. Проверьте файл и свободное место.",
                               "Operațiunea nu s-a încheiat. Verifică fișierul și spațiul liber.",
                               "The transfer did not finish. Check the file and available space.")
    }
}

private struct PlannerBackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    let bytes: Data
    init(bytes: Data = Data()) { self.bytes = bytes }

    init(configuration: ReadConfiguration) throws {
        guard let bytes = configuration.file.regularFileContents else { throw PlannerError.invalidData }
        self.bytes = bytes
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: bytes)
    }
}
