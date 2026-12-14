import Foundation
import LessonCore
import SwiftUI

struct PlannerTodayScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    @State private var editor: PlannerEditorRoute?

    var body: some View {
        TimelineView(.everyMinute) { timeline in
            let today = PlannerDate.epochDay(for: timeline.date)
            let assignments = store.data.homework.filter { !$0.completed && $0.dueDay <= today }
                .sorted { $0.dueDay < $1.dueDay }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 16) {
                    LessonHeading(title: language.text("Сегодня", "Astăzi", "Today"),
                                  subtitle: plannerDate(timeline.date, language, style: .complete))
                    PlannerLoadNotice(store: store, language: language)
                    todayLesson(store.lessonContext(on: timeline.date))
                    HStack {
                        Text(language.text("К выполнению", "De făcut", "To do")).font(.headline)
                        Spacer()
                        PlannerIconButton(icon: "plus", label: language.text("Добавить задание", "Adaugă o sarcină", "Add assignment")) {
                            editor = .assignment(nil, today)
                        }
                    }
                    if assignments.isEmpty {
                        PlannerEmpty(icon: "checkmark.circle",
                                     text: language.text("На сегодня всё сделано", "Totul este gata pentru azi", "You are caught up for today"))
                    }
                    ForEach(assignments) { assignment in
                        PlannerAssignmentRow(store: store, language: language, assignment: assignment) {
                            editor = .assignment(assignment, today)
                        }
                    }
                }
                .padding(.horizontal, 18)
                .padding(.top, 8)
                .padding(.bottom, 100)
            }
        }
        .sheet(item: $editor) { PlannerRecordEditor(store: store, language: language, route: $0) }
    }

    @ViewBuilder
    private func todayLesson(_ context: PlannerLessonContext) -> some View {
        switch context {
        case let .active(entry, elapsed, remaining):
            VStack(alignment: .leading, spacing: 10) {
                Label(language.text("Идёт урок", "Lecție în curs", "Class in progress"), systemImage: "timer")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(LessonStyle.accent)
                Text(entry.subject.name).font(.title2.weight(.bold))
                ProgressView(value: Double(elapsed), total: Double(entry.lesson.duration)).tint(LessonStyle.accent)
                Text(language.text("Осталось \(remaining) мин", "Mai sunt \(remaining) min", "\(remaining) min remaining"))
                    .font(.subheadline).foregroundStyle(LessonStyle.muted)
            }
            .plannerPanel()
        case let .upcoming(entry, startsIn):
            VStack(alignment: .leading, spacing: 6) {
                Label(language.text("Следующий урок", "Următoarea lecție", "Next class"), systemImage: "clock")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(LessonStyle.accent)
                Text(entry.subject.name).font(.title2.weight(.bold))
                Text(language.text("Через \(startsIn) мин", "Peste \(startsIn) min", "In \(startsIn) min"))
                    .font(.subheadline).foregroundStyle(LessonStyle.muted)
            }
            .plannerPanel()
        case .empty:
            PlannerEmpty(icon: "calendar.badge.minus", text: language.text("Сегодня нет занятий", "Azi nu sunt lecții", "No classes today"))
        case .finished:
            PlannerEmpty(icon: "flag.checkered", text: language.text("Занятия закончились", "Lecțiile s-au încheiat", "Classes are finished"))
        }
    }
}

