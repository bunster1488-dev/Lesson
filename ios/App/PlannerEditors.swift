import Foundation
import LessonCore
import SwiftUI

enum PlannerEditorRoute: Identifiable {
    case lesson(PlannerLesson?, Int64)
    case assignment(PlannerHomework?, Int64)
    case grade(PlannerGrade?, Int)

    var id: String {
        switch self {
        case let .lesson(row, _): "lesson-\(row?.id ?? 0)"
        case let .assignment(row, _): "assignment-\(row?.id ?? 0)"
        case let .grade(row, _): "grade-\(row?.id ?? 0)"
        }
    }

    var isEditing: Bool {
        switch self {
        case let .lesson(value, _): value != nil
        case let .assignment(value, _): value != nil
        case let .grade(value, _): value != nil
        }
    }
}

struct PlannerRecordEditor: View {
    let store: PlannerStore
    let language: LessonLanguage
    let route: PlannerEditorRoute

    @Environment(\.dismiss) private var dismiss
    @State private var subjectId: Int64 = 0
    @State private var didPrefill = false
    @State private var weekday = 1
    @State private var date = Date.now
    @State private var startTime = Date.now
    @State private var duration = 45
    @State private var room = ""
    @State private var teacher = ""
    @State private var recurrence = PlannerRecurrence.weekly
    @State private var value = ""
    @State private var maximum = "10"
    @State private var weight = "1"
    @State private var text = ""
    @State private var steps = ""
    @State private var hasDueDate = true
    @State private var kind = PlannerHomeworkKind.homework
    @State private var importance = 1
    @State private var showSubjects = false
    @State private var confirmDelete = false
    @State private var errorText: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                LessonHeading(title: title, subtitle: nil)
                if store.data.subjects.isEmpty {
                    PlannerEmpty(icon: "books.vertical", text: language.text("Сначала добавьте предмет", "Adaugă întâi o materie", "Add a subject first"))
                } else {
                    Picker(language.text("Предмет", "Materia", "Subject"), selection: $subjectId) {
                        ForEach(store.data.subjects) { Text($0.name).tag($0.id) }
                    }
                    .plannerPanel()
                }
                Button {
                    showSubjects = true
                } label: {
                    Label(language.text("Предметы", "Materii", "Subjects"), systemImage: "books.vertical")
                }
                .tint(LessonStyle.accent)
                switch route {
                case .lesson: lessonFields
                case .assignment: assignmentFields
                case .grade: gradeFields
                }
                if let errorText { Text(errorText).font(.footnote).foregroundStyle(.red) }
                HStack {
                    Button(language.text("Отмена", "Anulează", "Cancel")) { dismiss() }
                        .tint(LessonStyle.muted)
                    Spacer()
                    Button(language.text("Сохранить", "Salvează", "Save")) { save() }
                        .accessibilityIdentifier("lesson.planner.save")
                        .buttonStyle(LessonAction(selected: true))
                        .disabled(store.subject(subjectId) == nil || store.loadError != nil)
                }
                if route.isEditing {
                    Button(role: .destructive) {
                        confirmDelete = true
                    } label: {
                        Label(language.text("Удалить запись", "Șterge înregistrarea", "Delete entry"), systemImage: "trash")
                    }
                    .disabled(store.loadError != nil)
                    .padding(.vertical, 8)
                }
            }
            .padding(20)
        }
        .presentationDragIndicator(.visible)
        .onAppear(perform: prefill)
        .sheet(isPresented: $showSubjects, onDismiss: selectExistingSubject) {
            PlannerSubjectsScreen(store: store, language: language)
        }
        .confirmationDialog(language.text("Удалить запись?", "Ștergi înregistrarea?", "Delete this entry?"), isPresented: $confirmDelete, titleVisibility: .visible) {
            Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive, action: remove)
        }
    }

    @ViewBuilder private var lessonFields: some View {
        Picker(language.text("День недели", "Ziua săptămânii", "Weekday"), selection: $weekday) {
            ForEach(1...7, id: \.self) { day in
                let date = PlannerDate.date(for: 20_457 + Int64(day)) ?? .now
                Text(date.formatted(.dateTime.weekday(.wide).locale(language.locale))).tag(day)
            }
        }
        .plannerPanel()
        DatePicker(language.text("Начало", "Început", "Starts"), selection: $startTime, displayedComponents: .hourAndMinute)
            .plannerPanel()
        Stepper(language.text("\(duration) мин", "\(duration) min", "\(duration) min"), value: $duration, in: 1...180)
            .plannerPanel()
        Picker(language.text("Повтор", "Repetare", "Repeats"), selection: $recurrence) {
            Text(language.text("Каждую неделю", "Săptămânal", "Every week")).tag(PlannerRecurrence.weekly)
            Text(language.text("Неделя A", "Săptămâna A", "Week A")).tag(PlannerRecurrence.weekA)
            Text(language.text("Неделя B", "Săptămâna B", "Week B")).tag(PlannerRecurrence.weekB)
        }
        .plannerPanel()
        PlannerTextInput(label: language.text("Кабинет", "Sală", "Room"), text: $room)
        PlannerTextInput(label: language.text("Преподаватель", "Profesor", "Teacher"), text: $teacher)
    }

    @ViewBuilder private var assignmentFields: some View {
        PlannerTextInput(label: language.text("Задание", "Sarcină", "Assignment"), text: $text, multiline: true, fieldID: "lesson.planner.assignmentText")
        Toggle(language.text("Указать срок", "Adaugă termen", "Set a due date"), isOn: $hasDueDate)
            .toggleStyle(PlannerToggleStyle())
        if hasDueDate {
            DatePicker(language.text("Срок", "Termen", "Due date"), selection: $date, displayedComponents: .date)
                .plannerPanel()
        }
        Picker(language.text("Тип", "Tip", "Type"), selection: $kind) {
            Text(language.text("Домашнее задание", "Temă", "Homework")).tag(PlannerHomeworkKind.homework)
            Text(language.text("Контрольная", "Test", "Test")).tag(PlannerHomeworkKind.exam)
        }
        .plannerPanel()
        Picker(language.text("Важность", "Prioritate", "Priority"), selection: $importance) {
            Text(language.text("Обычная", "Normală", "Normal")).tag(1)
            Text(language.text("Высокая", "Ridicată", "High")).tag(2)
            Text(language.text("Срочно", "Urgentă", "Urgent")).tag(3)
        }
        .plannerPanel()
        PlannerTextInput(label: language.text("Подзадачи, по одной на строку", "Pași, câte unul pe rând", "Steps, one per line"),
                         text: $steps, multiline: true)
    }

    @ViewBuilder private var gradeFields: some View {
        PlannerTextInput(label: language.text("Оценка", "Notă", "Grade"), text: $value, number: true)
        PlannerTextInput(label: language.text("Максимальный балл", "Nota maximă", "Maximum"), text: $maximum, number: true)
        PlannerTextInput(label: language.text("Вес", "Pondere", "Weight"), text: $weight, number: true)
        DatePicker(language.text("Дата", "Dată", "Date"), selection: $date, displayedComponents: .date)
            .plannerPanel()
        PlannerTextInput(label: language.text("Комментарий", "Comentariu", "Label"), text: $text)
    }

    private var title: String {
        switch route {
        case .lesson: language.text("Урок", "Lecție", "Class")
        case .assignment: language.text("Задание", "Sarcină", "Assignment")
        case .grade: language.text("Оценка", "Notă", "Grade")
        }
    }

    private func selectExistingSubject() {
        if store.subject(subjectId) == nil { subjectId = store.data.subjects.first?.id ?? 0 }
    }

    private func prefill() {
        guard !didPrefill else { return }
        didPrefill = true
        switch route {
        case let .lesson(row, day):
            subjectId = row?.subjectId ?? 0
            weekday = row?.weekday ?? PlannerDate.weekday(for: day)
            let start = row?.startMinute ?? 480
            startTime = Calendar.current.date(bySettingHour: start / 60, minute: start % 60, second: 0, of: .now) ?? .now
            duration = row?.duration ?? 45
            recurrence = row?.recurrence ?? .weekly
            room = row?.room ?? ""
            teacher = row?.teacher ?? ""
        case let .assignment(row, day):
            subjectId = row?.subjectId ?? 0
            date = PlannerDate.date(for: row?.dueDay ?? day) ?? .now
            hasDueDate = row?.dueDay != PlannerHomework.noDeadline
            text = row?.text ?? ""
            kind = row?.kind ?? .homework
            importance = row?.importance ?? 1
            steps = row?.steps.map(\.text).joined(separator: "\n") ?? ""
        case let .grade(row, scale):
            subjectId = row?.subjectId ?? 0
            date = row.flatMap { PlannerDate.date(for: $0.day) } ?? .now
            value = row?.value.formatted() ?? ""
            maximum = row?.maximum.formatted() ?? String(scale)
            weight = row?.weight.formatted() ?? "1"
            text = row?.label ?? ""
        }
        selectExistingSubject()
    }

    private func save() {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            switch route {
            case let .lesson(row, _):
                let clock = Calendar.current.dateComponents([.hour, .minute], from: startTime)
                let start = (clock.hour ?? 0) * 60 + (clock.minute ?? 0)
                let trimmedTeacher = teacher.trimmingCharacters(in: .whitespacesAndNewlines)
                try store.edit { data in
                    data.lessons.upsert(.init(
                        id: row?.id ?? PlannerData.newID(in: data.lessons.map(\.id)), subjectId: subjectId,
                        weekday: weekday, startMinute: start, duration: duration,
                        room: room.trimmingCharacters(in: .whitespacesAndNewlines), recurrence: recurrence,
                        teacher: trimmedTeacher.isEmpty ? nil : trimmedTeacher
                    ))
                }
            case let .assignment(row, _):
                let due = hasDueDate ? PlannerDate.epochDay(for: date) : PlannerHomework.noDeadline
                let oldSteps = row?.steps ?? []
                var seen: Set<String> = []
                let submitted = steps.split(whereSeparator: \.isNewline)
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty && seen.insert($0).inserted }
                    .map { text in oldSteps.first { $0.text == text } ?? PlannerHomeworkStep(text: text) }
                try store.edit { data in
                    data.homework.upsert(.init(
                        id: row?.id ?? PlannerData.newID(in: data.homework.map(\.id)), subjectId: subjectId,
                        text: text, dueDay: due, completed: row?.completed ?? false, kind: kind,
                        importance: importance, steps: submitted
                    ))
                }
            case let .grade(row, _):
                guard let decimal = parseDecimal(value), let maxValue = parseDecimal(maximum),
                      let gradeWeight = parseDecimal(weight) else { throw PlannerError.invalidData }
                try store.edit { data in
                    data.grades.upsert(.init(id: row?.id ?? PlannerData.newID(in: data.grades.map(\.id)),
                                             subjectId: subjectId, value: decimal, maximum: maxValue,
                                             weight: gradeWeight, day: PlannerDate.epochDay(for: date), label: text))
                }
            }
            dismiss()
        } catch {
            errorText = language.text(
                "Проверьте поля и попробуйте ещё раз.",
                "Verifică câmpurile și încearcă din nou.",
                "Check the fields and try again."
            )
        }
    }

    private func remove() {
        do {
            try store.edit { data in
                switch route {
                case let .lesson(row, _): data.lessons.removeAll { $0.id == row?.id }
                case let .assignment(row, _): data.homework.removeAll { $0.id == row?.id }
                case let .grade(row, _): data.grades.removeAll { $0.id == row?.id }
                }
            }
            dismiss()
        } catch {
            errorText = language.text("Запись не удалена", "Înregistrarea nu a fost ștearsă", "Entry could not be deleted")
        }
    }

    private func parseDecimal(_ string: String) -> Double? {
        let stripped = string.trimmingCharacters(in: .whitespacesAndNewlines)
        return (try? Double(stripped, format: .number.locale(.current))) ??
            Double(stripped.replacingOccurrences(of: ",", with: "."))
    }
}

