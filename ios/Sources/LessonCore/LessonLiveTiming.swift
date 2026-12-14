import Foundation

/// The current occurrence of a timetable slot. Schedule minutes are local clock
/// readings, not elapsed minutes since midnight on a daylight-saving change.
public struct LessonLiveTiming: Equatable, Sendable {
    public let start: Date
    public let end: Date

    public init?(for lesson: PlannerLesson, at now: Date, timeZone: TimeZone = .current) {
        let first = lesson.startMinute
        guard (0..<1_440).contains(first), (1...(1_440 - first)).contains(lesson.duration) else { return nil }
        let last = first + lesson.duration
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let clock = calendar.dateComponents([.hour, .minute], from: now)
        guard let hour = clock.hour, let minute = clock.minute,
              (first..<last).contains(hour * 60 + minute) else { return nil }

        func boundary(_ value: Int, _ occurrence: Calendar.RepeatedTimePolicy) -> Date? {
            if value == 1_440 { return calendar.dateInterval(of: .day, for: now)?.end }
            return calendar.date(bySettingHour: value / 60, minute: value % 60, second: 0,
                                 of: now, matchingPolicy: .nextTime, repeatedTimePolicy: occurrence)
        }

        // Use the occurrence surrounding now when the same local hour repeats.
        let latestStart = boundary(first, .last)
        let earliestEnd = boundary(last, .first)
        guard let start = latestStart.flatMap({ $0 <= now ? $0 : nil }) ?? boundary(first, .first),
              let end = earliestEnd.flatMap({ $0 > now ? $0 : nil }) ?? boundary(last, .last),
              start <= now, now < end else { return nil }
        self.start = start
        self.end = end
    }
}