struct PlannerScheduleScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    @State private var day = PlannerDate.epochDay(for: .now)
    @State private var showAssignments = false
    @State private var filter = PlannerAssignmentFilter.today
    @State private var search = ""
    @State private var editor: PlannerEditorRoute?
    @State private var showSubjects = false
    @State private var showExceptions = false

    var body: some View {
        VStack(spacing: 12) {
            HStack(alignment: .center) {
                LessonHeading(title: language.text("План", "Plan", "Plan"), subtitle: nil)
                Spacer()
                Menu {
                    Button(language.text("Предметы", "Materii", "Subjects"), systemImage: "books.vertical") {
                        showSubjects = true
                    }
                    Button(language.text("Изменения расписания", "Modificări de orar", "Timetable changes"), systemImage: "calendar.badge.clock") {
                        showExceptions = true
                    }
                } label: {
                    Label(language.text("Параметры плана", "Opțiuni de plan", "Plan options"), systemImage: "ellipsis")
                        .labelStyle(.iconOnly)
                        .frame(width: 44, height: 44)
                        .background(LessonStyle.surface, in: Circle())
                }
                .tint(LessonStyle.accent)
            }
            HStack(spacing: 8) {
                tab(language.text("Расписание", "Orar", "Timetable"), assignments: false)
                tab(language.text("Задания", "Sarcini", "Assignments"), assignments: true)
            }
            if !showAssignments { dayStrip }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    PlannerLoadNotice(store: store, language: language)
                    if showAssignments {
                        assignmentList
                    } else {
                        lessonList
                    }
                }
                .padding(.bottom, 100)
            }
            .scrollIndicators(.hidden)
        }
        .padding(.horizontal, 18)
        .padding(.top, 8)
        .sheet(item: $editor) { PlannerRecordEditor(store: store, language: language, route: $0) }
        .sheet(isPresented: $showSubjects) { PlannerSubjectsScreen(store: store, language: language) }
        .sheet(isPresented: $showExceptions) { PlannerExceptionsScreen(store: store, language: language, day: day) }
    }

    private func tab(_ title: String, assignments: Bool) -> some View {
        Button {
            withAnimation(.easeInOut(duration: 0.18)) { showAssignments = assignments }
        } label: {
            Text(title)
                .font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity, minHeight: 44)
                .padding(.horizontal, 4)
                .background(showAssignments == assignments ? LessonStyle.accent.opacity(0.20) : LessonStyle.surface,
                            in: RoundedRectangle(cornerRadius: 14))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(showAssignments == assignments ? [.isSelected] : [])
    }

    private var dayStrip: some View {
        let start = day - Int64(PlannerDate.weekday(for: day) - 1)
        let today = PlannerDate.epochDay(for: .now)
        let date = PlannerDate.date(for: day) ?? .now
        return VStack(spacing: 6) {
            HStack {
                PlannerIconButton(icon: "chevron.left", label: language.text("Предыдущая неделя", "Săptămâna trecută", "Previous week")) {
                    moveDay(by: -7)
                }
                Spacer()
                Button {
                    day = today
                } label: {
                    VStack(spacing: 3) {
                        Text(date.formatted(.dateTime.month(.wide).year().locale(language.locale))).font(.headline)
                        if day != today {
                            Text(language.text("Сегодня", "Astăzi", "Today")).font(.caption).foregroundStyle(LessonStyle.accent)
                        }
                    }
                }
                .buttonStyle(.plain)
                .accessibilityHint(language.text("Перейти к сегодняшней дате", "Revino la ziua de azi", "Return to today"))
                Spacer()
                PlannerIconButton(icon: "chevron.right", label: language.text("Следующая неделя", "Săptămâna viitoare", "Next week")) {
                    moveDay(by: 7)
                }
            }
            HStack(spacing: 3) {
                ForEach(0..<7) { index in
                    let epoch = start + Int64(index)
                    let date = PlannerDate.date(for: epoch) ?? .now
                    Button {
                        if PlannerDate.supportedDays.contains(epoch) { day = epoch }
                    } label: {
                        VStack(spacing: 4) {
                            Text(date.formatted(.dateTime.weekday(.abbreviated).locale(language.locale)))
                                .font(.caption2.weight(.medium)).lineLimit(1)
                            Text(date.formatted(.dateTime.day()))
                                .font(.subheadline.weight(.semibold))
                            Circle().fill(epoch == today ? LessonStyle.accent : Color.clear)
                                .frame(width: 4, height: 4)
                                .accessibilityHidden(true)
                        }
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(epoch == day ? LessonStyle.accent.opacity(0.25) : LessonStyle.surface,
                                    in: RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(plannerDate(date, language, style: .complete))
                    .accessibilityAddTraits(epoch == day ? [.isSelected] : [])
                }
            }
            Text(PlannerDate.alternatingWeek(on: day) == .weekA
                 ? language.text("Неделя A", "Săptămâna A", "Week A")
                 : language.text("Неделя B", "Săptămâna B", "Week B"))
                .font(.caption).foregroundStyle(LessonStyle.muted)
        }
        .simultaneousGesture(DragGesture(minimumDistance: 32).onEnded { value in
            guard abs(value.translation.width) > abs(value.translation.height) * 1.5 else { return }
            moveDay(by: value.translation.width < 0 ? 7 : -7)
        })
    }

    @ViewBuilder private var lessonList: some View {
        let lessons = store.timetable.lessons(on: day)
        HStack {
            Text(language.text("Уроки", "Lecții", "Classes")).font(.headline)
            Spacer()
            PlannerIconButton(icon: "plus", label: language.text("Добавить урок", "Adaugă lecție", "Add class")) {
                editor = .lesson(nil, day)
            }
        }
        if lessons.isEmpty {
            PlannerEmpty(icon: "calendar", text: store.data.closedDays.contains(day)
                         ? language.text("День без занятий", "Zi fără lecții", "Day off")
                         : language.text("Расписание на этот день пустое", "Orarul acestei zile este gol", "Nothing scheduled for this day"))
        }
        ForEach(lessons) { entry in
            Button {
                if let original = store.data.lessons.first(where: { $0.id == entry.id }) {
                    editor = .lesson(original, day)
                }
            } label: {
                HStack(alignment: .center, spacing: 12) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(plannerClock(entry.lesson.startMinute)).font(.subheadline.weight(.semibold))
                        Text(plannerClock(entry.lesson.startMinute + entry.lesson.duration))
                            .font(.caption).foregroundStyle(LessonStyle.muted)
                    }
                    .monospacedDigit()
                    Rectangle().fill(plannerSubjectColor(entry.subject.color))
                        .frame(width: 3, height: 34).clipShape(Capsule()).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(entry.subject.name).font(.headline)
                        let details = [entry.lesson.room, entry.lesson.teacher ?? ""].filter { !$0.isEmpty }
                        if !details.isEmpty {
                            Text(details.joined(separator: " · ")).font(.caption).foregroundStyle(LessonStyle.muted)
                        }
                        if !entry.note.isEmpty {
                            Text(entry.note).font(.caption).foregroundStyle(LessonStyle.muted)
                        }
                    }
                    Spacer(minLength: 4)
                    Image(systemName: entry.changed ? "arrow.left.arrow.right" : "chevron.right")
                        .font(.caption.weight(.semibold)).foregroundStyle(LessonStyle.muted)
                        .accessibilityHidden(true)
                }
                .plannerPanel()
            }
            .buttonStyle(.plain)
        }
    }

    @ViewBuilder private var assignmentList: some View {
        let today = PlannerDate.epochDay(for: .now)
        let values = store.data.homework.filter { filter.shows($0, today: today) &&
            (search.isEmpty || $0.text.localizedCaseInsensitiveContains(search) ||
             store.subject($0.subjectId)?.name.localizedCaseInsensitiveContains(search) == true)
        }.sorted {
            if $0.dueDay == $1.dueDay { return $0.importance > $1.importance }
            return $0.dueDay < $1.dueDay
        }
        HStack {
            Picker(language.text("Список", "Listă", "List"), selection: $filter) {
                ForEach(PlannerAssignmentFilter.allCases) { option in Text(option.title(language)).tag(option) }
            }
            .tint(LessonStyle.accent)
            Spacer()
            PlannerIconButton(icon: "plus", label: language.text("Добавить задание", "Adaugă o sarcină", "Add assignment")) {
                editor = .assignment(nil, today)
            }
        }
        PlannerTextInput(label: language.text("Поиск", "Caută", "Search"), text: $search)
        if values.isEmpty {
            PlannerEmpty(icon: "list.bullet", text: language.text("В списке нет заданий", "Lista nu conține sarcini", "No assignments in this list"))
        }
        ForEach(values) { assignment in
            PlannerAssignmentRow(store: store, language: language, assignment: assignment) {
                editor = .assignment(assignment, today)
            }
        }
    }

    private func moveDay(by amount: Int64) {
        let newValue = day + amount
        if PlannerDate.supportedDays.contains(newValue) { day = newValue }
    }
}

