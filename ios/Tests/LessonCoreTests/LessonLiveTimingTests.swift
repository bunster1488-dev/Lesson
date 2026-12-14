import Foundation
import XCTest
@testable import LessonCore

final class LessonLiveTimingTests: XCTestCase {
    private func date(_ text: String) throws -> Date {
        try XCTUnwrap(ISO8601DateFormatter().date(from: text))
    }

    private func timing(_ start: Int, _ duration: Int, at now: Date,
                        zoneID: String = "Europe/Chisinau") throws -> LessonLiveTiming? {
        let zone = try XCTUnwrap(TimeZone(identifier: zoneID))
        let lesson = PlannerLesson(id: 1, subjectId: 1, weekday: 7, startMinute: start, duration: duration)
        return LessonLiveTiming(for: lesson, at: now, timeZone: zone)
    }

    func testMorningClassUsesWallTimeOnBothClockChanges() throws {
        for text in ["2026-03-29T08:00:00+03:00", "2026-10-25T08:00:00+02:00"] {
            let start = try date(text)
            let end = start.addingTimeInterval(45 * 60)
            XCTAssertNil(try timing(480, 45, at: start.addingTimeInterval(-1)))
            let live = try XCTUnwrap(timing(480, 45, at: start))
            XCTAssertEqual(live.start, start)
            XCTAssertEqual(live.end, end)
            XCTAssertEqual(try timing(480, 45, at: end.addingTimeInterval(-1)), live)
            XCTAssertNil(try timing(480, 45, at: end))
        }
    }

    func testSkippedHourDoesNotExtendTheLesson() throws {
        let now = try date("2026-03-29T03:05:00+02:00")
        let live = try XCTUnwrap(timing(90, 120, at: now, zoneID: "Europe/Berlin"))
        XCTAssertEqual(live.start, try date("2026-03-29T01:30:00+01:00"))
        XCTAssertEqual(live.end, try date("2026-03-29T03:30:00+02:00"))
        XCTAssertEqual(live.end.timeIntervalSince(live.start), 3_600)
    }

    func testRepeatedHourChoosesTheCurrentOccurrence() throws {
        for text in ["2026-10-25T02:15:00+02:00", "2026-10-25T02:15:00+01:00"] {
            let start = try date(text)
            let live = try XCTUnwrap(timing(135, 30, at: start.addingTimeInterval(60), zoneID: "Europe/Berlin"))
            XCTAssertEqual(live.start, start)
            XCTAssertEqual(live.end, start.addingTimeInterval(1_800))
        }
    }

    func testMidnightBoundaryAndInvalidSlots() throws {
        let now = try date("2026-03-29T23:59:59+03:00")
        let live = try XCTUnwrap(timing(1_395, 45, at: now))
        XCTAssertEqual(live.end, try date("2026-03-30T00:00:00+03:00"))
        XCTAssertNil(try timing(-1, 1_440, at: now))
        XCTAssertNil(try timing(1_440, 1, at: now))
        XCTAssertNil(try timing(1_439, 0, at: now))
        XCTAssertNil(try timing(1_439, Int.max, at: now))
    }
}
