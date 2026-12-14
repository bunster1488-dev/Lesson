import Foundation

public enum PlannerError: LocalizedError, Equatable, Sendable {
    case unsupportedBackup, invalidData, exceededLimit, existingDataUnavailable

    public var errorDescription: String? {
        switch self {
        case .unsupportedBackup: "This file is not a supported Lesson planner backup."
        case .invalidData: "A record has invalid values, a duplicate ID, or a missing subject."
        case .exceededLimit: "The planner or its backup exceeds the available import limits."
        case .existingDataUnavailable: "Existing planner data could not be opened. The original file was kept."
        }
    }
}

public struct PlannerData: Codable, Equatable, Sendable {
    public static let maxID: Int64 = 9_007_199_254_740_991
    public static let maxRows = 20_000
    public var subjects: [PlannerSubject] = []
    public var lessons: [PlannerLesson] = []
    public var homework: [PlannerHomework] = []
    public var grades: [PlannerGrade] = []
    public var closedDays: [Int64] = []
    public var bellOverrides: [PlannerBellOverride] = []
    public var scheduleChanges: [PlannerScheduleChange] = []
    public var className = ""

    public init() {}

    public mutating func removeSubject(_ id: Int64) {
        subjects.removeAll { $0.id == id }
        lessons.removeAll { $0.subjectId == id }
        homework.removeAll { $0.subjectId == id }
        grades.removeAll { $0.subjectId == id }
    }

    public static func newID(in ids: [Int64]) -> Int64 {
        let maximum = ids.max() ?? 0
        if maximum < maxID { return maximum + 1 }
        let occupied = Set(ids)
        // At most maxRows IDs are occupied, so the search starts with at least one free value.
        return (1...Int64(maxRows + 1)).first { !occupied.contains($0) } ?? 0
    }

    public func validated() throws -> Self {
        guard [subjects.count, lessons.count, homework.count, grades.count, closedDays.count,
               bellOverrides.count, scheduleChanges.count].allSatisfy({ $0 <= Self.maxRows }) else {
            throw PlannerError.exceededLimit
        }
        let subjectIDs = Set(subjects.map(\.id))
        let idsAreValid = [subjects.map(\.id), lessons.map(\.id), homework.map(\.id), grades.map(\.id),
                           scheduleChanges.map(\.id)].allSatisfy {
            $0.allSatisfy { (1...Self.maxID).contains($0) } && Set($0).count == $0.count
        }
        let days = PlannerDate.supportedDays
        guard idsAreValid,
              subjects.allSatisfy({ Self.present($0.name, limit: 200) }),
              lessons.allSatisfy({
                  subjectIDs.contains($0.subjectId) && (1...7).contains($0.weekday) &&
                  (0..<1_440).contains($0.startMinute) && (1...(1_440 - $0.startMinute)).contains($0.duration) &&
                  $0.room.utf16.count <= 200 && ($0.teacher.map { Self.present($0, limit: 200) } ?? true)
              }),
              homework.allSatisfy({
                  subjectIDs.contains($0.subjectId) && Self.present($0.text, limit: 20_000) &&
                  ($0.dueDay == PlannerHomework.noDeadline || days.contains($0.dueDay)) &&
                  (1...3).contains($0.importance) && $0.steps.count <= 12 &&
                  $0.steps.allSatisfy { step in
                      Self.present(step.text, limit: 240) && !step.text.contains(where: \.isNewline)
                  }
              }),
              grades.allSatisfy({
                  subjectIDs.contains($0.subjectId) && $0.value.isFinite && $0.maximum.isFinite &&
                  $0.weight.isFinite && $0.value >= 0 && $0.maximum > 0 && $0.value <= $0.maximum &&
                  $0.weight > 0 && $0.weight <= 10_000 && days.contains($0.day) && $0.label.utf16.count <= 500
              }),
              closedDays.allSatisfy(days.contains), Set(closedDays).count == closedDays.count,
              bellOverrides.allSatisfy({
                  days.contains($0.day) && (1...180).contains($0.lessonMinutes) && (0...120).contains($0.breakMinutes)
              }), Set(bellOverrides.map(\.day)).count == bellOverrides.count,
              className.utf16.count <= 30,
              scheduleChanges.allSatisfy({
                  Self.present($0.className, limit: 30) && days.contains($0.day) &&
                  (1...30).contains($0.slot) && ($0.slot...30).contains($0.throughSlot) &&
                  $0.subject.utf16.count <= 200 && $0.room.utf16.count <= 100 && $0.teacher.utf16.count <= 200 &&
                  $0.note.utf16.count <= 1_000 && $0.sourceText.utf16.count <= 12_000 && $0.createdAt >= 0
              }),
              Set(scheduleChanges.map {
                  ChangeKey(day: $0.day, slot: $0.slot,
                            group: $0.className.trimmingCharacters(in: .whitespacesAndNewlines).uppercased())
              }).count == scheduleChanges.count else {
            throw PlannerError.invalidData
        }
        return self
    }

    public func weightedAverage(for subjectId: Int64? = nil, scale: Double = 10) -> Double? {
        guard scale.isFinite, scale > 0 else { return nil }
        let selected = grades.filter { subjectId == nil || $0.subjectId == subjectId }
        let weight = selected.reduce(0) { $0 + $1.weight }
        guard weight > 0 else { return nil }
        let weighted = selected.reduce(0) { $0 + ($1.value / $1.maximum) * $1.weight }
        return weighted / weight * scale
    }

