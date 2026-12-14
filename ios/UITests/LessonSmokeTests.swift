import XCTest

final class LessonSmokeTests: XCTestCase {
    @MainActor
    func testDockAndToolNavigation() {
        let app = XCUIApplication()
        app.launchArguments = ["-lesson.language", "english"]
        app.launch()

        let plan = app.buttons["lesson.tab.plan"]
        XCTAssertTrue(plan.waitForExistence(timeout: 10))
        plan.tap()
        XCTAssertTrue(app.buttons["lesson.tab.progress"].exists)
        app.buttons["lesson.tab.progress"].tap()

        app.buttons["lesson.sections"].tap()
        let library = app.buttons["lesson.tool.library"]
        XCTAssertTrue(library.waitForExistence(timeout: 5))
        library.tap()
        XCTAssertTrue(app.staticTexts["Library"].waitForExistence(timeout: 5))
        let back = app.navigationBars.buttons.element(boundBy: 0)
        XCTAssertTrue(back.waitForExistence(timeout: 3))
        back.tap()
        XCTAssertTrue(plan.waitForExistence(timeout: 5))
    }

    @MainActor
    func testChatAndDiaryAreAvailableWithoutAnAccount() {
        let app = XCUIApplication()
        app.launchArguments = ["-lesson.language", "english"]
        app.launch()
        app.buttons["lesson.sections"].tap()
        XCTAssertTrue(app.buttons["lesson.tool.chat"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["lesson.tool.diary"].exists)
        app.buttons["lesson.tool.diary"].tap()
        XCTAssertTrue(app.staticTexts["Diary scanner"].waitForExistence(timeout: 5))
    }
}
