import ActivityKit
import SwiftUI
import WidgetKit

@main
struct LessonLiveWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: LessonLiveAttributes.self) { context in
            HStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(context.attributes.subject).font(.headline)
                    if !context.state.room.isEmpty {
                        Text(context.state.room).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                Spacer(minLength: 4)
                timer(context.state)
            }
            .padding(16)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Label(context.attributes.subject, systemImage: "books.vertical")
                        .lineLimit(2)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    timer(context.state)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    if !context.state.room.isEmpty { Text(context.state.room) }
                }
            } compactLeading: {
                Image(systemName: "books.vertical")
            } compactTrailing: {
                timer(context.state).frame(maxWidth: 58)
            } minimal: {
                Image(systemName: "books.vertical")
            }
        }
    }

    private func timer(_ state: LessonLiveAttributes.ContentState) -> some View {
        Text(timerInterval: state.start...state.end, countsDown: true, showsHours: false)
            .font(.system(.body, design: .monospaced))
            .lineLimit(1)
            .minimumScaleFactor(0.65)
            .multilineTextAlignment(.trailing)
    }
}
