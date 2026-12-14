import Foundation

public struct IntelligenceStudyTask: Codable, Equatable, Identifiable, Sendable {
    public let id: UUID
    public var title: String
    public var subject: String
    public var minutes: Int
    public var elapsedBeforeResume: TimeInterval
    public var startedAt: Date?
    public var finishedAt: Date?

    public init(id: UUID = UUID(), title: String, subject: String, minutes: Int = 20) {
        self.id = id
        self.title = title
        self.subject = subject
        self.minutes = min(max(minutes, 5), 180)
        self.elapsedBeforeResume = 0
    }

    public var context: IntelligenceStudyContext {
        IntelligenceStudyContext(taskID: id, subject: subject, task: title)
    }

    public func elapsed(at now: Date) -> TimeInterval {
        elapsedBeforeResume + (startedAt.map { max(now.timeIntervalSince($0), 0) } ?? 0)
    }
}

public struct IntelligenceStudyQueue: Codable, Equatable, Sendable {
    public private(set) var tasks: [IntelligenceStudyTask]

    public init(tasks: [IntelligenceStudyTask] = []) {
        self.tasks = tasks
    }

    @discardableResult
    public mutating func add(title: String, subject: String, minutes: Int = 20) -> Bool {
        let title = title.trimmingCharacters(in: .whitespacesAndNewlines)
        let subject = subject.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty, title.count <= 8_000, subject.count <= 250 else { return false }
        if tasks.contains(where: { $0.finishedAt == nil && $0.title == title && $0.subject == subject }) {
            return false
        }
        tasks.append(IntelligenceStudyTask(title: title, subject: subject, minutes: minutes))
        return true
    }

    public mutating func setMinutes(_ minutes: Int, for id: UUID) {
        guard let index = tasks.firstIndex(where: { $0.id == id && $0.finishedAt == nil }) else { return }
        tasks[index].minutes = min(max(minutes, 5), 180)
    }

    public mutating func resume(_ id: UUID, at now: Date) {
        guard let target = tasks.firstIndex(where: { $0.id == id && $0.finishedAt == nil }),
              tasks[target].startedAt == nil else { return }
        for index in tasks.indices where tasks[index].startedAt != nil {
            stop(at: index, now: now)
        }
        tasks[target].startedAt = now
    }

    public mutating func pause(_ id: UUID, at now: Date) {
        guard let index = tasks.firstIndex(where: { $0.id == id && $0.startedAt != nil }) else { return }
        stop(at: index, now: now)
    }

    public mutating func finish(_ id: UUID, at now: Date) {
        guard let index = tasks.firstIndex(where: { $0.id == id && $0.finishedAt == nil }) else { return }
        stop(at: index, now: now)
        tasks[index].finishedAt = now
    }

    public mutating func remove(_ id: UUID) {
        tasks.removeAll { $0.id == id }
    }

    private mutating func stop(at index: Int, now: Date) {
        let elapsed = tasks[index].elapsed(at: now)
        tasks[index].elapsedBeforeResume = elapsed
        tasks[index].startedAt = nil
    }
}
