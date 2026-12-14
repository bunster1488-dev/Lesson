import ActivityKit
import Foundation
import SwiftUI
import WidgetKit

@main
struct LessonLiveWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: LessonLiveAttributes.self) { context in
            HStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(context.isStale ? endedTitle : context.attributes.subject).font(.headline)
                    if !context.isStale && !context.state.room.isEmpty {
                        Text(context.state.room).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                Spacer(minLength: 4)
                timer(context)
            }
            .padding(16)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Label(context.isStale ? endedTitle : context.attributes.subject, systemImage: "books.vertical")
                        .lineLimit(2)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    timer(context)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    if !context.isStale && !context.state.room.isEmpty { Text(context.state.room) }
                }
            } compactLeading: {
                Image(systemName: "books.vertical")
            } compactTrailing: {
                timer(context).frame(maxWidth: 58)
            } minimal: {
                Image(systemName: context.isStale ? "checkmark.circle" : "books.vertical")
            }
        }
    }

    private var endedTitle: String {
        switch Locale.preferredLanguages.first?.prefix(2).lowercased() {
        case "ru": return "Урок закончился"
        case "ro": return "Lecția s-a încheiat"
        default: return "Lesson ended"
        }
    }

    @ViewBuilder private func timer(_ context: ActivityViewContext<LessonLiveAttributes>) -> some View {
        if context.isStale {
            Image(systemName: "checkmark.circle").accessibilityLabel(Text(endedTitle))
        } else {
            Text(timerInterval: context.state.start...context.state.end, countsDown: true, showsHours: false)
                .font(.system(.body, design: .monospaced))
                .lineLimit(1)
                .minimumScaleFactor(0.65)
                .multilineTextAlignment(.trailing)
        }
    }
}
