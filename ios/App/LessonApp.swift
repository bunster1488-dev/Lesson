import SwiftUI
import UIKit
import UserNotifications

@main
struct LessonApp: App {
    @UIApplicationDelegateAdaptor(LessonAppDelegate.self) private var delegate
    @AppStorage("lesson.language") private var language = LessonLanguage.system
    @AppStorage("lesson.appearance") private var appearance = LessonAppearance.system

    var body: some Scene {
        WindowGroup {
            LessonRoot(language: language)
                .environment(\.locale, language.locale)
                .environment(\.font, LessonStyle.font(16))
                .preferredColorScheme(appearance.scheme)
                .tint(LessonStyle.accent)
        }
    }
}

final class LessonAppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }
}

enum LessonAppearance: String, CaseIterable, Identifiable {
    case system, paper, amoled

    var id: Self { self }
    var scheme: ColorScheme? {
        switch self {
        case .system: nil
        case .paper: .light
        case .amoled: .dark
        }
    }

    func title(_ language: LessonLanguage) -> String {
        switch self {
        case .system: language.text("Как в системе", "Ca în sistem", "System")
        case .paper: language.text("Бумага", "Hârtie", "Paper")
        case .amoled: "AMOLED"
        }
    }
}

private enum LessonTab: String, CaseIterable {
    case today, plan, progress

    var icon: String {
        switch self {
        case .today: "clock"
        case .plan: "calendar"
        case .progress: "chart.bar"
        }
    }

    func title(_ language: LessonLanguage) -> String {
        switch self {
        case .today: language.text("Сегодня", "Astăzi", "Today")
        case .plan: language.text("План", "Plan", "Plan")
        case .progress: language.text("Успехи", "Progres", "Progress")
        }
    }
}

private enum LessonTool: String, CaseIterable, Identifiable {
    case smart, chat, diary, library, cards, calculator, notes, reminders, alarms, live, transfers, settings

    var id: Self { self }
    var icon: String {
        switch self {
        case .smart: "sparkles"
        case .chat: "bubble.left.and.bubble.right"
        case .diary: "text.viewfinder"
        case .library: "books.vertical"
        case .cards: "rectangle.on.rectangle"
        case .calculator: "plus.forwardslash.minus"
        case .notes: "note.text"
        case .reminders: "bell"
        case .alarms: "alarm"
        case .live: "rectangle.inset.filled.and.person.filled"
        case .transfers: "arrow.up.arrow.down"
        case .settings: "slider.horizontal.3"
        }
    }

    func title(_ language: LessonLanguage) -> String {
        switch self {
        case .smart: "Smart Today"
        case .chat: language.text("ИИ-чат", "Chat AI", "AI chat")
        case .diary: language.text("Сканер дневника", "Scaner de agendă", "Diary scanner")
        case .library: language.text("Библиотека", "Bibliotecă", "Library")
        case .cards: "LessCards"
        case .calculator: "LessCalc"
        case .notes: language.text("Заметки", "Notițe", "Notes")
        case .reminders: language.text("Напоминания", "Mementouri", "Reminders")
        case .alarms: "AlarmLess"
        case .live: "Lesson Live"
        case .transfers: language.text("Перенос данных", "Transfer de date", "Data transfer")
        case .settings: language.text("Настройки", "Configurări", "Settings")
        }
    }
}

