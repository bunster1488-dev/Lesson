import Foundation
import LessonCore
import SwiftUI

extension URL {
    static var lessonStudyDirectory: URL {
        #if DEBUG && targetEnvironment(simulator)
        if let test = LessonSmokeFixtures.directory {
            return test.appendingPathComponent("Study", isDirectory: true)
        }
        #endif
        return applicationSupportDirectory.appendingPathComponent("LessonStudy", isDirectory: true)
    }
}

struct StudyPanel<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 22))
    }
}

struct StudyActionStyle: ButtonStyle {
    var prominent = false
    @Environment(\.colorScheme) private var scheme
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(LessonStyle.font(16).weight(.semibold))
            .foregroundStyle(prominent ? (scheme == .dark ? Color.black : Color.white) : LessonStyle.accent)
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
            .frame(minHeight: 44)
            .background(prominent ? LessonStyle.accent : LessonStyle.accent.opacity(0.12),
                        in: RoundedRectangle(cornerRadius: 14))
            .opacity(enabled ? (configuration.isPressed ? 0.73 : 1) : 0.5)
    }
}

struct StudyHeading: View {
    var title: String
    var icon: String

    var body: some View {
        Label(title, systemImage: icon)
            .font(LessonStyle.title(23, relativeTo: .title2))
            .symbolRenderingMode(.hierarchical)
            .foregroundStyle(LessonStyle.accent)
            .accessibilityAddTraits(.isHeader)
    }
}

struct StudyEntry: View {
    var label: String
    @Binding var text: String
    var multiline = false

    var body: some View {
        TextField(label, text: $text, axis: multiline ? .vertical : .horizontal)
            .textFieldStyle(.plain)
            .font(LessonStyle.font(16))
            .lineLimit(multiline ? 2...5 : 1...1)
            .padding(.horizontal, 14)
            .frame(minHeight: 48)
            .background(LessonStyle.accent.opacity(0.08), in: RoundedRectangle(cornerRadius: 14))
            .accessibilityLabel(label)
    }
}

struct StudyMessage: View {
    var text: String

    var body: some View {
        Text(text)
            .font(LessonStyle.font(15, relativeTo: .callout))
            .foregroundStyle(LessonStyle.muted)
            .fixedSize(horizontal: false, vertical: true)
    }
}
