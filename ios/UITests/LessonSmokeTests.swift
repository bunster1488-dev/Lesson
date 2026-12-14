import XCTest

final class LessonSmokeTests: XCTestCase {
    @MainActor
    func testDockAndToolNavigation() throws {
        let app = try launch()
        tap(app.buttons["lesson.tab.plan"])
        XCTAssertTrue(app.buttons["Add class"].waitForExistence(timeout: 5))
        tap(app.buttons["lesson.tab.progress"])
        XCTAssertTrue(app.buttons["Add grade"].waitForExistence(timeout: 5))

        tap(app.buttons["lesson.sections"])
        tap(app.buttons["lesson.tool.library"])
        XCTAssertTrue(app.buttons["Add PDF or text"].waitForExistence(timeout: 5))
        tap(app.navigationBars.buttons.firstMatch)
        XCTAssertTrue(app.buttons["Add grade"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["lesson.tab.progress"].isSelected)
    }

    @MainActor
    func testChatAndDiaryAreAvailableWithoutAnAccount() throws {
        let app = try launch()
        tap(app.buttons["lesson.sections"])
        tap(app.buttons["lesson.tool.chat"])
        tap(button(containing: "New chat", in: app))
        assertEmptyComposer(in: app)
        tap(app.buttons["Back to chats"])
        tap(app.navigationBars.buttons.firstMatch)

        tap(app.buttons["lesson.sections"])
        tap(app.buttons["lesson.tool.diary"])
        XCTAssertTrue(app.staticTexts["Diary scanner"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Import selection"].exists)
    }

    @MainActor
    func testCreateAndReopenSubjectAndAssignmentAfterRelaunch() throws {
        let app = try launch()
        tap(app.buttons["Add assignment"])
        tap(app.buttons["Subjects"])
        var subject: XCUIElement { app.descendants(matching: .any)["lesson.planner.subjectName"] }
        var subjects: XCUIElement {
            app.scrollViews.containing(.any, identifier: "lesson.planner.subjectName").firstMatch
        }
        tap(subject)
        subject.typeText("Geometry")
        tap(subjects.buttons["Add"], scrolling: subjects)
        XCTAssertTrue(subjects.buttons["Geometry"].waitForExistence(timeout: 5))
        tap(subjects.buttons["Done"], scrolling: subjects)

        var assignment: XCUIElement { app.descendants(matching: .any)["lesson.planner.assignmentText"] }
        let editor = app.scrollViews.containing(.any, identifier: "lesson.planner.assignmentText").firstMatch
        tap(assignment)
        assignment.typeText("Draw a triangle")
        tap(app.buttons["lesson.planner.save"], scrolling: editor)
        var row: XCUIElement { app.buttons["lesson.planner.assignment.1"] }
        XCTAssertTrue(row.waitForExistence(timeout: 5))

        relaunch(app)
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        XCTAssertTrue(row.label.contains("Geometry"))
        XCTAssertTrue(row.label.contains("Draw a triangle"))
        tap(row)
        XCTAssertTrue(assignment.waitForExistence(timeout: 5))
        XCTAssertEqual(assignment.value as? String, "Draw a triangle")
        capture(app, "Assignment reopened from local storage")
        tap(app.buttons["Subjects"])
        tap(subjects.buttons["Geometry"])
        XCTAssertEqual(subject.value as? String, "Geometry")
    }

    @MainActor
    func testAbandoningInjectedAndroidBackupBeforeConfirmationDoesNotRestore() throws {
        let app = try launch(fixture: "android-pdf")
        presentRestoreConfirmation(in: app)
        // Leave the destructive confirmation unanswered, including on iPad popovers.
        relaunch(app)
        XCTAssertTrue(app.staticTexts["You are caught up for today"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["lesson.planner.assignment.42"].exists)
    }

    @MainActor
    func testInjectedAndroidBackupToAssignmentPDFPageAndChat() throws {
        let app = try launch(fixture: "android-pdf")
        presentRestoreConfirmation(in: app)
        tap(app.buttons["Restore"])
        let status = app.staticTexts["lesson.transfer.restored"]
        XCTAssertTrue(status.waitForExistence(timeout: 5))
        XCTAssertEqual(status.label, "Planner restored")

        relaunch(app)
        let row = app.buttons["lesson.planner.assignment.42"]
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        XCTAssertTrue(row.label.contains("Fixture Maths"))
        XCTAssertTrue(row.label.contains("Page 2"))
        tap(app.buttons["lesson.tab.progress"])
        XCTAssertTrue(app.buttons["Add grade"].waitForExistence(timeout: 5))
        let grade = button(containing: "Fixture Maths", in: app)
        XCTAssertTrue(grade.waitForExistence(timeout: 5))
        XCTAssertTrue(grade.label.contains("9 / 10"))
        tap(app.buttons["lesson.tab.today"])
        tap(app.descendants(matching: .any).matching(identifier: "Textbook page 2").firstMatch)
        XCTAssertTrue(app.staticTexts["Choose a textbook to open page 2."].waitForExistence(timeout: 5))
        tap(button(containing: "Lesson Fixture", in: app))
        // PDFKit may first report the stored page while applying the assignment link.
        let page = app.staticTexts.matching(NSPredicate(
            format: "identifier == %@ AND label == %@", "study.library.page", "Page 2 of 2"
        )).firstMatch
        XCTAssertTrue(page.waitForExistence(timeout: 10))
        capture(app, "Page selected by the imported assignment")

        tap(app.buttons["Ask AI about this page"])
        tap(app.buttons["Page text"])
        XCTAssertTrue(app.staticTexts["Lesson Fixture · p. 2"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["Lesson page two marker"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Remove photo"].exists)
        assertEmptyComposer(in: app)
        capture(app, "Page text in chat before sending")
    }

    @MainActor
    private func launch(fixture: String? = nil) throws -> XCUIApplication {
        #if DEBUG && targetEnvironment(simulator)
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-lesson.language", "english"]
        app.launchEnvironment["LESSON_UI_TEST_ID"] = UUID().uuidString
        app.launchEnvironment["LESSON_UI_TEST_FIXTURE"] = fixture
        app.launch()
        XCTAssertTrue(app.buttons["Add assignment"].waitForExistence(timeout: 15))
        return app
        #else
        throw XCTSkip("Isolated Lesson stores are only available on a Debug simulator.")
        #endif
    }

    @MainActor
    private func relaunch(_ app: XCUIApplication) {
        app.terminate()
        // Keep the same isolated directory; never regenerate input on relaunch.
        app.launchEnvironment.removeValue(forKey: "LESSON_UI_TEST_FIXTURE")
        app.launch()
        XCTAssertTrue(app.buttons["Add assignment"].waitForExistence(timeout: 15))
    }

    @MainActor
    private func presentRestoreConfirmation(in app: XCUIApplication) {
        // Only the Files picker is bypassed. The app reads and previews a real JSON
        // file; the two-page PDF is a separate, already catalogued local textbook.
        tap(app.buttons["lesson.sections"])
        let menu = app.scrollViews.containing(.button, identifier: "lesson.tool.library").firstMatch
        tap(app.buttons["lesson.tool.transfers"], scrolling: menu)
        tap(app.buttons["lesson.transfer.open"])
        XCTAssertTrue(app.staticTexts["Backup preview"].waitForExistence(timeout: 10))
        for count in ["Subjects: 1", "Classes: 1", "Assignments: 1", "Grades: 1"] {
            XCTAssertTrue(app.staticTexts[count].waitForExistence(timeout: 5), count)
        }
        capture(app, "Android planner preview before confirmation")
        let form = app.scrollViews.containing(.button, identifier: "lesson.transfer.open").firstMatch
        tap(app.buttons["lesson.transfer.restore"], scrolling: form)
        XCTAssertTrue(app.buttons["Restore"].waitForExistence(timeout: 5))
    }

    @MainActor
    private func assertEmptyComposer(in app: XCUIApplication) {
        let send = app.buttons["Send"]
        XCTAssertTrue(send.waitForExistence(timeout: 5))
        XCTAssertFalse(send.isEnabled)
    }

    @MainActor
    private func button(containing text: String, in app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    @MainActor
    private func tap(_ element: XCUIElement, scrolling pane: XCUIElement? = nil,
                     file: StaticString = #filePath, line: UInt = #line) {
        if let pane {
            XCTAssertTrue(pane.waitForExistence(timeout: 5), file: file, line: line)
            for _ in 0..<4 {
                if element.exists && element.isHittable { break }
                pane.swipeUp()
            }
        }
        XCTAssertTrue(element.waitForExistence(timeout: 5), "Missing \(element)", file: file, line: line)
        XCTAssertTrue(element.isEnabled, "Disabled \(element)", file: file, line: line)
        element.tap()
    }

    @MainActor
    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
