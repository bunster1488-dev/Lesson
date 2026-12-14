#if DEBUG && targetEnvironment(simulator)
import Foundation
import LessonCore
import UIKit

enum LessonSmokeFixtures {
    static var directory: URL? {
        guard let value = ProcessInfo.processInfo.environment["LESSON_UI_TEST_ID"],
              let identifier = UUID(uuidString: value) else { return nil }
        return URL.applicationSupportDirectory.appendingPathComponent("LessonSmoke", isDirectory: true)
            .appendingPathComponent(identifier.uuidString, isDirectory: true)
    }

    @MainActor
    static func makeAndroidBackup() throws -> URL? {
        guard ProcessInfo.processInfo.environment["LESSON_UI_TEST_FIXTURE"] == "android-pdf",
              let directory else { return nil }
        let study = URL.lessonStudyDirectory
        try FileManager.default.createDirectory(at: study, withIntermediateDirectories: true)
        let catalog = LessonLocalFile<[StudyMaterial]>(url: study.appendingPathComponent("library.json"))
        if try catalog.load(default: []).isEmpty {
            let material = StudyMaterial(title: "Lesson Fixture", kind: .pdf)
            let renderer = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 340, height: 440))
            let pdf = renderer.pdfData { context in
                for line in ["Lesson page one marker", "Lesson page two marker"] {
                    context.beginPage()
                    (line as NSString).draw(at: CGPoint(x: 30, y: 40), withAttributes: [
                        .font: UIFont.systemFont(ofSize: 16), .foregroundColor: UIColor.black
                    ])
                }
            }
            try pdf.write(to: study.appendingPathComponent(material.filename), options: .atomic)
            try catalog.save([material])
        }

        let today = PlannerDate.epochDay(for: .now)
        let url = directory.appendingPathComponent("AndroidFixture.json")
        let backup = """
            {"format":"lesson-backup","version":1,
             "subjects":[{"id":1,"name":"Fixture Maths","color":-6360769}],
             "lessons":[{"id":1,"subjectId":1,"day":1,"start":540,"duration":45,"room":"12"}],
             "homework":[{"id":42,"subjectId":1,"text":"Page 2","due":\(today),"completed":false}],
             "grades":[{"id":1,"subjectId":1,"value":9,"max":10,"weight":1,"date":\(today),"label":"Fixture"}],
             "notes":[],"books":[]}
            """
        try Data(backup.utf8).write(to: url, options: .atomic)
        return url
    }
}
#endif
