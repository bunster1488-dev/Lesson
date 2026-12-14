import Foundation
import XCTest
@testable import LessonCore

final class StudyToolsTests: XCTestCase {
    func testLinearEquationFromCameraCharacters() throws {
        let result = try StudyMath.solve("2 × (х + 3) = 9")
        XCTAssertEqual(result.outcome, .roots([1.5]))
        XCTAssertEqual(StudyMath.format(1.5), "3/2")
        XCTAssertEqual(result.steps[1], "2x−3 = 0")
        XCTAssertEqual(result.graph?.value(at: 1.5), 0)
    }

    func testStandardOrderAndGradeMath() throws {
        XCTAssertEqual(try StudyMath.solve("-2^2 + 3 * (4,5 - 1)").outcome, .number(6.5))
        XCTAssertEqual(try StudyMath.solve("2^3^2").outcome, .number(512))
        XCTAssertEqual(try StudyMath.solve("sqrt(81)+1e-3").outcome, .number(9.001))
    }

    func testQuadraticGraphAndRoots() throws {
        let result = try StudyMath.solve("x² - 5x + 6 = 0")
        guard case .roots(let roots) = result.outcome else { return XCTFail("Expected roots") }
        XCTAssertEqual(roots.count, 2)
        XCTAssertEqual(roots[0], 2, accuracy: 1e-10)
        XCTAssertEqual(roots[1], 3, accuracy: 1e-10)
        XCTAssertEqual(result.graph?.value(at: 2), 0)
        XCTAssertEqual(try StudyMath.solve("x²+1=0").outcome, .noRealRoots)
        XCTAssertEqual(try StudyMath.solve("2x + 1 = x + x + 1").outcome, .allRealNumbers)
        XCTAssertEqual(try StudyMath.solve("y=x²+1").graph?.value(at: 3), 10)
    }

    func testMathRejectsMissingNumbersAndUnsupportedOrUndefinedOperations() {
        for (input, expected) in [
            ("2 3", StudyMath.MathError.invalidExpression),
            ("(2+3", .invalidExpression),
            ("1/(2-2)", .divisionByZero),
            ("x³=1", .unsupportedOperation),
            ("sqrt(-1)", .outsideRealNumbers)
        ] {
            XCTAssertThrowsError(try StudyMath.solve(input)) { XCTAssertEqual($0 as? StudyMath.MathError, expected) }
        }
    }

    func testFSRSFirstRatingsAndDueDatesFollowAndroid() throws {
        for (rating, interval, delay, lapses) in [
            (StudyRating.again, 1, 0, 1), (.hard, 1, 1, 0), (.good, 2, 2, 0), (.easy, 8, 8, 0)
        ] {
            var cards = StudyCards()
            let deck = try cards.saveDeck(name: "Matematică")
            let cardID = try cards.saveCard(deckID: deck, front: "2 + 2", back: "4", today: 20_800)
            let card = try XCTUnwrap(cards.dueCards(deckID: deck, on: 20_800).first)
            XCTAssertEqual(card.id, cardID)
            try cards.review(card, on: 20_800, rating: rating)
            let review = try XCTUnwrap(cards.cards.first)
            XCTAssertEqual(review.interval, interval)
            XCTAssertEqual(review.dueDay, 20_800 + delay)
            XCTAssertEqual(review.lapseCount, lapses)
            XCTAssertEqual(review.reviewCount, 1)
        }
    }

    func testSpacedReviewPersistsAndRejectsStaleReview() throws {
        var cards = StudyCards()
        let deck = try cards.saveDeck(name: "Biologie")
        let cardID = try cards.saveCard(deckID: deck, front: "Cellule", back: "Basic unit", today: 20_800)
        let card = try XCTUnwrap(cards.cards.first)
        try cards.review(card, on: 20_800, rating: .again)
        XCTAssertThrowsError(try cards.review(card, on: 20_800, rating: .again))
        try cards.saveCard(id: cardID, deckID: deck, front: "Cell", back: "Basic unit", today: 20_800)
        XCTAssertEqual(cards.dueCards(on: 20_800).count, 1)
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = LessonLocalFile<StudyCards>(url: folder.appendingPathComponent("cards.json"))
        XCTAssertEqual(try file.load(default: StudyCards()), StudyCards())
        try file.save(cards)
        let restored = try file.load(default: StudyCards())
        XCTAssertEqual(restored, cards)
        XCTAssertEqual(restored.cards.first?.reviewCount, 1)
        cards.deleteDeck(deck)
        XCTAssertTrue(cards.cards.isEmpty)
    }

    func testReviewCalendarUsesUserDayAcrossDST() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(identifier: "Europe/Chisinau"))
        let date = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 3, day: 28, hour: 22)))
        let next = try XCTUnwrap(calendar.date(byAdding: .day, value: 1, to: date))
        XCTAssertEqual(StudyCard.localDay(next, calendar: calendar) - StudyCard.localDay(date, calendar: calendar), 1)
        var buddhist = Calendar(identifier: .buddhist)
        buddhist.timeZone = calendar.timeZone
        XCTAssertEqual(StudyCard.localDay(next, calendar: buddhist), StudyCard.localDay(next, calendar: calendar))
    }

    func testBookmarksPersistWithStableSourceName() throws {
        var material = StudyMaterial(title: "Matematică", kind: .pdf)
        material.lastPage = 54
        material.toggleBookmark(54)
        material.toggleBookmark(11)
        material.toggleBookmark(54)
        let restored = try JSONDecoder().decode(StudyMaterial.self, from: JSONEncoder().encode(material))
        XCTAssertEqual(restored.lastPage, 54)
        XCTAssertEqual(restored.bookmarkedPages, [11])
        XCTAssertEqual(restored.filename, material.filename)
    }
}
