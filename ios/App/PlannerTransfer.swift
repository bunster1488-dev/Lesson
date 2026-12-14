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
    @State private var choosingRecovery = false
    @State private var document = PlannerBackupDocument()
    @State private var preview: PlannerData?
    @State private var encryptedArchive: PortablePlannerBackup?
    @State private var showingPassword = false
    @State private var password = ""
    @State private var unlockFailed = false

    private enum BackupInput: Sendable {
        case planner(PlannerData)
        case protected(PortablePlannerBackup)
    }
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
                    openBackup()
                } label: {
                    Label(language.text("Открыть копию", "Deschide copia", "Open a backup"), systemImage: "folder")
                }
                .buttonStyle(LessonAction())
                .disabled(reading || store.loadError != nil)
                .accessibilityIdentifier("lesson.transfer.open")
                Text(language.text(
                    "Поддерживаются копии плана iOS и открытые и зашифрованные копии Lesson для Android. Импортируются только данные плана: без учебников, заметок, карточек и истории чатов.",
                    "Sunt acceptate copiile planului iOS și copiile Lesson pentru Android, necriptate și criptate. Se importă doar datele planului, fără manuale, notițe, fișe sau conversații.",
                    "Supports iOS planner backups and unencrypted and encrypted Lesson Android backups. Only planner data is imported, not textbooks, notes, flashcards, or chat history."
                ))
                .font(LessonStyle.font(13, relativeTo: .footnote)).foregroundStyle(LessonStyle.muted)
                if store.canRestorePrevious {
                    Button(language.text("Вернуть предыдущий план", "Revino la planul anterior", "Restore previous planner"),
                           systemImage: "arrow.uturn.backward") {
                        choosingRecovery = true
                    }
                    .buttonStyle(LessonAction())
                    .disabled(reading)
                }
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
                        .accessibilityIdentifier("lesson.transfer.restore")
                    }
                    .plannerPanel()
                }
                if let status {
                    Text(status).font(.footnote).foregroundStyle(LessonStyle.muted)
                        .accessibilityIdentifier("lesson.transfer.restored")
                }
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
        .sheet(isPresented: $showingPassword, onDismiss: clearPassword) {
            NavigationStack {
                Form {
                    SecureField(language.text("Пароль копии", "Parola copiei", "Backup password"), text: $password)
                        .textContentType(.password)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .disabled(reading)
                    Text(language.text("Копия открывается на устройстве. Пароль не сохраняется.",
                                       "Copia se deschide pe dispozitiv. Parola nu se salvează.",
                                       "The backup is opened on this device. The password is not saved."))
                    if unlockFailed {
                        Text(language.text("Не удалось открыть копию. Проверьте пароль и файл.",
                                           "Copia nu a putut fi deschisă. Verifică parola și fișierul.",
                                           "Could not open the backup. Check the password and the file."))
                            .foregroundStyle(.red)
                    }
                    if reading { ProgressView() }
                }
                .navigationTitle(language.text("Открыть копию", "Deschide copia", "Open backup"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(language.text("Отмена", "Anulează", "Cancel")) { showingPassword = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(language.text("Открыть", "Deschide", "Unlock"), action: unlock)
                            .disabled(reading || !(8...256).contains(password.utf16.count))
                    }
                }
            }
            .interactiveDismissDisabled(reading)
        }
        .confirmationDialog(language.text(
            "Заменить текущие данные плана?", "Înlocuiești datele planului curent?", "Replace the current planner data?"
        ), isPresented: $needsConfirmation, titleVisibility: .visible) {
            Button(language.text("Восстановить", "Restaurează", "Restore"), role: .destructive, action: replace)
        }
        .alert(language.text("Вернуть предыдущий план?", "Revii la planul anterior?", "Restore the previous planner?"),
               isPresented: $choosingRecovery) {
            Button(language.text("Отмена", "Anulează", "Cancel"), role: .cancel) {}
            Button(language.text("Восстановить", "Restaurează", "Restore"), role: .destructive) {
                do {
                    try store.restorePreviousBackup()
                    preview = nil
                    status = language.text("Предыдущий план восстановлен", "Planul anterior a fost restaurat",
                                           "Previous planner restored")
                } catch { showError() }
            }
        }
    }

    private func openBackup() {
        #if DEBUG && targetEnvironment(simulator)
        do {
            if let fixture = try LessonSmokeFixtures.makeAndroidBackup() {
                read(fixture)
                return
            }
        } catch {
            showError()
            return
        }
        #endif
        importing = true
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
                let input = try await Task.detached(priority: .userInitiated) { () throws -> BackupInput in
                    let scoped = file.startAccessingSecurityScopedResource()
                    defer { if scoped { file.stopAccessingSecurityScopedResource() } }
                    let bytes = try PlannerBackup.read(file, maxBytes: PortablePlannerBackup.maxBytes)
                    if let archive = try PortablePlannerBackup.detect(bytes) { return .protected(archive) }
                    return .planner(try PlannerBackup.decode(bytes))
                }.value
                switch input {
                case let .planner(plan): preview = plan
                case let .protected(archive):
                    encryptedArchive = archive
                    showingPassword = true
                }
            } catch { showError() }
        }
    }

    private func unlock() {
        guard !reading, let encryptedArchive else { return }
        let candidate = password
        password = ""
        unlockFailed = false
        reading = true
        Task {
            defer { reading = false }
            do {
                let plan = try await Task.detached(priority: .userInitiated) {
                    try encryptedArchive.decode(password: candidate)
                }.value
                guard showingPassword else { return }
                preview = plan
                showingPassword = false
            } catch {
                if showingPassword { unlockFailed = true }
            }
        }
    }

    private func clearPassword() {
        encryptedArchive = nil
        password = ""
        unlockFailed = false
    }

    private func replace() {
        guard let preview else { return }
        do {
            try store.restoreBackup(preview)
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
