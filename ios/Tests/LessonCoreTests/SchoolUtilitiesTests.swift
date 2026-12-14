import Foundation
import XCTest
@testable import LessonCore

final class SchoolUtilitiesTests: XCTestCase {
    private var calendar: Calendar {
        var value = Calendar(identifier: .gregorian)
        value.timeZone = TimeZone(secondsFromGMT: 0)!
        return value
    }

    func testRussianAndRomanianDatesUseContextYearAndRejectInvalidDate() {
        let reference = calendar.date(from: DateComponents(year: 2026, month: 12, day: 18))!
        let weekday = DiaryReading.inferDate("Понедельник 7.12", reference: reference, calendar: calendar)
        XCTAssertEqual(weekday.map { calendar.component(.year, from: $0) }, 2026)
        XCTAssertEqual(weekday.map { calendar.component(.day, from: $0) }, 7)
        let romanian = DiaryReading.inferDate("16 decembrie", reference: reference, calendar: calendar)
        XCTAssertEqual(romanian.map { calendar.component(.month, from: $0) }, 12)
        XCTAssertNil(DiaryReading.inferDate("31.02", reference: reference, calendar: calendar))
        XCTAssertTrue(DiaryReading.isCalendarMargin("Miercuri"))
    }

    func testDiaryKeepsScheduleSubjectAndSeparateHomeworkAndRedGrade() throws {
        let reference = calendar.date(from: DateComponents(year: 2026, month: 12, day: 7))!
        let romanian = PlannerSubject(id: 1, name: "Румынский язык")
        let math = PlannerSubject(id: 2, name: "Математика")
        var data = PlannerData()
        data.subjects = [romanian, math]
        data.lessons = [.init(id: 1, subjectId: romanian.id, weekday: 1, startMinute: 480, duration: 45)]
        func cell(_ text: String, _ x: Double, _ y: Double, red: Bool = false) -> DiaryOCRCell {
            .init(text: text, x: x, y: y, height: 0.03, redInk: red)
        }
        let result = DiaryReading.makeRows(from: [
            cell("Предметы", 0.05, 0.08), cell("Домашнее задание", 0.35, 0.08),
            cell("Оценка", 0.75, 0.08), cell("Подпись преподавателя", 0.91, 0.08),
            cell("Месяц — декабрь", 0.1, 0.14), cell("Понедельник 7", 0.1, 0.23),
            cell("1. Matem", 0.05, 0.31), cell("Стр. 55", 0.35, 0.31),
            cell("8", 0.75, 0.31, red: true), cell("10", 0.91, 0.31)
        ], subjects: data.subjects, timetable: PlannerTimetable(data), reference: reference, calendar: calendar)
        let row = try XCTUnwrap(result.first)
        XCTAssertEqual(result.count, 1)
        XCTAssertEqual(row.subjectID, romanian.id)
        XCTAssertEqual(row.assignment, "Стр. 55")
        XCTAssertEqual(row.gradeValue, 8)
        XCTAssertEqual(row.date.map { calendar.component(.day, from: $0) }, 7)
        XCTAssertEqual(DiaryReading.matchSubject("рум. упражнение 4", in: data.subjects)?.subject.id, romanian.id)
        XCTAssertEqual(DiaryReading.matchSubject("Matem", in: data.subjects)?.subject.id, math.id)
    }

    func testAlertRecurrenceDoesNotTreatPastOneShotAsFuture() {
        let thursday = calendar.date(from: DateComponents(year: 2026, month: 12, day: 10, hour: 9))!
        let now = calendar.date(from: DateComponents(year: 2026, month: 12, day: 11, hour: 10))!
        let once = LessonScheduledAlert(kind: .reminder, title: "Book", time: thursday, recurrence: .once)
        let weekly = LessonScheduledAlert(kind: .alarm, title: "School", time: thursday, recurrence: .weekly)
        XCTAssertNil(once.nextFire(after: now, calendar: calendar))
        XCTAssertEqual(weekly.nextFire(after: now, calendar: calendar).map { calendar.component(.day, from: $0) }, 17)
        XCTAssertEqual(weekly.notificationComponents(calendar: calendar).hour, 9)
    }

    func testStorePreservesPreviouslySavedDataWhenNewLoadIsInvalid() throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let url = directory.appending(path: "notes.json")
        let file = LessonLocalFile<[LessonPersonalNote]>(url: url)
        XCTAssertEqual(try file.load(default: []).count, 0)
        let saved = LessonPersonalNote(title: "Geometry", text: "Exercise 11")
        try file.save([saved])
        XCTAssertEqual(try file.load(default: []).first?.id, saved.id)
        try Data("broken".utf8).write(to: url)
        XCTAssertThrowsError(try file.load(default: []))
    }
}
