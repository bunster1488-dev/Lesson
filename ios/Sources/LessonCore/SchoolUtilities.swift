import Foundation

public enum LessonAlertKind: String, Codable, CaseIterable, Sendable {
    case reminder, alarm
}

public enum LessonAlertRepeat: String, Codable, CaseIterable, Identifiable, Sendable {
    case once, daily, weekly
    public var id: Self { self }
}

public struct LessonScheduledAlert: Codable, Identifiable, Sendable {
    public let id: UUID
    public let kind: LessonAlertKind
    public let title: String
    public let time: Date
    public let recurrence: LessonAlertRepeat

    public init(id: UUID = UUID(), kind: LessonAlertKind, title: String, time: Date, recurrence: LessonAlertRepeat) {
        self.id = id
        self.kind = kind
        self.title = title
        self.time = time
        self.recurrence = recurrence
    }

    public func nextFire(after now: Date, calendar: Calendar = .current) -> Date? {
        guard recurrence != .once else { return time > now ? time : nil }
        return calendar.nextDate(after: now, matching: calendar.dateComponents(
            recurrence == .weekly ? [.weekday, .hour, .minute] : [.hour, .minute], from: time
        ), matchingPolicy: .nextTime)
    }

    public func notificationComponents(calendar: Calendar = .current) -> DateComponents {
        switch recurrence {
        case .once: calendar.dateComponents([.year, .month, .day, .hour, .minute, .second], from: time)
        case .daily: calendar.dateComponents([.hour, .minute], from: time)
        case .weekly: calendar.dateComponents([.weekday, .hour, .minute], from: time)
        }
    }
}

public struct LessonPersonalNote: Codable, Identifiable, Sendable {
    public let id: UUID
    public var title: String
    public var text: String
    public var modified: Date

    public init(id: UUID = UUID(), title: String = "", text: String = "", modified: Date = .now) {
        self.id = id
        self.title = title
        self.text = text
        self.modified = modified
    }
}

public struct LessonLocalFile<Value: Codable> {
    public let url: URL
    public init(url: URL) { self.url = url }

    public func load(default defaultValue: Value) throws -> Value {
        let data: Data
        do {
            data = try Data(contentsOf: url)
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile {
            return defaultValue
        }
        return try JSONDecoder().decode(Value.self, from: data)
    }

    public func save(_ value: Value) throws {
        let data = try JSONEncoder().encode(value)
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try data.write(to: url, options: .atomic)
    }
}
