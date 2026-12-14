import Foundation
import LessonCore
import SwiftUI

struct PlannerExceptionsScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    let day: Int64
    @Environment(\.dismiss) private var dismiss
    @State private var group = ""
    @State private var closed = false
    @State private var customBells = false
    @State private var duration = 45
    @State private var breakLength = 10
    @State private var kind = PlannerChangeKind.replacement
    @State private var slot = 1
    @State private var through = 1
    @State private var subject = ""
    @State private var room = ""
    @State private var teacher = ""
    @State private var note = ""
    @State private var editing: PlannerScheduleChange?
    @State private var status: String?
    @State private var needsRemoval = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                LessonHeading(title: language.text("Расписание на день", "Orarul zilei", "Daily timetable"),
                              subtitle: PlannerDate.date(for: day)?.formatted(
                                Date.FormatStyle(date: .complete, time: .omitted).locale(language.locale)
                              ))
                Toggle(language.text("День без занятий", "Zi fără lecții", "Day off"), isOn: $closed)
                    .toggleStyle(PlannerToggleStyle())
                Toggle(language.text("Временные звонки", "Sonerie temporară", "Temporary bells"), isOn: $customBells)
                    .toggleStyle(PlannerToggleStyle())
                if customBells {
                    Stepper(language.text("Урок · \(duration) мин", "Lecție · \(duration) min", "Class · \(duration) min"),
                            value: $duration, in: 1...180).plannerPanel()
                    Stepper(language.text("Перемена · \(breakLength) мин", "Pauză · \(breakLength) min", "Break · \(breakLength) min"),
                            value: $breakLength, in: 0...120).plannerPanel()
                }
                PlannerTextInput(label: language.text("Мой класс", "Clasa mea", "My class"), text: $group)
                Button(language.text("Сохранить день", "Salvează ziua", "Save day")) { saveDay() }
                    .buttonStyle(LessonAction(selected: true))
                Text(language.text("Замены", "Modificări", "Schedule changes")).font(.headline).padding(.top, 5)
                ForEach(visibleChanges) { change in
                    Button {
                        load(change)
                    } label: {
                        Label("\(change.slot) · \(title(change.kind))", systemImage: "calendar.badge.clock")
                            .plannerPanel()
                    }
                    .buttonStyle(.plain)
                }
                Picker(language.text("Изменение", "Modificare", "Change"), selection: $kind) {
                    ForEach(PlannerChangeKind.allCases) { value in Text(title(value)).tag(value) }
                }
                .plannerPanel()
                Stepper(language.text("Урок №\(slot)", "Lecția nr. \(slot)", "Class \(slot)"), value: $slot, in: 1...30)
                    .plannerPanel()
                    .onChange(of: slot) { _, value in if through < value { through = value } }
                if kind == .cancelled {
                    Stepper(language.text("По урок №\(through)", "Până la lecția nr. \(through)", "Through class \(through)"),
                            value: $through, in: slot...30).plannerPanel()
                }
                if kind == .replacement {
                    PlannerTextInput(label: language.text("Предмет", "Materia", "Subject"), text: $subject)
                }
                if kind == .replacement || kind == .room {
                    PlannerTextInput(label: language.text("Кабинет", "Sală", "Room"), text: $room)
                    PlannerTextInput(label: language.text("Преподаватель", "Profesor", "Teacher"), text: $teacher)
                }
                PlannerTextInput(label: language.text("Заметка", "Notiță", "Note"), text: $note)
                HStack {
                    Button(language.text("Готово", "Gata", "Done")) { dismiss() }
                        .buttonStyle(LessonAction())
                    Spacer()
                    Button(editing == nil ? language.text("Добавить замену", "Adaugă modificare", "Add change")
                           : language.text("Сохранить замену", "Salvează modificarea", "Save change")) {
                        saveChange()
                    }
                    .buttonStyle(LessonAction(selected: true))
                    .disabled(group.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
                              (kind == .replacement && subject.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                }
                if editing != nil {
                    Button(language.text("Удалить замену", "Șterge modificarea", "Delete change"), role: .destructive) {
                        needsRemoval = true
                    }
                }
                if let status { Text(status).font(.footnote).foregroundStyle(LessonStyle.muted) }
            }
            .padding(20)
        }
        .onAppear {
            group = store.data.className
            closed = store.data.closedDays.contains(day)
            if let bell = store.data.bellOverrides.first(where: { $0.day == day }) {
                customBells = true
                duration = bell.lessonMinutes
                breakLength = bell.breakMinutes
            }
        }
        .confirmationDialog(language.text("Удалить замену?", "Ștergi modificarea?", "Delete this change?"),
                            isPresented: $needsRemoval, titleVisibility: .visible) {
            Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive, action: removeChange)
        }
    }

    private var visibleChanges: [PlannerScheduleChange] {
        let name = group.trimmingCharacters(in: .whitespacesAndNewlines)
        return store.data.scheduleChanges.filter { $0.day == day && $0.className.caseInsensitiveCompare(name) == .orderedSame }
            .sorted { $0.slot < $1.slot }
    }

    private func title(_ value: PlannerChangeKind) -> String {
        switch value {
        case .replacement: language.text("Замена урока", "Lecție înlocuită", "Class replacement")
        case .cancelled: language.text("Отмена", "Anulare", "Cancellation")
        case .home: language.text("Домой после урока", "Acasă după lecție", "Go home after class")
        case .room: language.text("Другой кабинет", "Altă sală", "Room change")
        }
    }

    private func load(_ value: PlannerScheduleChange) {
        editing = value
        slot = value.slot
        through = value.throughSlot
        kind = value.kind
        subject = value.subject
        room = value.room
        teacher = value.teacher
        note = value.note
    }

    private func saveDay() {
        do {
            try store.edit { data in
                data.className = group.trimmingCharacters(in: .whitespacesAndNewlines)
                data.closedDays.removeAll { $0 == day }
                if closed { data.closedDays.append(day) }
                data.bellOverrides.removeAll { $0.day == day }
                if customBells { data.bellOverrides.append(.init(day: day, lessonMinutes: duration, breakMinutes: breakLength)) }
            }
            showSaved()
        } catch { showError() }
    }

    private func saveChange() {
        let name = group.trimmingCharacters(in: .whitespacesAndNewlines)
        let substitute = subject.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            try store.edit { data in
                let id = editing?.id ?? PlannerData.newID(in: data.scheduleChanges.map(\.id))
                let change = PlannerScheduleChange(id: id, day: day, className: name, slot: slot,
                    throughSlot: kind == .cancelled ? through : slot, kind: kind,
                    subject: kind == .replacement ? substitute : "", room: room, teacher: teacher, note: note,
                    sourceText: editing?.sourceText ?? "", createdAt: Int64(Date.now.timeIntervalSince1970 * 1_000))
                data.className = name
                if let existing = data.scheduleChanges.firstIndex(where: { $0.id == id }) {
                    data.scheduleChanges[existing] = change
                } else {
                    data.scheduleChanges.append(change)
                }
            }
            editing = nil
            subject = ""
            room = ""
            teacher = ""
            note = ""
            showSaved()
        } catch { showError() }
    }

    private func removeChange() {
        guard let editing else { return }
        do {
            try store.edit { $0.scheduleChanges.removeAll { $0.id == editing.id } }
            self.editing = nil
            showSaved()
        } catch { showError() }
    }

    private func showSaved() {
        status = language.text("Изменение сохранено", "Modificarea a fost salvată", "Change saved")
    }

    private func showError() {
        status = language.text("Проверьте поля и повторите", "Verifică datele și încearcă din nou", "Review the fields and retry")
    }
}