struct PlannerProgressScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    @State private var editor: PlannerEditorRoute?
    @State private var scale = 10

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 14) {
                HStack {
                    LessonHeading(title: language.text("Успехи", "Progres", "Progress"), subtitle: nil)
                    Spacer()
                    PlannerIconButton(icon: "plus", label: language.text("Добавить оценку", "Adaugă notă", "Add grade")) {
                        editor = .grade(nil, scale)
                    }
                }
                PlannerLoadNotice(store: store, language: language)
                if let average = store.data.weightedAverage(scale: Double(scale)) {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            Label(language.text("Средний балл", "Media", "Weighted average"), systemImage: "chart.bar.xaxis")
                                .font(.subheadline.weight(.medium))
                            Spacer()
                            Picker(language.text("Шкала", "Scară", "Scale"), selection: $scale) {
                                ForEach([5, 10, 12, 20, 100], id: \.self) { Text(" / \($0)").tag($0) }
                            }
                            .tint(LessonStyle.accent)
                        }
                        Text(average, format: .number.precision(.fractionLength(0...2)))
                            .font(.largeTitle.bold()).foregroundStyle(LessonStyle.accent)
                        ProgressView(value: average, total: Double(scale)).tint(LessonStyle.accent)
                    }
                    .plannerPanel()
                }
                if store.data.grades.isEmpty {
                    PlannerEmpty(icon: "chart.bar", text: language.text("Добавьте оценку, чтобы видеть прогресс", "Adaugă o notă pentru a vedea progresul", "Add a grade to see your progress"))
                }
                ForEach(store.data.grades.sorted(by: { ($0.day, $0.id) > ($1.day, $1.id) })) { grade in
                    Button {
                        editor = .grade(grade, scale)
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(store.subject(grade.subjectId)?.name ?? grade.label).font(.headline)
                                if let date = PlannerDate.date(for: grade.day) {
                                    let label = [grade.label, plannerDate(date, language, style: .abbreviated)]
                                        .filter { !$0.isEmpty }.joined(separator: " · ")
                                    Text(label).font(.caption).foregroundStyle(LessonStyle.muted)
                                }
                            }
                            Spacer()
                            Text("\(grade.value.formatted()) / \(grade.maximum.formatted())").font(.headline)
                                .foregroundStyle(LessonStyle.accent)
                        }
                        .plannerPanel()
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 18)
            .padding(.top, 8)
            .padding(.bottom, 100)
        }
        .sheet(item: $editor) { PlannerRecordEditor(store: store, language: language, route: $0) }
    }
}