struct PlannerTextInput: View {
    let label: String
    @Binding var text: String
    var multiline = false
    var fieldID: String? = nil
    var number = false

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(.caption.weight(.medium)).foregroundStyle(LessonStyle.muted)
            TextField(label, text: $text, axis: multiline ? .vertical : .horizontal)
                .keyboardType(number ? .decimalPad : .default)
                .textFieldStyle(.plain)
                .lineLimit(multiline ? 3...8 : 1...1)
                .tint(LessonStyle.accent)
                .accessibilityLabel(label)
                .accessibilityIdentifier(fieldID ?? label)
        }
        .plannerPanel()
    }
}

struct PlannerSubjectsScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    @Environment(\.dismiss) private var dismiss
    @State private var editing: PlannerSubject?
    @State private var name = ""
    @State private var selectedColor: Int32 = -6_360_769
    @State private var confirmDelete = false
    @State private var status: String?
    private let colors: [Int32] = [-6_360_769, -1_764_500, -13_247_131, -1_839_035, -6_688_543, -3_094_554]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                LessonHeading(title: language.text("Предметы", "Materii", "Subjects"), subtitle: nil)
                ForEach(store.data.subjects.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }) { subject in
                    Button {
                        editing = subject
                        name = subject.name
                        selectedColor = subject.color
                        status = nil
                    } label: {
                        HStack {
                            Circle().fill(plannerSubjectColor(subject.color)).frame(width: 14, height: 14).accessibilityHidden(true)
                            Text(subject.name)
                            Spacer()
                            Image(systemName: "pencil").foregroundStyle(LessonStyle.muted).accessibilityHidden(true)
                        }
                        .plannerPanel()
                    }
                    .buttonStyle(.plain)
                }
                PlannerTextInput(label: language.text("Название предмета", "Numele materiei", "Subject name"),
                                 text: $name, fieldID: "lesson.planner.subjectName")
                HStack {
                    ForEach(colors, id: \.self) { color in
                        Button {
                            selectedColor = color
                        } label: {
                            Circle().fill(plannerSubjectColor(color)).frame(width: 25, height: 25)
                                .overlay {
                                    if selectedColor == color {
                                        Image(systemName: "checkmark").font(.caption2.weight(.bold)).foregroundStyle(.black)
                                    }
                                }
                                .frame(minWidth: 38, minHeight: 44)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(language.text("Цвет \((colors.firstIndex(of: color) ?? 0) + 1)",
                                                          "Culoarea \((colors.firstIndex(of: color) ?? 0) + 1)",
                                                          "Color \((colors.firstIndex(of: color) ?? 0) + 1)"))
                        .accessibilityAddTraits(selectedColor == color ? [.isSelected] : [])
                    }
                }
                HStack {
                    Button(language.text("Готово", "Gata", "Done")) { dismiss() }
                    Spacer()
                    if editing != nil {
                        Button(language.text("Новый", "Nouă", "New")) { clear() }
                    }
                    Button(editing == nil ? language.text("Добавить", "Adaugă", "Add") : language.text("Сохранить", "Salvează", "Save")) {
                        save()
                    }
                    .buttonStyle(LessonAction(selected: true))
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || store.loadError != nil)
                }
                .tint(LessonStyle.accent)
                if editing != nil {
                    Button(language.text("Удалить предмет", "Șterge materia", "Delete subject"), role: .destructive) {
                        confirmDelete = true
                    }
                }
                if let status { Text(status).font(.caption).foregroundStyle(.red) }
            }
            .padding(20)
        }
        .confirmationDialog(
            language.text("Удалить предмет и его уроки, задания и оценки?", "Ștergi materia și lecțiile, sarcinile și notele aferente?",
                          "Delete subject and its classes, assignments, and grades?"),
            isPresented: $confirmDelete, titleVisibility: .visible
        ) {
            Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive) {
                guard let editing else { return }
                do {
                    try store.edit { $0.removeSubject(editing.id) }
                    clear()
                } catch { showError() }
            }
        }
    }

    private func save() {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !store.data.subjects.contains(where: { $0.id != editing?.id && $0.name.caseInsensitiveCompare(trimmed) == .orderedSame }) else {
            status = language.text("Такой предмет уже есть", "Materia există deja", "This subject already exists")
            return
        }
        do {
            try store.edit { data in
                data.subjects.upsert(.init(id: editing?.id ?? PlannerData.newID(in: data.subjects.map(\.id)),
                                           name: trimmed, color: selectedColor))
            }
            clear()
        } catch { showError() }
    }

    private func showError() {
        status = language.text("Изменение не сохранено", "Modificarea nu a fost salvată", "Change could not be saved")
    }

    private func clear() {
        editing = nil
        name = ""
        status = nil
    }
}

private extension Array where Element: Identifiable, Element.ID == Int64 {
    mutating func upsert(_ value: Element) {
        if let index = firstIndex(where: { $0.id == value.id }) { self[index] = value }
        else { append(value) }
    }
}

struct PlannerToggleStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        Button {
            configuration.isOn.toggle()
        } label: {
            HStack {
                configuration.label
                Spacer(minLength: 6)
                Image(systemName: configuration.isOn ? "checkmark.circle.fill" : "circle")
                    .foregroundStyle(configuration.isOn ? LessonStyle.accent : LessonStyle.muted)
                    .accessibilityHidden(true)
            }
            .frame(minHeight: 44)
            .plannerPanel()
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(configuration.isOn ? .isSelected : [])
    }
}
