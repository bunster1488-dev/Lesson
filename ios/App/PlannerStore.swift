import Foundation
import LessonCore
import Observation

@MainActor @Observable
final class PlannerStore {
    private let file: PlannerFile
    private(set) var data: PlannerData
    private(set) var loadError: String?
    private var hasRecoverySnapshot: Bool
    private(set) var timetable: PlannerTimetable

    init(url: URL? = nil) {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first ??
            URL(fileURLWithPath: NSHomeDirectory(), isDirectory: true)
                .appendingPathComponent("Library/Application Support", isDirectory: true)
        #if DEBUG && targetEnvironment(simulator)
        let testURL = LessonSmokeFixtures.directory?.appendingPathComponent("Planner.json")
        #else
        let testURL: URL? = nil
        #endif
        let location = url ?? testURL ?? appSupport
            .appendingPathComponent("Lesson", isDirectory: true)
            .appendingPathComponent("Planner.json", isDirectory: false)
        let repository = PlannerFile(url: location)
        file = repository
        hasRecoverySnapshot = repository.hasRecoverySnapshot
        do {
            let saved = try repository.load()
            data = saved
            timetable = PlannerTimetable(saved)
        } catch {
            let empty = PlannerData()
            data = empty
            timetable = PlannerTimetable(empty)
            loadError = error.localizedDescription
        }
    }

    func edit(_ change: (inout PlannerData) -> Void) throws {
        guard loadError == nil else { throw PlannerError.existingDataUnavailable }
        var next = data
        change(&next)
        try replace(next)
    }

    func replace(_ next: PlannerData) throws {
        guard loadError == nil else { throw PlannerError.existingDataUnavailable }
        let validated = try next.validated()
        try file.save(validated)
        data = validated
        timetable = PlannerTimetable(validated)
    }

    var canRestorePrevious: Bool { loadError == nil && hasRecoverySnapshot }

    func restoreBackup(_ next: PlannerData) throws {
        guard loadError == nil else { throw PlannerError.existingDataUnavailable }
        try file.restore(next)
        absorbRestore(next)
    }

    func restorePreviousBackup() throws {
        guard loadError == nil else { throw PlannerError.existingDataUnavailable }
        try absorbRestore(file.restorePrevious())
    }

    private func absorbRestore(_ next: PlannerData) {
        data = next
        timetable = PlannerTimetable(next)
        hasRecoverySnapshot = file.hasRecoverySnapshot
    }

    func subject(_ id: Int64) -> PlannerSubject? {
        data.subjects.first { $0.id == id }
    }

    func lessonContext(on date: Date = .now) -> PlannerLessonContext {
        let time = Calendar.current.dateComponents([.hour, .minute], from: date)
        return timetable.context(on: PlannerDate.epochDay(for: date), minute: (time.hour ?? 0) * 60 + (time.minute ?? 0))
    }

    var studyAssignments: [(title: String, subject: String)] {
        let subjects = Dictionary(uniqueKeysWithValues: data.subjects.map { ($0.id, $0.name) })
        return data.homework.filter { !$0.completed }.sorted {
            if $0.dueDay == $1.dueDay { return $0.id < $1.id }
            return $0.dueDay < $1.dueDay
        }.compactMap { value in
            subjects[value.subjectId].map { (title: value.text, subject: $0) }
        }
    }

    func importDiary(assignments: [(subjectId: Int64, text: String, dueDay: Int64)],
                     grades: [(subjectId: Int64, value: Double, maximum: Double, day: Int64)]) throws {
        try edit { data in
            for row in assignments {
                let text = row.text.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !data.homework.contains(where: {
                    $0.subjectId == row.subjectId && $0.dueDay == row.dueDay &&
                    $0.text.caseInsensitiveCompare(text) == .orderedSame
                }) else { continue }
                data.homework.append(.init(id: PlannerData.newID(in: data.homework.map(\.id)), subjectId: row.subjectId,
                                           text: text, dueDay: row.dueDay))
            }
            for row in grades {
                guard !data.grades.contains(where: {
                    $0.subjectId == row.subjectId && $0.day == row.day &&
                    $0.value == row.value && $0.maximum == row.maximum
                }) else { continue }
                data.grades.append(.init(id: PlannerData.newID(in: data.grades.map(\.id)), subjectId: row.subjectId,
                                         value: row.value, maximum: row.maximum, day: row.day))
            }
        }
    }
}