private enum PlannerAssignmentFilter: CaseIterable, Identifiable {
    case today, scheduled, important, overdue, completed, all
    var id: Self { self }

    func title(_ language: LessonLanguage) -> String {
        switch self {
        case .today: language.text("Сегодня", "Astăzi", "Today")
        case .scheduled: language.text("Запланировано", "Planificate", "Scheduled")
        case .important: language.text("Важное", "Importante", "Important")
        case .overdue: language.text("Просрочено", "Întârziate", "Overdue")
        case .completed: language.text("Выполнено", "Finalizate", "Completed")
        case .all: language.text("Все задания", "Toate", "All assignments")
        }
    }

    func shows(_ item: PlannerHomework, today: Int64) -> Bool {
        switch self {
        case .today: !item.completed && item.dueDay == today
        case .scheduled: !item.completed && item.dueDay >= today && item.dueDay != PlannerHomework.noDeadline
        case .important: !item.completed && item.importance > 1
        case .overdue: !item.completed && item.dueDay < today
        case .completed: item.completed
        case .all: true
        }
    }
}

private struct PlannerAssignmentRow: View {
    let store: PlannerStore
    let language: LessonLanguage
    let assignment: PlannerHomework
    let onOpen: () -> Void
    @State private var status: String?

    var body: some View {
        HStack(spacing: 8) {
            Button {
                update { $0.completed.toggle() }
            } label: {
                Image(systemName: assignment.completed ? "checkmark.circle.fill" : "circle")
                    .font(.title3).foregroundStyle(LessonStyle.accent)
                    .frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(assignment.completed
                                ? language.text("Вернуть в список", "Redeschide sarcina", "Reopen assignment")
                                : language.text("Выполнено", "Finalizează sarcina", "Mark as complete"))
            VStack(alignment: .leading, spacing: 5) {
                Button(action: onOpen) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(assignment.text).font(.subheadline.weight(.semibold))
                            .strikethrough(assignment.completed)
                        Text(details).font(.caption).foregroundStyle(LessonStyle.muted)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.vertical, 6)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("lesson.planner.assignment.\(assignment.id)")
                if let page = PlannerAssignmentReference.firstPage(in: assignment.text) {
                    NavigationLink {
                        LibraryScreen(language: language, requestedPage: page)
                            .background(LessonStyle.canvas.ignoresSafeArea())
                            .toolbar(.visible, for: .navigationBar)
                    } label: {
                        Label(language.text("Страница \(page) в учебнике", "Pagina \(page) în manual", "Textbook page \(page)"),
                              systemImage: "book")
                            .font(.caption.weight(.semibold))
                            .frame(minHeight: 44)
                    }
                    .foregroundStyle(LessonStyle.accent)
                    .buttonStyle(.plain)
                }
                ForEach(assignment.steps.indices, id: \.self) { index in
                    let step = assignment.steps[index]
                    Button {
                        update {
                            guard $0.steps.indices.contains(index), $0.steps[index].text == step.text else { return }
                            $0.steps[index].done.toggle()
                        }
                    } label: {
                        Label(step.text, systemImage: step.done ? "checkmark.square.fill" : "square")
                            .font(.caption).foregroundStyle(LessonStyle.muted)
                            .frame(minHeight: 44, alignment: .leading)
                    }
                    .buttonStyle(.plain)
                }
                if let status { Text(status).font(.caption).foregroundStyle(.red) }
            }
        }
        .plannerPanel()
    }

