import Foundation

public struct PlannerDate: Sendable {
    public static let supportedDays: ClosedRange<Int64> = -719_162...2_932_896
    private static let weekAEpochDay: Int64 = 20_458
    // Foundation's Gregorian calendar adopts a 1582 cutover, unlike java.time.LocalDate.
    // Modern school dates lie above that cutover. Epoch day comparisons use integer arithmetic.
    private static let secondsPerDay: TimeInterval = 86_400

    public static func epochDay(for date: Date, timeZone: TimeZone = .current) -> Int64 {
        let localSeconds = date.timeIntervalSince1970 + Double(timeZone.secondsFromGMT(for: date))
        return Int64(floor(localSeconds / secondsPerDay))
    }

    public static func date(for day: Int64, timeZone: TimeZone = .current) -> Date? {
        guard supportedDays.contains(day) else { return nil }
        // Resolve the local date around noon, clear of ordinary daylight-saving transitions.
        let utcNoon = Date(timeIntervalSince1970: Double(day) * secondsPerDay + secondsPerDay / 2)
        let date = utcNoon.addingTimeInterval(-Double(timeZone.secondsFromGMT(for: utcNoon)))
        return epochDay(for: date, timeZone: timeZone) == day ? date : nil
    }

    public static func weekday(for day: Int64) -> Int {
        Int(((day % 7 + 3) % 7 + 7) % 7 + 1)
    }

    public static func alternatingWeek(on day: Int64) -> PlannerRecurrence {
        let residue = ((day % 14 - weekAEpochDay % 14) % 14 + 14) % 14
        return residue < 7 ? .weekA : .weekB
    }
}

public struct PlannerScheduledLesson: Equatable, Identifiable, Sendable {
    public let lesson: PlannerLesson
    public let subject: PlannerSubject
    public let slot: Int
    public let changed: Bool
    public let note: String
    public var id: Int64 { lesson.id }
}

public enum PlannerLessonContext: Equatable, Sendable {
    case empty
    case active(PlannerScheduledLesson, elapsed: Int, remaining: Int)
    case upcoming(PlannerScheduledLesson, startsIn: Int)
    case finished
}

public struct PlannerTimetable: Sendable {
    private let schedule: [Int: [PlannerLesson]]
    private let subjects: [Int64: PlannerSubject]
    private let closures: Set<Int64>
    private let bells: [Int64: PlannerBellOverride]
    private let changesByDay: [Int64: [PlannerScheduleChange]]
    private let className: String

    public init(_ data: PlannerData) {
        var buckets: [Int: [PlannerLesson]] = [:]
        for lesson in data.lessons.sorted(by: Self.ordered) {
            if lesson.recurrence != .weekB { buckets[lesson.weekday, default: []].append(lesson) }
            if lesson.recurrence != .weekA { buckets[lesson.weekday + 7, default: []].append(lesson) }
        }
        schedule = buckets
        subjects = Dictionary(data.subjects.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        closures = Set(data.closedDays)
        bells = Dictionary(data.bellOverrides.map { ($0.day, $0) }, uniquingKeysWith: { first, _ in first })
        className = data.className.trimmingCharacters(in: .whitespacesAndNewlines)
        changesByDay = Dictionary(grouping: data.scheduleChanges, by: \.day)
    }

    public func lessons(on day: Int64) -> [PlannerScheduledLesson] {
        guard !closures.contains(day) else { return [] }
        let key = PlannerDate.weekday(for: day) + (PlannerDate.alternatingWeek(on: day) == .weekB ? 7 : 0)
        guard let entries = schedule[key], let first = entries.first else { return [] }
        let overrides = Dictionary(
            (changesByDay[day] ?? [])
                .filter { !className.isEmpty && $0.className.caseInsensitiveCompare(className) == .orderedSame }
                .map { ($0.slot, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        var skipThrough = 0
        var results: [PlannerScheduledLesson] = []
        for (index, original) in entries.enumerated() {
            let number = index + 1
            guard number > skipThrough, var subject = subjects[original.subjectId] else { continue }
            var lesson = original
            if let bell = bells[day] {
                let start = first.startMinute + index * (bell.lessonMinutes + bell.breakMinutes)
                guard start + bell.lessonMinutes <= 1_440 else { break }
                lesson.startMinute = start
                lesson.duration = bell.lessonMinutes
            }
            let change = overrides[number]
            switch change?.kind {
            case .cancelled:
                skipThrough = change?.throughSlot ?? number
                continue
            case .home:
                skipThrough = entries.count
            case .replacement, .room:
                if let change {
                    if change.kind == .replacement && !change.subject.isEmpty { subject.name = change.subject }
                    if !change.room.isEmpty { lesson.room = change.room }
                    if !change.teacher.isEmpty { lesson.teacher = change.teacher }
                }
            case nil:
                break
            }
            results.append(.init(lesson: lesson, subject: subject, slot: number, changed: change != nil,
                                 note: change?.note ?? ""))
        }
        return results
    }

    public func context(on day: Int64, minute: Int) -> PlannerLessonContext {
        let today = lessons(on: day)
        for entry in today {
            let start = entry.lesson.startMinute
            let end = start + entry.lesson.duration
            if minute < start { return .upcoming(entry, startsIn: start - minute) }
            if minute < end { return .active(entry, elapsed: minute - start, remaining: end - minute) }
        }
        return today.isEmpty ? .empty : .finished
    }

    private static func ordered(_ lhs: PlannerLesson, _ rhs: PlannerLesson) -> Bool {
        if lhs.startMinute == rhs.startMinute { return lhs.id < rhs.id }
        return lhs.startMinute < rhs.startMinute
    }
}
