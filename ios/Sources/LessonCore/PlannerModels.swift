import Foundation

public struct PlannerSubject: Codable, Equatable, Identifiable, Sendable {
    public var id: Int64
    public var name: String
    public var color: Int32

    public init(id: Int64, name: String, color: Int32 = -6_360_769) {
        self.id = id
        self.name = name
        self.color = color
    }
}

public enum PlannerRecurrence: String, Codable, CaseIterable, Identifiable, Sendable {
    case weekly = "WEEKLY"
    case weekA = "WEEK_A"
    case weekB = "WEEK_B"

    public var id: Self { self }
}

public struct PlannerLesson: Codable, Equatable, Identifiable, Sendable {
    public var id: Int64
    public var subjectId: Int64
    public var weekday: Int
    public var startMinute: Int
    public var duration: Int
    public var room: String
    public var recurrence: PlannerRecurrence
    public var teacher: String?

    public init(id: Int64, subjectId: Int64, weekday: Int, startMinute: Int, duration: Int,
                room: String = "", recurrence: PlannerRecurrence = .weekly, teacher: String? = nil) {
        self.id = id
        self.subjectId = subjectId
        self.weekday = weekday
        self.startMinute = startMinute
        self.duration = duration
        self.room = room
        self.recurrence = recurrence
        self.teacher = teacher
    }

    private enum CodingKeys: String, CodingKey {
        case id, subjectId, weekday = "day", startMinute = "start", duration, room, recurrence, teacher
    }

    public init(from decoder: Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        id = try fields.decode(Int64.self, forKey: .id)
        subjectId = try fields.decode(Int64.self, forKey: .subjectId)
        weekday = try fields.decode(Int.self, forKey: .weekday)
        startMinute = try fields.decode(Int.self, forKey: .startMinute)
        duration = try fields.decode(Int.self, forKey: .duration)
        room = try fields.decode(String.self, forKey: .room)
        recurrence = try fields.decodeIfPresent(PlannerRecurrence.self, forKey: .recurrence) ?? .weekly
        teacher = try fields.decodeIfPresent(String.self, forKey: .teacher)
    }
}

public enum PlannerHomeworkKind: String, Codable, CaseIterable, Identifiable, Sendable {
    case homework = "HOMEWORK"
    case exam = "EXAM"

    public var id: Self { self }
}

public struct PlannerHomeworkStep: Codable, Equatable, Sendable {
    public var text: String
    public var done: Bool

    public init(text: String, done: Bool = false) {
        self.text = text
        self.done = done
    }
}

public struct PlannerHomework: Codable, Equatable, Identifiable, Sendable {
    public static let noDeadline = Int64.max
    public var id: Int64
    public var subjectId: Int64
    public var text: String
    public var dueDay: Int64
    public var completed: Bool
    public var kind: PlannerHomeworkKind
    public var importance: Int
    public var steps: [PlannerHomeworkStep]

    public init(id: Int64, subjectId: Int64, text: String, dueDay: Int64, completed: Bool = false,
                kind: PlannerHomeworkKind = .homework, importance: Int = 1, steps: [PlannerHomeworkStep] = []) {
        self.id = id
        self.subjectId = subjectId
        self.text = text
        self.dueDay = dueDay
        self.completed = completed
        self.kind = kind
        self.importance = importance
        self.steps = steps
    }

    private enum CodingKeys: String, CodingKey {
        case id, subjectId, text, dueDay = "due", completed, kind, importance, steps
    }

    public init(from decoder: Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        id = try fields.decode(Int64.self, forKey: .id)
        subjectId = try fields.decode(Int64.self, forKey: .subjectId)
        text = try fields.decode(String.self, forKey: .text)
        dueDay = try fields.decode(Int64.self, forKey: .dueDay)
        completed = try fields.decode(Bool.self, forKey: .completed)
        kind = try fields.decodeIfPresent(PlannerHomeworkKind.self, forKey: .kind) ?? .homework
        importance = try fields.decodeIfPresent(Int.self, forKey: .importance) ?? 1
        steps = try fields.decodeIfPresent([PlannerHomeworkStep].self, forKey: .steps) ?? []
    }
}

public struct PlannerGrade: Codable, Equatable, Identifiable, Sendable {
    public var id: Int64
    public var subjectId: Int64
    public var value: Double
    public var maximum: Double
    public var weight: Double
    public var day: Int64
    public var label: String

    public init(id: Int64, subjectId: Int64, value: Double, maximum: Double = 10, weight: Double = 1,
                day: Int64, label: String = "") {
        self.id = id
        self.subjectId = subjectId
        self.value = value
        self.maximum = maximum
        self.weight = weight
        self.day = day
        self.label = label
    }

    private enum CodingKeys: String, CodingKey {
        case id, subjectId, value, maximum = "max", weight, day = "date", label
    }
}

public struct PlannerBellOverride: Codable, Equatable, Sendable {
    public var day: Int64
    public var lessonMinutes: Int
    public var breakMinutes: Int

    public init(day: Int64, lessonMinutes: Int, breakMinutes: Int) {
        self.day = day
        self.lessonMinutes = lessonMinutes
        self.breakMinutes = breakMinutes
    }

    private enum CodingKeys: String, CodingKey {
        case day = "date", lessonMinutes, breakMinutes
    }
}

public enum PlannerChangeKind: String, Codable, CaseIterable, Identifiable, Sendable {
    case replacement = "REPLACEMENT"
    case cancelled = "CANCELLED"
    case home = "HOME"
    case room = "ROOM_CHANGE"

    public var id: Self { self }
}

public struct PlannerScheduleChange: Codable, Equatable, Identifiable, Sendable {
    public var id: Int64
    public var day: Int64
    public var className: String
    public var slot: Int
    public var throughSlot: Int
    public var kind: PlannerChangeKind
    public var subject: String
    public var room: String
    public var teacher: String
    public var note: String
    public var sourceText: String
    public var createdAt: Int64

    public init(id: Int64, day: Int64, className: String, slot: Int, throughSlot: Int, kind: PlannerChangeKind,
                subject: String = "", room: String = "", teacher: String = "", note: String = "",
                sourceText: String = "", createdAt: Int64 = 0) {
        self.id = id
        self.day = day
        self.className = className
        self.slot = slot
        self.throughSlot = throughSlot
        self.kind = kind
        self.subject = subject
        self.room = room
        self.teacher = teacher
        self.note = note
        self.sourceText = sourceText
        self.createdAt = createdAt
    }

    private enum CodingKeys: String, CodingKey {
        case id, day = "date", className = "class", slot = "lesson", throughSlot = "through", kind
        case subject, room, teacher, note, sourceText, createdAt
    }
}

public enum PlannerAssignmentReference {
    private static let pagePattern = try? NSRegularExpression(
        pattern: #"(?<![\p{L}\d])(?:стр(?:аниц(?:[аыуе]|ах)?)?\.?|с\.|pages?|p\.|pag\.?|pagin(?:a|ă|ile))\s*[:№]?\s*([0-9]{1,5})(?!\d)"#,
        options: [.caseInsensitive]
    )

    public static func firstPage(in text: String) -> Int? {
        let fullRange = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let result = pagePattern?.firstMatch(in: text, range: fullRange),
              let index = Range(result.range(at: 1), in: text),
              let number = Int(text[index]), number > 0 else { return nil }
        return number
    }
}
