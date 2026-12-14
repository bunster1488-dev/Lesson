import LessonCore
import PhotosUI
import SwiftUI

@MainActor
struct IntelligenceChatScreen: View {
    let language: LessonLanguage

    @State private var conversationID: UUID?
    @State private var issue: IntelligenceIssue?
    @State private var showProviders = false

    private let store = IntelligenceChatStore.shared

    var body: some View {
        if let conversationID {
            IntelligenceTranscript(language: language, conversationID: conversationID) {
                self.conversationID = nil
            }
        } else {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    IntelligenceHeading(
                        icon: "bubble.left.and.bubble.right",
                        title: language.text("ИИ-чат", "Chat AI", "AI Chat"),
                        detail: language.text("Задайте вопрос или продолжите учебную беседу.",
                                              "Pune o întrebare sau continuă o conversație.",
                                              "Ask a question or continue a study conversation.")
                    )
                    IntelligenceAction(title: language.text("Новый чат", "Chat nou", "New chat"), icon: "plus", primary: true) {
                        openNew()
                    }
                    modelButton
                    history
                    if let issue = issue ?? store.storageIssue {
                        intelligenceError(issue, language: language)
                    }
                }
                .padding(20)
            }
            .sheet(isPresented: $showProviders) { IntelligenceProviders(language: language) }
        }
    }

    private var modelButton: some View {
        IntelligenceAction(
            title: store.activeProvider?.model ?? language.text("Настроить модель", "Configurează modelul", "Set up a model"),
            icon: "sparkles", accessory: "chevron.up.chevron.down"
        ) {
            showProviders = true
        }
    }

    private var history: some View {
        let conversations = store.orderedConversations.filter { !$0.messages.isEmpty }
        return VStack(alignment: .leading, spacing: 8) {
            if !conversations.isEmpty {
                Text(language.text("Беседы", "Conversații", "Conversations")).font(LessonStyle.font(17, relativeTo: .headline).weight(.semibold))
                ForEach(conversations) { conversation in
                    IntelligenceAction(
                        title: conversation.title,
                        icon: conversation.studyContext == nil ? "bubble.left" : "text.book.closed",
                        accessory: "chevron.right"
                    ) {
                        conversationID = conversation.id
                    }
                }
            }
        }
    }

    private func openNew() {
        do {
            conversationID = try store.open()
            issue = nil
        } catch let problem as IntelligenceIssue {
            issue = problem
        } catch {
            issue = .storage
        }
    }
}

@MainActor
struct IntelligenceTranscript: View {
    let language: LessonLanguage
    let conversationID: UUID
    var exit: (() -> Void)?

    @State private var prompt = ""
    @State private var pickedPhoto: PhotosPickerItem?
    @State private var attachment: Data?
    @State private var photoLoading = false
    @State private var issue: IntelligenceIssue?
    @State private var showProviders = false
    @State private var modelMenuExpanded = false
    @State private var showDelete = false

    private let store = IntelligenceChatStore.shared
    private var conversation: IntelligenceConversation? { store.conversation(conversationID) }
    private var sending: Bool { store.sendingConversationID == conversationID }

