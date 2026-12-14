import SwiftUI
import UIKit

enum LessonLanguage: String, CaseIterable, Identifiable {
    case russian, romanian, english

    var id: Self { self }
    var locale: Locale {
        switch self {
        case .russian: Locale(identifier: "ru")
        case .romanian: Locale(identifier: "ro")
        case .english: Locale(identifier: "en")
        }
    }

    var name: String {
        switch self {
        case .russian: "Русский"
        case .romanian: "Română"
        case .english: "English"
        }
    }

    static var system: Self {
        switch Locale.preferredLanguages.first?.prefix(2).lowercased() {
        case "ru": .russian
        case "ro": .romanian
        default: .english
        }
    }

    func text(_ ru: String, _ ro: String, _ en: String) -> String {
        switch self {
        case .russian: ru
        case .romanian: ro
        case .english: en
        }
    }
}

enum LessonStyle {
    static let canvas = adaptive(light: 0xF6F1E7, dark: 0x050505)
    static let surface = adaptive(light: 0xFFFDF7, dark: 0x201D1A)
    static let text = adaptive(light: 0x211A15, dark: 0xF8EEE2)
    static let muted = adaptive(light: 0x695A50, dark: 0xC0ADA0)
    static let accent = adaptive(light: 0x903B1D, dark: 0xFFC18F)
    static let selection = adaptive(light: 0xF7DCC8, dark: 0x503725)

    static func font(_ size: CGFloat, relativeTo style: Font.TextStyle = .body) -> Font {
        .custom("LessonFoldSans-VF", size: size, relativeTo: style)
    }

    static func title(_ size: CGFloat, relativeTo style: Font.TextStyle = .largeTitle) -> Font {
        .custom("LessonFoldDisplay-VF", size: size, relativeTo: style)
    }

    static func mono(_ size: CGFloat, relativeTo style: Font.TextStyle = .body) -> Font {
        .custom("LessonFoldMono-VF", size: size, relativeTo: style)
    }

    private static func adaptive(light: UInt32, dark: UInt32) -> Color {
        Color(uiColor: UIColor { traits in
            let hex = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: CGFloat((hex >> 16) & 255) / 255,
                           green: CGFloat((hex >> 8) & 255) / 255,
                           blue: CGFloat(hex & 255) / 255, alpha: 1)
        })
    }
}

struct LessonHeading: View {
    let title: String
    var subtitle: String? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(title)
                .font(LessonStyle.title(34))
                .foregroundStyle(LessonStyle.text)
                .accessibilityAddTraits(.isHeader)
            if let subtitle {
                Text(subtitle).foregroundStyle(LessonStyle.muted)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct LessonAction: ButtonStyle {
    var selected = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(LessonStyle.font(16))
            .foregroundStyle(selected ? LessonStyle.accent : LessonStyle.text)
            .padding(.horizontal, 15)
            .padding(.vertical, 11)
            .frame(minHeight: 44)
            .background(selected ? LessonStyle.selection : LessonStyle.surface,
                        in: RoundedRectangle(cornerRadius: 16))
            .opacity(configuration.isPressed ? 0.72 : 1)
    }
}

struct LessonField: ViewModifier {
    func body(content: Content) -> some View {
        content
            .font(LessonStyle.font(16))
            .padding(13)
            .frame(minHeight: 44)
            .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 16))
    }
}