    private var details: String {
        var fields = [store.subject(assignment.subjectId)?.name ?? ""]
        if let date = PlannerDate.date(for: assignment.dueDay) {
            fields.append(plannerDate(date, language, style: .abbreviated))
        }
        if assignment.kind == .exam { fields.append(language.text("Контрольная", "Test", "Test")) }
        return fields.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    private func update(_ action: (inout PlannerHomework) -> Void) {
        do {
            try store.edit { data in
                if let index = data.homework.firstIndex(where: { $0.id == assignment.id }) { action(&data.homework[index]) }
            }
            status = nil
        } catch {
            status = language.text("Не удалось сохранить задание", "Sarcina nu a putut fi salvată", "The assignment could not be saved")
        }
    }
}

struct PlannerLoadNotice: View {
    let store: PlannerStore
    let language: LessonLanguage

    var body: some View {
        if store.loadError != nil {
            PlannerEmpty(icon: "exclamationmark.triangle", text: language.text(
                "Данные плана не открылись. Исходный файл сохранён.",
                "Datele planului nu s-au deschis. Fișierul original a fost păstrat.",
                "Planner data could not be opened. The original file was kept."
            ))
        }
    }
}

struct PlannerEmpty: View {
    let icon: String
    let text: String
    var body: some View {
        Label(text, systemImage: icon)
            .font(.subheadline)
            .foregroundStyle(LessonStyle.muted)
            .plannerPanel()
    }
}

struct PlannerIconButton: View {
    let icon: String
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.callout.weight(.semibold))
                .frame(width: 44, height: 44)
                .foregroundStyle(LessonStyle.accent)
                .background(LessonStyle.surface, in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

extension View {
    func plannerPanel() -> some View {
        padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 18))
    }
}

func plannerSubjectColor(_ argb: Int32) -> Color {
    let raw = UInt32(bitPattern: argb)
    return Color(red: Double((raw >> 16) & 255) / 255, green: Double((raw >> 8) & 255) / 255,
                 blue: Double(raw & 255) / 255)
}

func plannerClock(_ minute: Int) -> String {
    String(format: "%02d:%02d", minute / 60, minute % 60)
}

private func plannerDate(_ date: Date, _ language: LessonLanguage, style: Date.FormatStyle.DateStyle) -> String {
    date.formatted(Date.FormatStyle(date: style, time: .omitted).locale(language.locale))
}
