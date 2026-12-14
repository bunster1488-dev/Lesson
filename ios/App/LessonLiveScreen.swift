import ActivityKit
import LessonCore
import SwiftUI

struct LessonLiveScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    @Environment(\.scenePhase) private var scenePhase
    @State private var showing: LiveLesson?
    @State private var changing = false
    @State private var error: String?

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { timeline in
            let lesson = liveLesson(at: timeline.date)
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
                    } else if let lesson {
                        row(subject: lesson.subject, room: lesson.state.room)
                        if showing == lesson {
                            Button(language.text("Завершить показ", "Oprește afișarea", "End Live Activity")) {
                                Task { await apply(.stop) }
                            }
                            .buttonStyle(LessonAction())
                        } else {
                            Button(language.text("Показать урок", "Afișează lecția", "Show lesson")) {
                                Task { await apply(.show(lesson)) }
                            }
                            .buttonStyle(LessonAction(selected: true))
                        }
                    } else {
                        Text(language.text("Сейчас нет активного урока.", "Nicio lecție activă acum.", "No lesson in progress."))
                            .foregroundStyle(LessonStyle.muted)
                    }
                    if let error { Text(error).foregroundStyle(.red) }
                }
                .padding(20)
            }
            .disabled(changing)
            .task(id: Refresh(tick: Int(timeline.date.timeIntervalSinceReferenceDate / 30),
                              phase: scenePhase, lesson: lesson)) {
                await apply(.refresh)
            }
        }
    }

    private func row(subject: String, room: String) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(subject).font(LessonStyle.title(24))
            if !room.isEmpty { Text(room).foregroundStyle(LessonStyle.muted) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .modifier(LessonField())
    }

    private struct LiveLesson: Equatable {
        let subject: String
        let state: LessonLiveAttributes.ContentState
    }

    private struct Refresh: Equatable {
        let tick: Int
        let phase: ScenePhase
        let lesson: LiveLesson?
    }

    private enum Action { case refresh, stop, show(LiveLesson) }

    private func liveLesson(at date: Date) -> LiveLesson? {
        guard case let .active(entry, _, _) = store.lessonContext(on: date),
              let timing = LessonLiveTiming(for: entry.lesson, at: date) else { return nil }
        return LiveLesson(subject: entry.subject.name,
                          state: .init(start: timing.start, end: timing.end, room: entry.lesson.room))
    }

    @MainActor private func apply(_ action: Action) async {
        guard scenePhase == .active, !changing else { return }
        changing = true
        defer { changing = false }

        var expected = liveLesson(at: .now)
        switch action {
        case .stop: expected = nil; error = nil
        case .show: error = nil
        case .refresh: break
        }
        var matched: LiveLesson?
        for activity in Activity<LessonLiveAttributes>.activities {
            if matched == nil, let expected, activity.activityState == .active,
               activity.attributes.subject == expected.subject, activity.content.state == expected.state {
                matched = expected
            } else {
                await activity.end(nil, dismissalPolicy: .immediate)
            }
        }
        showing = matched

        // A tap near the bell must never start the next lesson on the user's behalf.
        guard case let .show(lesson) = action, matched == nil, scenePhase == .active,
              liveLesson(at: .now) == lesson else { return }
        do {
            let content = ActivityContent(state: lesson.state, staleDate: lesson.state.end)
            _ = try Activity.request(attributes: LessonLiveAttributes(subject: lesson.subject),
                                     content: content, pushType: nil)
            showing = lesson
        } catch { self.error = error.localizedDescription }
    }
}
