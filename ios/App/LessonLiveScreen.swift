import ActivityKit
import LessonCore
import SwiftUI

struct LessonLiveScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    @State private var current: Activity<LessonLiveAttributes>?
    @State private var error: String?

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { timeline in
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    LessonHeading(title: "Lesson Live", subtitle: language.text(
                        "Текущий урок и оставшееся время на экране блокировки.",
                        "Lecția curentă și timpul rămas pe ecranul blocat.",
                        "Show the current lesson and time left on the Lock Screen."))
                    if !ActivityAuthorizationInfo().areActivitiesEnabled {
                        Text(language.text("Включите «Эфиры» для Lesson в настройках iOS.",
                            "Activează Activitățile live pentru Lesson în Configurări.",
                            "Enable Live Activities for Lesson in Settings."))
                            .foregroundStyle(LessonStyle.muted)
                    } else if let current, current.content.state.end > timeline.date {
                        row(subject: current.attributes.subject, room: current.content.state.room)
                    } else if case let .active(lesson, _, _) = store.lessonContext(on: timeline.date) {
                        row(subject: lesson.subject.name, room: lesson.lesson.room)
                        Button(language.text("Показать урок", "Afișează lecția", "Show lesson")) {
                            Task { await start(lesson, at: timeline.date) }
                        }
                        .buttonStyle(LessonAction(selected: true))
                    } else {
                        Text(language.text("Сейчас нет активного урока.", "Nicio lecție activă acum.", "No lesson in progress."))
                            .foregroundStyle(LessonStyle.muted)
                    }
                    if current != nil {
                        Button(language.text("Завершить показ", "Oprește afișarea", "End Live Activity")) {
                            Task { await stop() }
                        }
                        .buttonStyle(LessonAction())
                    }
                    if let error { Text(error).foregroundStyle(.red) }
                }
                .padding(20)
            }
        }
        .task { current = Activity<LessonLiveAttributes>.activities.first }
    }

    private func row(subject: String, room: String) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(subject).font(LessonStyle.title(24))
            if !room.isEmpty { Text(room).foregroundStyle(LessonStyle.muted) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .modifier(LessonField())
    }

    private func start(_ lesson: PlannerScheduledLesson, at now: Date) async {
        let calendar = Calendar.current
        let day = calendar.startOfDay(for: now)
        guard let start = calendar.date(byAdding: .minute, value: lesson.lesson.startMinute, to: day),
              let end = calendar.date(byAdding: .minute, value: lesson.lesson.duration, to: start),
              end > Date.now else { return }
        await stop()
        do {
            let content = ActivityContent(state: LessonLiveAttributes.ContentState(
                start: start, end: end, room: lesson.lesson.room), staleDate: end)
            current = try Activity.request(attributes: LessonLiveAttributes(subject: lesson.subject.name),
                                           content: content, pushType: nil)
        } catch { self.error = error.localizedDescription }
    }

    private func stop() async {
        error = nil
        for activity in Activity<LessonLiveAttributes>.activities {
            await activity.end(nil, dismissalPolicy: .immediate)
        }
        current = nil
    }
}