    init(language: LessonLanguage, conversationID: UUID, initialAttachment: Data? = nil, exit: (() -> Void)? = nil) {
        self.language = language
        self.conversationID = conversationID
        self.exit = exit
        _attachment = State(initialValue: initialAttachment)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            toolbar
            if modelMenuExpanded { modelMenu }
            transcript
            if let issue = issue ?? (store.sendIssueConversationID == conversationID ? store.sendIssue : nil) {
                intelligenceError(issue, language: language)
            }
            composer
        }
        .padding(.horizontal, 20)
        .padding(.top, 8)
        .padding(.bottom, 8)
        .task(id: pickedPhoto) { await loadPhoto() }
        .sheet(isPresented: $showProviders) { IntelligenceProviders(language: language) }
        .confirmationDialog(
            language.text("Удалить беседу?", "Ștergi conversația?", "Delete conversation?"),
            isPresented: $showDelete
        ) {
            Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive) {
                do {
                    try store.removeConversation(conversationID)
                    exit?()
                } catch {
                    issue = .storage
                }
            }
        }
    }

    private var toolbar: some View {
        HStack(spacing: 12) {
            if let exit {
                Button(action: exit) {
                    Image(systemName: "chevron.backward")
                        .frame(minWidth: 44, minHeight: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(language.text("К списку чатов", "Înapoi la conversații", "Back to chats"))
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(conversation?.title.isEmpty == false ? conversation?.title ?? "" :
                     language.text("Новая беседа", "Conversație nouă", "New conversation"))
                    .font(LessonStyle.font(17, relativeTo: .headline).weight(.semibold))
                    .lineLimit(2)
                if let context = conversation?.studyContext {
                    Text(context.subject).font(.caption).foregroundStyle(LessonStyle.muted)
                }
            }
            Spacer()
            if exit != nil {
                Button { showDelete = true } label: {
                    Image(systemName: "trash").foregroundStyle(LessonStyle.muted)
                        .frame(minWidth: 44, minHeight: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(language.text("Удалить беседу", "Șterge conversația", "Delete conversation"))
            }
        }
    }

    private var modelMenu: some View {
        ViewThatFits(in: .vertical) {
            modelRows
            ScrollView { modelRows }
        }
        .frame(maxHeight: 200)
        .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 16))
        .transition(.opacity.combined(with: .offset(y: -6)))
    }

    private var modelRows: some View {
        VStack(spacing: 3) {
            ForEach(store.providers) { provider in
                IntelligenceAction(title: provider.name + " · " + provider.model, icon: "sparkles",
                                   accessory: provider.id == store.activeProviderID ? "checkmark" : nil) {
                    store.selectProvider(provider.id)
                    withAnimation(.snappy) { modelMenuExpanded = false }
                    issue = nil
                }
            }
            IntelligenceAction(title: language.text("Настройки моделей", "Setări modele", "Model settings"),
                               icon: "slider.horizontal.3") {
                showProviders = true
            }
        }
        .padding(4)
    }

    private var transcript: some View {
        ScrollViewReader { scroll in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    if conversation?.messages.isEmpty != false { conversationIntro }
                    ForEach(conversation?.messages ?? []) { message in
                        messageBubble(message)
                    }
                    if sending {
                        HStack(spacing: 8) {
                            ProgressView().controlSize(.small)
                            Text(language.text("Ждём ответ модели", "Modelul răspunde", "Waiting for the model"))
                                .font(LessonStyle.font(13, relativeTo: .footnote))
                        }
                        .foregroundStyle(LessonStyle.muted)
                    } else if conversation?.messages.last?.role == .user, store.sendingConversationID == nil {
                        IntelligenceAction(title: language.text("Повторить запрос", "Încearcă din nou", "Retry message"), icon: "arrow.clockwise") {
                            request(nil)
                        }
                    }
                    Color.clear.frame(height: 2).id("lesson-transcript-end")
                }
                .padding(.vertical, 10)
            }
            .scrollDismissesKeyboard(.interactively)
            .task { scroll.scrollTo("lesson-transcript-end", anchor: .bottom) }
            .onChange(of: conversation?.messages.last?.id) {
                withAnimation(.easeOut(duration: 0.20)) { scroll.scrollTo("lesson-transcript-end", anchor: .bottom) }
            }
            .onChange(of: sending) {
                scroll.scrollTo("lesson-transcript-end", anchor: .bottom)
            }
        }
    }

    private var conversationIntro: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let context = conversation?.studyContext {
                Text(context.task).font(.subheadline)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(14)
                    .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 16))
                IntelligenceAction(title: language.text("Помоги начать", "Ajută-mă să încep", "Help me get started"),
                                   icon: "lightbulb") {
                    prompt = language.text("Помоги мне начать это задание. Объясни первый шаг.",
                                           "Ajută-mă să încep tema. Explică primul pas.",
                                           "Help me get started on this assignment. Explain the first step.")
                }
                IntelligenceAction(title: language.text("Проверь понимание", "Verifică ce am înțeles", "Check my understanding"),
                                   icon: "questionmark.bubble") {
                    prompt = language.text("Задай мне один вопрос по теме этого задания.",
                                           "Pune-mi o întrebare despre tema aceasta.",
                                           "Ask me one question about the topic of this assignment.")
                }
            }
            Text(language.text("При отправке текст и контекст этой беседы передаются выбранному ИИ-провайдеру.",
                              "Când trimiți un mesaj, textul și contextul conversației sunt trimise furnizorului AI ales.",
                              "Sending shares the text and this conversation’s context with your selected AI provider."))
                .font(LessonStyle.font(13, relativeTo: .footnote))
                .foregroundStyle(LessonStyle.muted)
        }
    }

    private func messageBubble(_ message: IntelligenceMessage) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(message.role == .assistant ? "Lesson AI" : language.text("Вы", "Tu", "You"))
                .font(.caption.weight(.semibold))
                .foregroundStyle(message.role == .assistant ? LessonStyle.accent : LessonStyle.muted)
            if let photo = message.photoID {
                IntelligenceSavedPhoto(id: photo, language: language)
            }
            Text(message.text)
                .textSelection(.enabled)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(14)
        .background(message.role == .assistant ? LessonStyle.surface : LessonStyle.accent.opacity(0.12),
                    in: RoundedRectangle(cornerRadius: 16))
        .padding(.leading, message.role == .user ? 22 : 0)
    }

    private var composer: some View {
        VStack(alignment: .leading, spacing: 6) {
            IntelligenceAction(
                title: store.activeProvider?.model ?? language.text("Выбрать модель", "Alege modelul", "Choose model"),
                icon: "sparkles", accessory: modelMenuExpanded ? "chevron.up" : "chevron.down"
            ) {
                if store.providers.isEmpty { showProviders = true }
                else { withAnimation(.snappy) { modelMenuExpanded.toggle() } }
            }
            if photoLoading {
                ProgressView(language.text("Открываем фото", "Se deschide fotografia", "Opening photo"))
                    .font(LessonStyle.font(13, relativeTo: .footnote))
            }
            if let attachment {
                HStack(alignment: .center, spacing: 8) {
                    IntelligencePhotoPreview(data: attachment, accessibilityTitle: language.text("Вложение", "Atașament", "Attachment"))
                        .frame(width: 70, height: 52)
                    Text(language.text("Фото уйдёт вместе с сообщением.",
                                       "Fotografia va fi trimisă odată cu mesajul.",
                                       "The photo will be sent with this message."))
                        .font(LessonStyle.font(13, relativeTo: .footnote)).foregroundStyle(LessonStyle.muted)
                    Spacer(minLength: 0)
                    Button {
                        pickedPhoto = nil
                        self.attachment = nil
                    } label: {
                        Image(systemName: "xmark").frame(width: 44, height: 44)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(language.text("Убрать фото", "Elimină fotografia", "Remove photo"))
                }
            }
            HStack(alignment: .bottom, spacing: 8) {
                PhotosPicker(selection: $pickedPhoto, matching: .images) {
                    Image(systemName: "paperclip")
                        .font(.headline)
                        .frame(width: 44, height: 44)
                        .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 14))
                }
                .buttonStyle(.plain)
                .disabled(sending)
                .accessibilityLabel(language.text("Прикрепить фото", "Atașează o fotografie", "Attach photo"))
                TextField(language.text("Сообщение", "Mesaj", "Message"), text: $prompt, axis: .vertical)
                    .textFieldStyle(.plain)
                    .lineLimit(1...6)
                    .padding(12)
                    .background(LessonStyle.surface, in: RoundedRectangle(cornerRadius: 16))
                Button {
                    if sending { store.cancel() }
                    else { request(prompt) }
                } label: {
                    Image(systemName: sending ? "stop.fill" : "arrow.up")
                        .font(LessonStyle.font(17, relativeTo: .headline).weight(.semibold))
                        .frame(width: 44, height: 44)
                        .background(LessonStyle.accent.opacity(0.16), in: RoundedRectangle(cornerRadius: 14))
                }
                .buttonStyle(.plain)
                .foregroundStyle(LessonStyle.accent)
                .disabled(!sending && (store.sendingConversationID != nil || photoLoading ||
                    (prompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && attachment == nil)))
                .accessibilityLabel(sending ? language.text("Остановить", "Oprește", "Stop") :
                                    language.text("Отправить", "Trimite", "Send"))
            }
        }
    }

    private func loadPhoto() async {
        guard let pickedPhoto else { photoLoading = false; return }
        photoLoading = true
        attachment = nil
        do {
            let data = try await IntelligencePhoto.load(pickedPhoto)
            guard !Task.isCancelled else { return }
            attachment = data
            issue = nil
        } catch {
            guard !Task.isCancelled else { return }
            issue = .photo
            self.pickedPhoto = nil
        }
        photoLoading = false
    }

    private func request(_ message: String?) {
        do {
            let replyLanguage = language.text("Russian", "Romanian", "English")
            var outgoing = message
            let photo = message == nil ? nil : attachment
            if let message, message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, photo != nil {
                outgoing = language.text("Помоги разобраться с этим фото.", "Ajută-mă să înțeleg această fotografie.",
                                         "Help me understand this image.")
            }
            try store.send(outgoing, photo: photo, in: conversationID, answerLanguage: replyLanguage)
            if outgoing != nil {
                prompt = ""
                pickedPhoto = nil
                attachment = nil
            }
            issue = nil
        } catch let problem as IntelligenceIssue {
            issue = problem
            if case .providerRequired = problem { showProviders = true }
        } catch {
            issue = .settings
        }
    }
}