    private static func present(_ value: String, limit: Int) -> Bool {
        !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && value.utf16.count <= limit
    }

    private struct ChangeKey: Hashable {
        let day: Int64
        let slot: Int
        let group: String
    }
}

public enum PlannerBackup {
    public static let maxBytes = 10 * 1_024 * 1_024

    public static func encode(_ data: PlannerData) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .prettyPrinted]
        let bytes = try encoder.encode(NativeEnvelope(format: "lesson-ios-planner", version: 1, data: data.validated()))
        guard bytes.count <= maxBytes else { throw PlannerError.exceededLimit }
        return bytes
    }

    public static func decode(_ bytes: Data) throws -> PlannerData {
        guard bytes.count <= maxBytes else { throw PlannerError.exceededLimit }
        try checkDepth(bytes)
        let decoder = JSONDecoder()
        let header = try decoder.decode(Header.self, from: bytes)
        switch header.format {
        case "lesson-ios-planner":
            guard header.version == 1 else { throw PlannerError.unsupportedBackup }
            return try decoder.decode(NativeEnvelope.self, from: bytes).data.validated()
        case "lesson-backup":
            guard (1...8).contains(header.version) else { throw PlannerError.unsupportedBackup }
            return try decoder.decode(AndroidEnvelope.self, from: bytes).planner.validated()
        default:
            throw PlannerError.unsupportedBackup
        }
    }

    public static func read(_ url: URL, maxBytes: Int = PlannerBackup.maxBytes) throws -> Data {
        guard (1..<Int.max).contains(maxBytes) else { throw PlannerError.exceededLimit }
        let file = try FileHandle(forReadingFrom: url)
        defer { try? file.close() }
        var result = Data()
        while let chunk = try file.read(upToCount: min(65_536, maxBytes + 1 - result.count)), !chunk.isEmpty {
            result.append(chunk)
            if result.count > maxBytes { throw PlannerError.exceededLimit }
        }
        return result
    }

    static func checkDepth(_ bytes: Data) throws {
        var depth = 0
        var quoted = false
        var escaped = false
        for byte in bytes {
            if quoted {
                if escaped { escaped = false }
                else if byte == 92 { escaped = true }
                else if byte == 34 { quoted = false }
                continue
            }
            switch byte {
            case 34: quoted = true
            case 91, 123: depth += 1
            case 93, 125: depth -= 1
            default: break
            }
            guard (0...16).contains(depth) else { throw PlannerError.invalidData }
        }
        guard depth == 0 && !quoted else { throw PlannerError.invalidData }
    }

    private struct Header: Decodable {
        let format: String
        let version: Int
    }

    private struct NativeEnvelope: Codable {
        let format: String
        let version: Int
        let data: PlannerData
    }

    private struct AndroidEnvelope: Decodable {
        struct DayClosure: Decodable { let date: Int64 }
        let subjects: [PlannerSubject]
        let lessons: [PlannerLesson]
        let homework: [PlannerHomework]
        let grades: [PlannerGrade]
        let lessonDayClosures: [DayClosure]?
        let temporaryBellOverrides: [PlannerBellOverride]?
        let scheduleChanges: [PlannerScheduleChange]?

        var planner: PlannerData {
            var data = PlannerData()
            data.subjects = subjects
            data.lessons = lessons
            data.homework = homework
            data.grades = grades
            data.closedDays = lessonDayClosures?.map(\.date) ?? []
            data.bellOverrides = temporaryBellOverrides ?? []
            data.scheduleChanges = scheduleChanges ?? []
            // Android's selected class is stored in settings outside the school archive.
            let classes = Set(data.scheduleChanges.map {
                $0.className.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            })
            if classes.count == 1, let group = classes.first { data.className = group }
            return data
        }
    }
}

public struct PlannerFile: Sendable {
    public let url: URL

    public init(url: URL) {
        self.url = url
    }

    private var recoveryURL: URL {
        url.appendingPathExtension("pre-restore")
    }

    public var hasRecoverySnapshot: Bool {
        FileManager.default.fileExists(atPath: recoveryURL.path)
    }

    /// Used only for confirmed replacements, not routine planner edits.
    public func restore(_ next: PlannerData) throws {
        let replacement = try PlannerBackup.encode(next)
        let previous = try PlannerBackup.encode(load())
        try write(previous, to: recoveryURL)
        guard try PlannerBackup.read(recoveryURL) == previous else {
            throw PlannerError.existingDataUnavailable
        }
        try write(replacement, to: url)
    }

    /// Replaces the current plan with the prior one, keeping the current plan as the new recovery copy.
    public func restorePrevious() throws -> PlannerData {
        let previous = try PlannerBackup.decode(PlannerBackup.read(recoveryURL))
        try restore(previous)
        return previous
    }

    public func load() throws -> PlannerData {
        do {
            return try PlannerBackup.decode(PlannerBackup.read(url))
        } catch let error as CocoaError where error.code == .fileNoSuchFile || error.code == .fileReadNoSuchFile {
            return PlannerData()
        }
    }

    public func save(_ data: PlannerData) throws {
        try write(PlannerBackup.encode(data), to: url)
    }

    private func write(_ bytes: Data, to destination: URL) throws {
        try FileManager.default.createDirectory(at: destination.deletingLastPathComponent(), withIntermediateDirectories: true)
        try bytes.write(to: destination, options: .atomic)
    }
}
