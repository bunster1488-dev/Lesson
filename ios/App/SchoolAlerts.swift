import LessonCore
import SwiftUI
import UserNotifications
#if canImport(AlarmKit)
import AlarmKit
#endif

struct LessonAlertsScreen: View {
    let kind: LessonAlertKind
    let language: LessonLanguage
    @State private var items: [LessonScheduledAlert] = []
    @State private var loadError: String?
    @State private var error: String?
    @State private var title = ""
    @State private var time = Date.now.addingTimeInterval(3600)
    @State private var recurrence = LessonAlertRepeat.once
    @State private var saving = false
    @State private var editing: LessonScheduledAlert?
    @State private var removal: LessonScheduledAlert?

    private var file: LessonLocalFile<[LessonScheduledAlert]> {
        .init(url: URL.applicationSupportDirectory.appending(path: "Lesson/Alerts.json"))
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                LessonHeading(
                    title: kind == .alarm ? "AlarmLess" : language.text("Напоминания", "Mementouri", "Reminders"),
                    subtitle: subtitle
                )
                TextField(language.text("Название", "Denumire", "Name"), text: $title).modifier(LessonField())
                DatePicker(language.text("Время", "Oră", "Time"), selection: $time,
                           displayedComponents: recurrence == .daily ? .hourAndMinute : [.date, .hourAndMinute])
                    .modifier(LessonField())
                HStack {
                    ForEach(LessonAlertRepeat.allCases) { option in
                        Button { recurrence = option } label: {
                            Text(repeatTitle(option)).multilineTextAlignment(.center)
                        }
                        .buttonStyle(LessonAction(selected: recurrence == option))
                    }
                }
                HStack {
                    Button(editing == nil ? language.text("Добавить", "Adaugă", "Add") :
                               language.text("Сохранить", "Salvează", "Save")) {
                        let candidate = LessonScheduledAlert(
                            kind: kind, title: title.trimmingCharacters(in: .whitespacesAndNewlines),
                            time: time, recurrence: recurrence
                        )
                        Task { await update(candidate) }
                    }
                    .buttonStyle(LessonAction(selected: true))
                    .disabled(saving || loadError != nil || title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    if editing != nil {
                        Button(language.text("Отмена", "Renunță", "Cancel"), action: clearDraft).buttonStyle(LessonAction())
                    }
                }
                if let message = error ?? loadError { Text(message).foregroundStyle(.red) }
                ForEach(items.filter { $0.kind == kind }) { item in
                    HStack {
                        Button {
                            editing = item
                            title = item.title
                            time = item.time
                            recurrence = item.recurrence
                            error = nil
                        } label: {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(item.title).font(LessonStyle.title(18))
                                if let next = item.nextFire(after: .now) {
                                    Text(next, format: .dateTime.weekday().day().month().hour().minute())
                                        .font(LessonStyle.mono(14)).foregroundStyle(LessonStyle.muted)
                                } else {
                                    Text(language.text("Уже сработало", "A expirat", "Already fired"))
                                        .foregroundStyle(LessonStyle.muted)
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .buttonStyle(LessonAction())
                        Button(role: .destructive) { removal = item } label: { Image(systemName: "trash") }
                            .buttonStyle(LessonAction())
                            .accessibilityLabel(language.text("Удалить", "Șterge", "Delete"))
                    }
                    .disabled(saving)
                }
            }
            .padding(20)
        }
        .task {
            do { items = try file.load(default: []) }
            catch { loadError = error.localizedDescription }
        }
        .confirmationDialog(language.text("Удалить событие?", "Ștergi evenimentul?", "Delete event?"),
                            isPresented: Binding(get: { removal != nil }, set: { if !$0 { removal = nil } }),
                            presenting: removal) { item in
            Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive) {
                do {
                    let next = items.filter { $0.id != item.id }
                    try file.save(next)
                    items = next
                    cancel(item)
                    if editing?.id == item.id { clearDraft() }
                } catch { self.error = error.localizedDescription }
            }
        }
    }

    private var subtitle: String {
        if kind == .reminder {
            return language.text("Уведомления для заданий и событий.", "Notificări pentru teme și evenimente.", "Notifications for assignments and events.")
        }
        if usesSystemAlarm {
            return language.text("Системные будильники iOS.", "Alarme de sistem iOS.", "iOS system alarms.")
        }
        return language.text("На этой версии iOS сигналы приходят как уведомления.",
                             "Pe această versiune iOS, alertele sunt notificări.", "On this iOS version, alarms arrive as notifications.")
    }

