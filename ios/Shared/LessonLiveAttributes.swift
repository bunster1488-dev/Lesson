import ActivityKit
import Foundation

struct LessonLiveAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var start: Date
        var end: Date
        var room: String
    }

    var subject: String
}