@MainActor
private struct LessonRoot: View {
    let language: LessonLanguage
    @State private var planner = PlannerStore()
    @State private var tab = LessonTab.today
    @State private var path: [LessonTool] = []
    @State private var menuOpen = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        NavigationStack(path: $path) {
            ZStack {
                LessonStyle.canvas.ignoresSafeArea()
                tabContent
            }
            .safeAreaInset(edge: .bottom, spacing: 0) { dock }
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: LessonTool.self) { tool in
                destination(tool)
                    .background(LessonStyle.canvas.ignoresSafeArea())
                    .toolbar(.visible, for: .navigationBar)
                    .navigationBarTitleDisplayMode(.inline)
            }
        }
        .sheet(isPresented: $menuOpen) { menu }
    }

    @ViewBuilder private var tabContent: some View {
        switch tab {
        case .today: PlannerTodayScreen(store: planner, language: language)
        case .plan: PlannerScheduleScreen(store: planner, language: language)
        case .progress: PlannerProgressScreen(store: planner, language: language)
        }
    }

    private var dock: some View {
        HStack(spacing: 8) {
            Button { menuOpen = true } label: {
                Image(systemName: "line.3.horizontal")
                    .frame(width: 48, height: 48)
                    .background(.regularMaterial, in: Circle())
                    .overlay { Circle().strokeBorder(LessonStyle.muted.opacity(0.20)) }
            }
            .accessibilityLabel(language.text("Разделы", "Secțiuni", "Sections"))
            .accessibilityIdentifier("lesson.sections")

            HStack(spacing: 3) {
                ForEach(LessonTab.allCases, id: \.self) { item in
                    Button {
                        withAnimation(reduceMotion ? nil : .snappy(duration: 0.25)) { tab = item }
                    } label: {
                        VStack(spacing: 3) {
                            Image(systemName: item.icon).font(.system(size: 16, weight: .medium))
                            Text(item.title(language))
                                .font(LessonStyle.font(11, relativeTo: .caption))
                                .linesForDock()
                        }
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background {
                            if tab == item {
                                Capsule().fill(LessonStyle.selection)
                            }
                        }
                        .foregroundStyle(tab == item ? LessonStyle.accent : LessonStyle.text)
                    }
                    .accessibilityAddTraits(tab == item ? .isSelected : [])
                    .accessibilityIdentifier("lesson.tab.\(item.rawValue)")
                }
            }
            .padding(4)
            .background(.regularMaterial, in: Capsule())
            .overlay { Capsule().strokeBorder(LessonStyle.muted.opacity(0.20)) }
        }
        .buttonStyle(.plain)
        .foregroundStyle(LessonStyle.text)
        .padding(.horizontal, 13)
        .padding(.vertical, 5)
    }

    private var menu: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 9) {
                LessonHeading(title: language.text("Разделы", "Secțiuni", "Sections"))
                    .padding(.bottom, 8)
                ForEach(LessonTool.allCases) { tool in
                    Button {
                        menuOpen = false
                        path.append(tool)
                    } label: {
                        HStack(spacing: 13) {
                            Image(systemName: tool.icon)
                                .foregroundStyle(LessonStyle.accent)
                                .frame(width: 24)
                            Text(tool.title(language)).frame(maxWidth: .infinity, alignment: .leading)
                            Image(systemName: "chevron.forward")
                                .font(.footnote)
                                .foregroundStyle(LessonStyle.muted)
                        }
                    }
                    .buttonStyle(LessonAction())
                    .accessibilityIdentifier("lesson.tool.\(tool.rawValue)")
                }
            }
            .padding(20)
            .padding(.top, 10)
        }
        .background(LessonStyle.canvas.ignoresSafeArea())
        .presentationDragIndicator(.visible)
    }

    @ViewBuilder private func destination(_ tool: LessonTool) -> some View {
        switch tool {
        case .smart: IntelligenceTodayScreen(language: language, assignments: planner.studyAssignments)
        case .chat: IntelligenceChatScreen(language: language)
        case .diary: DiaryScannerScreen(store: planner, language: language)
        case .library: LibraryScreen(language: language)
        case .cards: CardsScreen(language: language)
        case .calculator: CalculatorScreen(language: language)
        case .notes: LessonNotesScreen(language: language)
        case .reminders: LessonAlertsScreen(kind: .reminder, language: language)
        case .alarms: LessonAlertsScreen(kind: .alarm, language: language)
        case .live: LessonLiveScreen(store: planner, language: language)
        case .transfers: PlannerTransferScreen(store: planner, language: language)
        case .settings: LessonSettingsScreen(language: language)
        }
    }
}

private extension Text {
    func linesForDock() -> some View {
        lineLimit(2).multilineTextAlignment(.center).minimumScaleFactor(0.75)
    }
}

private struct LessonSettingsScreen: View {
    var language: LessonLanguage
    @AppStorage("lesson.language") private var selectedLanguage = LessonLanguage.system
    @AppStorage("lesson.appearance") private var appearance = LessonAppearance.system

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                LessonHeading(title: language.text("Настройки", "Configurări", "Settings"))
                VStack(alignment: .leading, spacing: 9) {
                    Text(language.text("Язык", "Limbă", "Language")).font(LessonStyle.title(20))
                    ForEach(LessonLanguage.allCases) { option in
                        Button { selectedLanguage = option } label: {
                            choice(option.name, active: option == selectedLanguage)
                        }
                        .buttonStyle(LessonAction(selected: option == selectedLanguage))
                    }
                }
                VStack(alignment: .leading, spacing: 9) {
                    Text(language.text("Оформление", "Aspect", "Appearance")).font(LessonStyle.title(20))
                    ForEach(LessonAppearance.allCases) { option in
                        Button { appearance = option } label: {
                            choice(option.title(language), active: option == appearance)
                        }
                        .buttonStyle(LessonAction(selected: option == appearance))
                    }
                }
                if let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String {
                    Text("Lesson \(version)").foregroundStyle(LessonStyle.muted)
                }
            }
            .padding(20)
        }
    }

    private func choice(_ text: String, active: Bool) -> some View {
        HStack {
            Text(text)
            Spacer()
            if active { Image(systemName: "checkmark") }
        }
        .accessibilityAddTraits(active ? .isSelected : [])
    }
}