    private var usesSystemAlarm: Bool {
        #if canImport(AlarmKit)
        if #available(iOS 26, *) { return kind == .alarm }
        #endif
        return false
    }

    private func repeatTitle(_ option: LessonAlertRepeat) -> String {
        switch option {
        case .once: language.text("Один раз", "O dată", "Once")
        case .daily: language.text("Ежедневно", "Zilnic", "Daily")
        case .weekly: language.text("Еженедельно", "Săptămânal", "Weekly")
        }
    }

    private func update(_ candidate: LessonScheduledAlert) async {
        guard !saving else { return }
        guard candidate.nextFire(after: .now) != nil else {
            error = language.text("Выберите время в будущем.", "Alege o oră viitoare.", "Choose a future time.")
            return
        }
        saving = true
        defer { saving = false }
        let previous = editing
        do {
            try await schedule(candidate)
            let next = items.filter { $0.id != previous?.id } + [candidate]
            do { try file.save(next) }
            catch {
                cancel(candidate)
                throw error
            }
            items = next
            if let previous { cancel(previous) }
            clearDraft()
        } catch { self.error = error.localizedDescription }
    }

    private func clearDraft() {
        title = ""
        time = .now.addingTimeInterval(3600)
        recurrence = .once
        editing = nil
        error = nil
    }

    private func schedule(_ item: LessonScheduledAlert) async throws {
        #if canImport(AlarmKit)
        if #available(iOS 26, *), item.kind == .alarm {
            try await scheduleSystemAlarm(item)
            return
        }
        #endif
        let center = UNUserNotificationCenter.current()
        guard try await center.requestAuthorization(options: [.alert, .sound]) else {
            throw AlertPermissionError(message: language.text("Разрешите уведомления Lesson в настройках iOS.",
                "Permite notificările Lesson în Configurări.", "Allow Lesson notifications in Settings."))
        }
        let content = UNMutableNotificationContent()
        content.title = item.title
        content.sound = .default
        let trigger = UNCalendarNotificationTrigger(dateMatching: item.notificationComponents(), repeats: item.recurrence != .once)
        try await center.add(UNNotificationRequest(identifier: item.id.uuidString, content: content, trigger: trigger))
    }

    private func cancel(_ item: LessonScheduledAlert) {
        #if canImport(AlarmKit)
        if #available(iOS 26, *), item.kind == .alarm {
            try? AlarmManager.shared.cancel(id: item.id)
        }
        #endif
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [item.id.uuidString])
    }
}

private struct AlertPermissionError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}

#if canImport(AlarmKit)
@available(iOS 26, *)
private struct LessonAlarmDetails: AlarmMetadata {}

@available(iOS 26, *)
private extension LessonAlertsScreen {
    func scheduleSystemAlarm(_ item: LessonScheduledAlert) async throws {
        guard try await AlarmManager.shared.requestAuthorization() == .authorized else {
            throw AlertPermissionError(message: language.text("Разрешите будильники Lesson в настройках iOS.",
                "Permite alarmele Lesson în Configurări.", "Allow Lesson alarms in Settings."))
        }
        let components = Calendar.current.dateComponents([.hour, .minute, .weekday], from: item.time)
        let weekdays: [Locale.Weekday] = [.sunday, .monday, .tuesday, .wednesday, .thursday, .friday, .saturday]
        let day = weekdays[(components.weekday ?? 1) - 1]
        let time = Alarm.Schedule.Relative.Time(hour: components.hour ?? 0, minute: components.minute ?? 0)
        let schedule: Alarm.Schedule
        switch item.recurrence {
        case .once: schedule = .fixed(item.time)
        case .daily: schedule = .relative(.init(time: time, repeats: .weekly(weekdays)))
        case .weekly: schedule = .relative(.init(time: time, repeats: .weekly([day])))
        }
        let stop = AlarmButton(text: LocalizedStringResource(stringLiteral: language.text("Стоп", "Oprește", "Stop")),
                               textColor: .white, systemImageName: "stop.circle")
        let alert = AlarmPresentation.Alert(title: LocalizedStringResource(stringLiteral: item.title), stopButton: stop)
        let attributes = AlarmAttributes(presentation: AlarmPresentation(alert: alert), metadata: LessonAlarmDetails(),
                                         tintColor: .orange)
        _ = try await AlarmManager.shared.schedule(id: item.id, configuration: .alarm(schedule: schedule, attributes: attributes))
    }
}
#endif
