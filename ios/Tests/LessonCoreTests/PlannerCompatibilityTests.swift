import Foundation
import XCTest
@testable import LessonCore

final class PlannerCompatibilityTests: XCTestCase {
    func testAndroidWeekCycleAndOvernightDatesUseLocalCalendarDay() throws {
        let monday: Int64 = 20_458
        XCTAssertEqual(PlannerDate.alternatingWeek(on: monday - 1), .weekB)
        XCTAssertEqual(PlannerDate.alternatingWeek(on: monday), .weekA)
        XCTAssertEqual(PlannerDate.alternatingWeek(on: monday + 7), .weekB)
        XCTAssertEqual(PlannerDate.alternatingWeek(on: monday + 14), .weekA)
        XCTAssertEqual(PlannerDate.weekday(for: monday), 1)
        XCTAssertEqual(PlannerDate.weekday(for: monday + 6), 7)

        let west = try XCTUnwrap(TimeZone(identifier: "America/Los_Angeles"))
        let east = try XCTUnwrap(TimeZone(identifier: "Europe/Chisinau"))
        let midnightUTC = Date(timeIntervalSince1970: Double(monday) * 86_400)
        XCTAssertEqual(PlannerDate.epochDay(for: midnightUTC, timeZone: west), monday - 1)
        XCTAssertEqual(PlannerDate.epochDay(for: midnightUTC, timeZone: east), monday)
        for zone in [west, east] {
            let local = try XCTUnwrap(PlannerDate.date(for: monday, timeZone: zone))
            XCTAssertEqual(PlannerDate.epochDay(for: local, timeZone: zone), monday)
        }
    }

    func testIndexedLessonsRespectClosureBellsSubstitutionsAndLessonEnd() throws {
        let monday: Int64 = 20_458
        var planner = PlannerData()
        planner.subjects = [.init(id: 1, name: "Математика")]
        planner.lessons = [
            .init(id: 3, subjectId: 1, weekday: 1, startMinute: 600, duration: 45, recurrence: .weekA),
            .init(id: 1, subjectId: 1, weekday: 1, startMinute: 480, duration: 45),
            .init(id: 2, subjectId: 1, weekday: 1, startMinute: 540, duration: 45, recurrence: .weekA)
        ]
        planner.className = "9B"
        planner.closedDays = [monday + 7]
        planner.bellOverrides = [.init(day: monday, lessonMinutes: 30, breakMinutes: 10)]
        planner.scheduleChanges = [
            .init(id: 1, day: monday, className: "9b", slot: 2, throughSlot: 2, kind: .cancelled),
            .init(id: 2, day: monday, className: "9b", slot: 3, throughSlot: 3, kind: .replacement, subject: "Fizică", room: "24"),
            .init(id: 3, day: monday, className: "9c", slot: 1, throughSlot: 3, kind: .cancelled)
        ]

        let timetable = PlannerTimetable(try planner.validated())
        XCTAssertEqual(timetable.lessons(on: monday).map(\.id), [1, 3])
        XCTAssertEqual(timetable.lessons(on: monday).map(\.lesson.startMinute), [480, 560])
        XCTAssertEqual(timetable.lessons(on: monday).last?.subject.name, "Fizică")
        XCTAssertEqual(timetable.lessons(on: monday).last?.lesson.room, "24")
        XCTAssertEqual(timetable.lessons(on: monday + 7), [])
        let first = try XCTUnwrap(timetable.lessons(on: monday).first)
        XCTAssertEqual(timetable.context(on: monday, minute: 480), .active(first, elapsed: 0, remaining: 30))
        let last = try XCTUnwrap(timetable.lessons(on: monday).last)
        XCTAssertEqual(timetable.context(on: monday, minute: 510), .upcoming(last, startsIn: 50))
        XCTAssertEqual(timetable.context(on: monday, minute: 590), .finished)
    }

    func testPlainAndroidBackupKeepsOriginalLearnedRowsAndRemainsReadWrite() throws {
        let android = Data("""
        {"format":"lesson-backup","version":1,"subjects":[{"id":42,"name":"Română","color":-549088}],
        "lessons":[{"id":5,"subjectId":42,"day":1,"start":540,"duration":45,"room":"12"}],
        "homework":[{"id":7,"subjectId":42,"text":"Pagina 55","due":9223372036854775807,"completed":false}],
        "grades":[{"id":8,"subjectId":42,"value":4,"max":5,"weight":1,"date":20458,"label":""},
        {"id":9,"subjectId":42,"value":9,"max":10,"weight":2,"date":20459,"label":"Lectură"}],
        "notes":[],"books":[]}
        """.utf8)
        var planner = try PlannerBackup.decode(android)
        XCTAssertEqual(planner.subjects.first?.name, "Română")
        XCTAssertEqual(planner.lessons.first?.recurrence, .weekly)
        XCTAssertEqual(planner.homework.first?.dueDay, PlannerHomework.noDeadline)
        XCTAssertEqual(planner.homework.first?.kind, .homework)
        XCTAssertEqual(try XCTUnwrap(planner.weightedAverage(scale: 10)), 26.0 / 3, accuracy: 0.001)
        planner.homework[0].steps = [.init(text: "Exercițiul 2")]
        XCTAssertEqual(try PlannerBackup.decode(PlannerBackup.encode(planner)), planner)
    }

    func testExplicitHomeworkPageReferencesRequireAPageLabel() {
        XCTAssertEqual(PlannerAssignmentReference.firstPage(in: "Страница 55, упражнение 2"), 55)
        XCTAssertEqual(PlannerAssignmentReference.firstPage(in: "Rezolvă pagina 12, ex. 4"), 12)
        XCTAssertEqual(PlannerAssignmentReference.firstPage(in: "see p. 47"), 47)
        XCTAssertNil(PlannerAssignmentReference.firstPage(in: "Упражнение 55"))
        XCTAssertNil(PlannerAssignmentReference.firstPage(in: "page 0"))
    }

    func testFailedValidationDoesNotReplaceExistingPlannerFile() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: dir) }
        let plannerFile = PlannerFile(url: dir.appendingPathComponent("planner.json"))
        XCTAssertEqual(try plannerFile.load(), PlannerData())

        var planner = PlannerData()
        planner.subjects = [.init(id: 10, name: "Biologie")]
        try plannerFile.save(planner)
        var invalid = planner
        invalid.homework = [.init(id: 1, subjectId: 115, text: "missing reference", dueDay: 20_458)]
        XCTAssertThrowsError(try plannerFile.save(invalid))
        XCTAssertEqual(try plannerFile.load(), planner)
        XCTAssertThrowsError(try PlannerBackup.decode(Data(String(repeating: "[", count: 17).utf8)))
        XCTAssertThrowsError(try PlannerBackup.decode(Data("""
            {"format":"lesson-backup-encrypted","version":1}
            """.utf8))) { XCTAssertEqual($0 as? PlannerError, .unsupportedBackup) }
    }
}
