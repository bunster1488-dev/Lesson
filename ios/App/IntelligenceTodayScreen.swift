import LessonCore
import SwiftUI

@MainActor
struct IntelligenceTodayScreen: View {
    let language: LessonLanguage
    let assignments: [(title: String, subject: String)]

    @AppStorage("lesson.smart-today.queue.v1") private var persistedQueue = Data()
    @State private var queue = IntelligenceStudyQueue()
    @State private var loaded = false
    @State private var issue: IntelligenceIssue?
    @State private var showEditor = false
    @State private var showSuggestions = false
    @State private var showHistory = false
    @State private var tutor: TutorRoute?
    @State private var selectedRemoval: IntelligenceStudyTask?
    @State private var confirmRemoval = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                IntelligenceHeading(icon: "scope", title: "Smart Today",
                                    detail: language.text("Соберите учебную очередь и занимайтесь по одному заданию.",
                                                          "Pregătește planul de studiu și lucrează la o temă pe rând.",
                                                          "Build a study queue and tackle one assignment at a time."))
                if let issue { intelligenceError(issue, language: language) }
                if loaded {
                    if let running = queue.tasks.first(where: { $0.startedAt != nil }) {
                        taskPanel(running)
                    }
                    taskActions
                    if showSuggestions { suggestionList }
                    waitingList
                    completedList
                }
            }
            .padding(20)
        }
        .task { load() }
        .sheet(isPresented: $showEditor) {
            IntelligenceStudyEditor(language: language) { title, subject, minutes in
                edit { $0.add(title: title, subject: subject, minutes: minutes) }
            }
        }
        .sheet(item: $tutor) { route in
            IntelligenceTranscript(language: language, conversationID: route.id) { tutor = nil }
                .padding(.top, 10)
                .background(LessonStyle.canvas)
        }
        .confirmationDialog(
            language.text("Убрать из очереди?", "Elimini din plan?", "Remove from the queue?"),
            isPresented: $confirmRemoval
        ) {
            Button(language.text("Убрать", "Elimină", "Remove"), role: .destructive) {
                if let selectedRemoval {
                    edit { $0.remove(selectedRemoval.id) }
                }
            }
        }
    }

    private var taskActions: some View {
        VStack(spacing: 8) {
            IntelligenceAction(
                title: language.text("Добавить занятие", "Adaugă o sesiune", "Add a study task"),
                icon: "plus", primary: true
            ) { showEditor = true }
            if !assignments.isEmpty {
                IntelligenceAction(
                    title: language.text("Выбрать из домашних заданий", "Alege din teme", "Choose from homework"),
                    icon: "tray", accessory: showSuggestions ? "chevron.up" : "chevron.down"
                ) { withAnimation(.snappy) { showSuggestions.toggle() } }
            }
        }
    }

    private var suggestionList: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(assignments.indices, id: \.self) { index in
                let assignment = assignments[index]
                let alreadyAdded = queue.tasks.contains {
                    $0.title == assignment.title && $0.subject == assignment.subject && $0.finishedAt == nil
                }
                IntelligenceAction(title: [assignment.subject, assignment.title].filter { !$0.isEmpty }.joined(separator: " · "),
                                   icon: alreadyAdded ? "checkmark" : "plus") {
                    edit { $0.add(title: assignment.title, subject: assignment.subject) }
                }
                .disabled(alreadyAdded)
            }
        }
        .transition(.opacity)
    }

    private var waitingList: some View {
        VStack(alignment: .leading, spacing: 11) {
            let pending = queue.tasks.filter { $0.startedAt == nil && $0.finishedAt == nil }
            if !pending.isEmpty {
                Text(language.text("В очереди", "În plan", "In the queue"))
                    .font(LessonStyle.font(17, relativeTo: .headline).weight(.semibold))
                    .accessibilityAddTraits(.isHeader)
                ForEach(pending) { task in taskPanel(task) }
            }
        }
    }

    private var completedList: some View {
        VStack(alignment: .leading, spacing: 10) {
            let done = queue.tasks.filter { $0.finishedAt != nil }
            if !done.isEmpty {
                IntelligenceAction(title: language.text("Завершено", "Finalizate", "Completed") + " · \(done.count)",
                                   icon: "checkmark.circle", accessory: showHistory ? "chevron.up" : "chevron.down") {
                    withAnimation(.snappy) { showHistory.toggle() }
                }
                if showHistory {
                    ForEach(done.reversed()) { task in
                        HStack {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(task.title).font(LessonStyle.font(15))
                                Text(timerDescription(task, at: task.finishedAt ?? .now))
                                    .font(LessonStyle.font(13, relativeTo: .footnote))
                                    .foregroundStyle(LessonStyle.muted)
                            }
                            Spacer()
                            removeTask(task)
                        }
                        .padding(12)
                        .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 16))
                    }
                }
            }
        }
    }

    private func taskPanel(_ task: IntelligenceStudyTask) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                VStack(alignment: .leading, spacing: 5) {
                    if !task.subject.isEmpty {
                        Text(task.subject).font(LessonStyle.font(13, relativeTo: .footnote))
                            .foregroundStyle(LessonStyle.accent)
                    }
                    Text(task.title).font(LessonStyle.font(17, relativeTo: .headline).weight(.semibold))
                }
                Spacer()
                removeTask(task)
            }
            if task.startedAt != nil {
                TimelineView(.periodic(from: .now, by: 1)) { timeline in
                    Text(timerDescription(task, at: timeline.date))
                        .font(LessonStyle.mono(23, relativeTo: .title3))
                        .accessibilityAddTraits(.updatesFrequently)
                }
            } else {
                Text(timerDescription(task, at: .now))
                    .font(LessonStyle.mono(17, relativeTo: .headline))
            }
            ViewThatFits {
                HStack { durationControl(task); Spacer(); playButton(task) }
                VStack(alignment: .leading) { durationControl(task); playButton(task) }
            }
            IntelligenceAction(title: language.text("Открыть ИИ-репетитора", "Deschide tutorele AI", "Open AI tutor"),
                               icon: "sparkles", accessory: "chevron.right") {
                do {
                    tutor = TutorRoute(id: try IntelligenceChatStore.shared.open(task.context))
                    issue = nil
                } catch {
                    issue = .storage
                }
            }
            if task.startedAt != nil || task.elapsedBeforeResume > 0 {
                IntelligenceAction(title: language.text("Завершить занятие", "Încheie sesiunea", "Finish study task"),
                                   icon: "checkmark.circle") {
                    edit { $0.finish(task.id, at: .now) }
                }
            }
        }
        .padding(14)
        .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 20))
    }

    private func playButton(_ task: IntelligenceStudyTask) -> some View {
        IntelligenceAction(
            title: task.startedAt == nil ? language.text("Начать", "Pornește", "Start") :
                language.text("Пауза", "Pauză", "Pause"),
            icon: task.startedAt == nil ? "play.fill" : "pause.fill", primary: true
        ) {
            edit { queue in
                if task.startedAt == nil { queue.resume(task.id, at: .now) }
                else { queue.pause(task.id, at: .now) }
            }
        }
    }

    private func durationControl(_ task: IntelligenceStudyTask) -> some View {
        HStack(spacing: 8) {
            Button {
                edit { $0.setMinutes(task.minutes - 5, for: task.id) }
            } label: {
                Image(systemName: "minus").frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .disabled(task.minutes <= 5)
            .accessibilityLabel(language.text("Уменьшить длительность", "Scurtează durata", "Shorten duration"))
            Text(language.text("\(task.minutes) мин", "\(task.minutes) min", "\(task.minutes) min"))
                .font(LessonStyle.font(14, relativeTo: .subheadline))
            Button {
                edit { $0.setMinutes(task.minutes + 5, for: task.id) }
            } label: {
                Image(systemName: "plus").frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .disabled(task.minutes >= 180)
            .accessibilityLabel(language.text("Увеличить длительность", "Mărește durata", "Increase duration"))
        }
        .background(LessonStyle.accent.opacity(0.10), in: RoundedRectangle(cornerRadius: 14))
    }

    private func removeTask(_ task: IntelligenceStudyTask) -> some View {
        Button {
            selectedRemoval = task
            confirmRemoval = true
        } label: {
            Image(systemName: "xmark").foregroundStyle(LessonStyle.muted)
                .frame(width: 44, height: 44)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(language.text("Убрать занятие", "Elimină sesiunea", "Remove study task"))
    }

    private func timerDescription(_ task: IntelligenceStudyTask, at now: Date) -> String {
        let total = Int(min(86_400, max(0, task.elapsed(at: now))))
        let elapsed = String(format: "%02d:%02d", total / 60, total % 60)
        return elapsed + " / " + String(task.minutes) + language.text(" мин", " min", " min")
    }

    private func load() {
        guard !loaded else { return }
        if !persistedQueue.isEmpty {
            guard let value = try? JSONDecoder().decode(IntelligenceStudyQueue.self, from: persistedQueue) else {
                issue = .storage
                return
            }
            queue = value
        }
        loaded = true
    }

    private func edit(_ update: (inout IntelligenceStudyQueue) -> Void) {
        guard loaded else { return }
        var next = queue
        update(&next)
        guard let encoded = try? JSONEncoder().encode(next) else {
            issue = .storage
            return
        }
        persistedQueue = encoded
        queue = next
        issue = nil
    }

    private struct TutorRoute: Identifiable { let id: UUID }
}

@MainActor
private struct IntelligenceStudyEditor: View {
    let language: LessonLanguage
    let save: (String, String, Int) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var title = ""
    @State private var subject = ""
    @State private var minutes = 20

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 13) {
                IntelligenceHeading(icon: "text.badge.plus",
                                    title: language.text("Новое занятие", "Sesiune nouă", "New study task"),
                                    detail: language.text("Добавьте предмет или конкретное задание.",
                                                          "Adaugă o disciplină sau o temă concretă.",
                                                          "Add a subject or a specific assignment."))
                TextField(language.text("Что сделать", "Ce vrei să faci", "What to study"), text: $title, axis: .vertical)
                    .lineLimit(2...5)
                    .modifier(LessonField())
                TextField(language.text("Предмет", "Disciplina", "Subject"), text: $subject)
                    .modifier(LessonField())
                HStack {
                    Button { minutes -= 5 } label: {
                        Image(systemName: "minus").frame(width: 44, height: 44)
                    }
                    .disabled(minutes <= 5)
                    .accessibilityLabel(language.text("Уменьшить длительность", "Scurtează durata", "Shorten duration"))
                    Text(language.text("\(minutes) мин", "\(minutes) min", "\(minutes) min"))
                    Button { minutes += 5 } label: {
                        Image(systemName: "plus").frame(width: 44, height: 44)
                    }
                    .disabled(minutes >= 180)
                    .accessibilityLabel(language.text("Увеличить длительность", "Mărește durata", "Increase duration"))
                }
                .buttonStyle(.plain)
                .padding(.horizontal, 7)
                .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 14))
                IntelligenceAction(title: language.text("Добавить", "Adaugă", "Add"), icon: "checkmark", primary: true) {
                    let lesson = subject.trimmingCharacters(in: .whitespacesAndNewlines)
                    let work = title.trimmingCharacters(in: .whitespacesAndNewlines)
                    save(work.isEmpty ? lesson : work, lesson, minutes)
                    dismiss()
                }
                .disabled((title + subject).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                IntelligenceAction(title: language.text("Отмена", "Anulează", "Cancel"), icon: "xmark") { dismiss() }
            }
            .padding(20)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(LessonStyle.canvas)
    }
}