@MainActor
struct IntelligenceAction: View {
    let title: String
    let icon: String
    var accessory: String?
    var primary = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 10) {
                Image(systemName: icon).foregroundStyle(LessonStyle.accent).frame(width: 22)
                Text(title).multilineTextAlignment(.leading)
                Spacer(minLength: 6)
                if let accessory {
                    Image(systemName: accessory).font(LessonStyle.font(13, relativeTo: .footnote)).foregroundStyle(LessonStyle.muted)
                }
            }
            .font(LessonStyle.font(15, relativeTo: .subheadline).weight(.semibold))
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .frame(minHeight: 46)
            .background(primary ? LessonStyle.accent.opacity(0.15) : LessonStyle.surface,
                        in: RoundedRectangle(cornerRadius: 14))
        }
        .buttonStyle(.plain)
    }
}

@MainActor
struct IntelligenceHeading: View {
    let icon: String
    let title: String
    let detail: String

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Image(systemName: icon)
                .font(.title3.weight(.semibold))
                .foregroundStyle(LessonStyle.accent)
                .frame(width: 43, height: 43)
                .background(LessonStyle.accent.opacity(0.14), in: RoundedRectangle(cornerRadius: 13))
            Text(title).font(LessonStyle.title(31)).accessibilityAddTraits(.isHeader)
            Text(detail).font(.subheadline).foregroundStyle(LessonStyle.muted)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

@MainActor
func intelligenceError(_ error: IntelligenceIssue, language: LessonLanguage) -> some View {
    let title: String
    switch error {
    case .providerRequired:
        title = language.text("Настройте модель перед отправкой.", "Configurează un model înainte de a trimite.", "Set up a model before sending.")
    case .keyRequired:
        title = language.text("Введите API-ключ для этого провайдера.", "Introdu cheia API pentru furnizor.", "Enter this provider’s API key.")
    case .keyUnavailable:
        title = language.text("Не удалось открыть хранилище ключей.", "Cheia nu este accesibilă acum.", "The secure key store is unavailable.")
    case .settings:
        title = language.text("Проверьте HTTPS-адрес, модель и ключ.", "Verifică adresa HTTPS, modelul și cheia.", "Check the HTTPS address, model and key.")
    case .provider(let code):
        title = language.text("Провайдер отклонил запрос (HTTP \(code)).",
                              "Furnizorul a respins solicitarea (HTTP \(code)).", "The provider rejected the request (HTTP \(code)).")
    case .blankReply:
        title = language.text("От модели не пришёл текстовый ответ.", "Modelul nu a trimis un răspuns.", "The model returned no text.")
    case .photo:
        title = language.text("Не удалось открыть фото.", "Fotografia nu s-a putut deschide.", "The photo could not be opened.")
    case .network:
        title = language.text("Не удалось связаться с провайдером.", "Conexiunea cu furnizorul a eșuat.", "Could not reach the provider.")
    case .storage:
        title = language.text("Не удалось открыть или сохранить данные.", "Datele nu au putut fi deschise sau salvate.",
                              "The data could not be opened or saved.")
    }
    return Label(title, systemImage: "exclamationmark.circle")
        .font(LessonStyle.font(13, relativeTo: .footnote))
        .foregroundStyle(.red)
        .accessibilityAddTraits(.updatesFrequently)
}
