import LessonCore
import SwiftUI

@MainActor
struct IntelligenceProviders: View {
    let language: LessonLanguage

    @Environment(\.dismiss) private var dismiss
    @State private var draft: IntelligenceProvider?
    @State private var deletion: IntelligenceProvider?
    @State private var confirmDeletion = false
    @State private var issue: IntelligenceIssue?

    private let store = IntelligenceChatStore.shared

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack(alignment: .top) {
                    IntelligenceHeading(icon: "sparkles",
                                        title: language.text("Модели", "Modele", "Models"),
                                        detail: language.text("Укажите подключение к модели. Ключ хранится в связке ключей iOS.",
                                                              "Conectează un model. Cheia este păstrată în portcheiul iOS.",
                                                              "Connect to a model. The key is held in the iOS Keychain."))
                    Button { dismiss() } label: {
                        Image(systemName: "xmark")
                            .frame(width: 44, height: 44)
                            .background(LessonStyle.surface, in: Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(language.text("Готово", "Gata", "Done"))
                }
                ForEach(store.providers) { provider in
                    providerRow(provider)
                }
                IntelligenceAction(title: language.text("Добавить модель", "Adaugă un model", "Add a model"),
                                   icon: "plus", primary: true) {
                    draft = IntelligenceProvider(name: "", endpoint: "", model: "")
                }
                if let issue { intelligenceError(issue, language: language) }
            }
            .padding(20)
        }
        .background(LessonStyle.canvas)
        .sheet(item: $draft) { provider in
            IntelligenceProviderEditor(language: language, provider: provider)
        }
        .confirmationDialog(
            language.text("Удалить модель и её ключ?", "Ștergi modelul și cheia?", "Remove this model and its key?"),
            isPresented: $confirmDeletion
        ) {
            Button(language.text("Удалить", "Șterge", "Remove"), role: .destructive) {
                if let deletion {
                    do {
                        try store.removeProvider(deletion.id)
                        issue = nil
                    } catch {
                        issue = .keyUnavailable
                    }
                }
            }
        }
    }

    private func providerRow(_ provider: IntelligenceProvider) -> some View {
        HStack(spacing: 6) {
            IntelligenceAction(title: provider.name + " · " + provider.model, icon: "sparkles",
                               accessory: provider.id == store.activeProviderID ? "checkmark" : nil) {
                store.selectProvider(provider.id)
                issue = nil
            }
            Button {
                draft = provider
            } label: {
                Image(systemName: "pencil")
                    .frame(width: 44, height: 44)
                    .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 13))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(language.text("Изменить", "Editează", "Edit") + " " + provider.name)
            Button {
                deletion = provider
                confirmDeletion = true
            } label: {
                Image(systemName: "trash")
                    .foregroundStyle(LessonStyle.muted)
                    .frame(width: 44, height: 44)
                    .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 13))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(language.text("Удалить", "Șterge", "Remove") + " " + provider.name)
        }
    }
}

@MainActor
private struct IntelligenceProviderEditor: View {
    let language: LessonLanguage

    @Environment(\.dismiss) private var dismiss
    @State private var draft: IntelligenceProvider
    @State private var key = ""
    @State private var issue: IntelligenceIssue?

    private let store = IntelligenceChatStore.shared

    init(language: LessonLanguage, provider: IntelligenceProvider) {
        self.language = language
        _draft = State(initialValue: provider)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 13) {
                IntelligenceHeading(
                    icon: "slider.horizontal.3",
                    title: language.text("Подключение к модели", "Conectare la model", "Model connection"),
                    detail: language.text("Выберите провайдера или укажите совместимый HTTPS-адрес.",
                                          "Alege un furnizor sau introdu o adresă HTTPS compatibilă.",
                                          "Choose a provider or enter a compatible HTTPS address.")
                )
                IntelligenceAction(title: "OpenRouter", icon: "network") {
                    preset(name: "OpenRouter", endpoint: "https://openrouter.ai/api/v1", model: "openrouter/free")
                }
                IntelligenceAction(title: "OpenAI", icon: "cloud") {
                    preset(name: "OpenAI", endpoint: "https://api.openai.com/v1", model: "")
                }
                TextField(language.text("Имя", "Nume", "Name"), text: $draft.name)
                    .modifier(LessonField())
                TextField(language.text("HTTPS-адрес", "Adresă HTTPS", "HTTPS address"), text: $draft.endpoint)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.URL)
                    .modifier(LessonField())
                TextField(language.text("Идентификатор модели", "ID model", "Model ID"), text: $draft.model)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .modifier(LessonField())
                SecureField(language.text("API-ключ", "Cheie API", "API key"), text: $key)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .modifier(LessonField())
                if store.providers.contains(where: { $0.id == draft.id }) {
                    Text(language.text("Пустое поле сохраняет прежний ключ, если адрес провайдера тот же.",
                                       "Câmpul gol păstrează cheia dacă adresa furnizorului nu se schimbă.",
                                       "Leaving the field blank keeps the existing key when the provider address is the same."))
                        .font(LessonStyle.font(13, relativeTo: .footnote))
                        .foregroundStyle(LessonStyle.muted)
                }
                if let issue { intelligenceError(issue, language: language) }
                IntelligenceAction(title: language.text("Сохранить модель", "Salvează modelul", "Save model"),
                                   icon: "checkmark", primary: true) {
                    do {
                        try store.saveProvider(draft, key: key)
                        dismiss()
                    } catch let problem as IntelligenceIssue {
                        issue = problem
                    } catch {
                        issue = .settings
                    }
                }
                IntelligenceAction(title: language.text("Отмена", "Anulează", "Cancel"), icon: "xmark") { dismiss() }
            }
            .padding(20)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(LessonStyle.canvas)
    }

    private func preset(name: String, endpoint: String, model: String) {
        if draft.endpoint != endpoint { key = "" }
        draft.name = name
        draft.endpoint = endpoint
        draft.model = model
        issue = nil
    }
}
