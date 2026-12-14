import XCTest
@testable import LessonCore

final class TextbookPageTests: XCTestCase {
    private func resolve(_ input: String, labels: [String?]) -> Int? {
        TextbookPage.index(for: input, pageCount: labels.count) { labels[$0] }
    }

    func testHomeworkOpensPrintedPageAfterCoverAndPreface() throws {
        let labels = [nil, "i", "001", " 002\n", "003"]
        for assignment in ["стр. 2, упр. 8", "pagina 2, ex. 8", "page 2, exercise 8"] {
            let number = try XCTUnwrap(PlannerAssignmentReference.firstPage(in: assignment))
            let index = try XCTUnwrap(resolve(String(number), labels: labels))
            XCTAssertEqual(index, 3)
            XCTAssertEqual(TextbookPage.reference(at: index, label: labels[index]), "002 (PDF 4)")
        }
    }

    func testNoLabelFallsBackToPhysicalPageWithoutInventingAnOutOfRangePage() {
        XCTAssertEqual(resolve(" 2 ", labels: [nil, nil]), 1)
        XCTAssertEqual(TextbookPage.reference(at: 1, label: nil), "2")
        XCTAssertEqual(TextbookPage.reference(at: 1, label: "2"), "2")
        XCTAssertNil(resolve("1", labels: []))
        for input in ["", " ", "0", "-1", "3", "2.5"] {
            XCTAssertNil(resolve(input, labels: [nil, nil]))
        }
    }

    func testLabelCanExceedFileLengthAndRepeatedLabelsHaveDistinctCitations() {
        let labels = ["54", "55", "54"]
        XCTAssertEqual(resolve("55", labels: labels), 1)
        XCTAssertEqual(resolve("54", labels: labels), 0)
        XCTAssertEqual(TextbookPage.reference(at: 0, label: labels[0]), "54 (PDF 1)")
        XCTAssertEqual(TextbookPage.reference(at: 2, label: labels[2]), "54 (PDF 3)")
        XCTAssertEqual(resolve("ii", labels: ["i", "ii"]), 1)
    }

    func testUnreadableMetadataCannotReplaceThePhysicalPageInACitation() {
        for label in [" \t ", "A\nB", String(repeating: "X", count: 100)] {
            XCTAssertEqual(TextbookPage.reference(at: 7, label: label), "8")
        }
    }
}
