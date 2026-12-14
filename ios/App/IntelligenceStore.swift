import Foundation
import LessonCore
import Observation
import Security

private enum IntelligenceKeychain {
    enum Failure: Error { case operation }

    private static func query(_ id: UUID) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: (Bundle.main.bundleIdentifier ?? "app.lesson") + ".ai.providers",
            kSecAttrAccount as String: id.uuidString
        ]
    }

    static func read(_ id: UUID) throws -> String? {
        var input = query(id)
        input[kSecReturnData as String] = true
        input[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(input as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = result as? Data,
              let key = String(data: data, encoding: .utf8) else {
            throw Failure.operation
        }
        return key
    }

    static func set(_ key: String, for id: UUID) throws {
        let input = query(id)
        let values = [kSecValueData as String: Data(key.utf8)]
        let updated = SecItemUpdate(input as CFDictionary, values as CFDictionary)
        if updated == errSecSuccess { return }
        guard updated == errSecItemNotFound else { throw Failure.operation }
        var item = input
        item[kSecValueData as String] = Data(key.utf8)
        item[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        guard SecItemAdd(item as CFDictionary, nil) == errSecSuccess else { throw Failure.operation }
    }

    static func remove(_ id: UUID) throws {
        let status = SecItemDelete(query(id) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw Failure.operation }
    }
}

enum IntelligenceIssue: LocalizedError {
    case providerRequired
    case keyRequired
    case keyUnavailable
    case storage
    case network
    case provider(Int)
    case blankReply
    case photo
    case settings
}

private struct IntelligencePreferences: Codable {
    var providers: [IntelligenceProvider] = []
    var activeProviderID: UUID?
}

@MainActor
@Observable
final class IntelligenceChatStore {
    static let shared = IntelligenceChatStore()

    private(set) var conversations: [IntelligenceConversation] = []
    private(set) var providers: [IntelligenceProvider] = []
    private(set) var activeProviderID: UUID?
    private(set) var sendingConversationID: UUID?
    private(set) var sendIssue: IntelligenceIssue?
    private(set) var sendIssueConversationID: UUID?
    private(set) var storageIssue: IntelligenceIssue?

    var activeProvider: IntelligenceProvider? { providers.first { $0.id == activeProviderID } }
    var orderedConversations: [IntelligenceConversation] {
        conversations.sorted { $0.updated > $1.updated }
    }

    private let configurationKey = "lesson.intelligence.provider-configuration.v1"
    private let storageURL: URL
    private let service = IntelligenceChatService()
    @ObservationIgnored private var inFlight: Task<Void, Never>?
    @ObservationIgnored private var generation: UUID?

    private init() {
        let liveSupport = URL.applicationSupportDirectory.appending(path: "Lesson", directoryHint: .isDirectory)
        #if DEBUG && targetEnvironment(simulator)
        let testSupport = LessonSmokeFixtures.directory
        #else
        let testSupport: URL? = nil
        #endif
        let support = testSupport ?? liveSupport
        storageURL = support.appending(path: "ai-conversations-v1.json")
        if testSupport == nil, let saved = UserDefaults.standard.data(forKey: configurationKey),
           let settings = try? JSONDecoder().decode(IntelligencePreferences.self, from: saved) {
            providers = settings.providers
            activeProviderID = settings.activeProviderID
        }
        do {
            let data = try Data(contentsOf: storageURL)
            conversations = try JSONDecoder().decode([IntelligenceConversation].self, from: data)
        } catch {
            let failure = error as NSError
            if failure.domain != NSCocoaErrorDomain || failure.code != NSFileReadNoSuchFileError {
                storageIssue = .storage
            }
        }
    }

    func conversation(_ id: UUID) -> IntelligenceConversation? {
        conversations.first { $0.id == id }
    }

    func open(_ context: IntelligenceStudyContext? = nil, title: String? = nil) throws -> UUID {
        if let context,
           let existing = conversations.first(where: { $0.studyContext?.taskID == context.taskID }) {
            return existing.id
        }
        if context == nil,
           let empty = orderedConversations.first(where: { $0.studyContext == nil && $0.messages.isEmpty }) {
            return empty.id
        }
        let record = IntelligenceConversation(title: title ?? context?.task ?? "", studyContext: context)
        try store(conversations + [record])
        return record.id
    }

    func removeConversation(_ id: UUID) throws {
        let photos = conversation(id)?.messages.compactMap(\.photoID) ?? []
        try store(conversations.filter { $0.id != id })
        if sendingConversationID == id { cancel() }
        for id in photos { try? FileManager.default.removeItem(at: photoURL(id)) }
    }

    func photoData(_ id: UUID) -> Data? {
        try? Data(contentsOf: photoURL(id))
    }

    func selectProvider(_ id: UUID) {
        guard providers.contains(where: { $0.id == id }) else { return }
        activeProviderID = id
        savePreferences()
    }

    func saveProvider(_ draft: IntelligenceProvider, key: String) throws {
        let settings: IntelligenceProvider
        do {
            settings = try draft.validated()
        } catch {
            throw IntelligenceIssue.settings
        }
        let token = key.trimmingCharacters(in: .whitespacesAndNewlines)
        let url = try settings.chatURL()
        let knownHost = url.host?.lowercased()
        let sameOrigin = providers.first(where: { $0.id == settings.id })
            .flatMap { try? $0.chatURL() }
            .map { $0.host?.lowercased() == knownHost && ($0.port ?? 443) == (url.port ?? 443) } ?? false
        if token.isEmpty && ["api.openai.com", "openrouter.ai"].contains(knownHost ?? "") {
            let oldToken: String?
            do {
                oldToken = try IntelligenceKeychain.read(settings.id)
            } catch {
                throw IntelligenceIssue.keyUnavailable
            }
            guard sameOrigin, let oldToken, !oldToken.isEmpty else {
                throw IntelligenceIssue.keyRequired
            }
        }
        do {
            if !token.isEmpty {
                guard token.utf8.count <= 4_096, token.utf8.allSatisfy({ (33...126).contains($0) }) else {
                    throw IntelligenceIssue.settings
                }
                try IntelligenceKeychain.set(token, for: settings.id)
            } else if !sameOrigin {
                try IntelligenceKeychain.remove(settings.id)
            }
        } catch let issue as IntelligenceIssue {
            throw issue
        } catch {
            throw IntelligenceIssue.keyUnavailable
        }
        if let index = providers.firstIndex(where: { $0.id == settings.id }) {
            providers[index] = settings
        } else {
            providers.append(settings)
        }
        activeProviderID = settings.id
        savePreferences()
    }

    func removeProvider(_ id: UUID) throws {
        do {
            try IntelligenceKeychain.remove(id)
        } catch {
            throw IntelligenceIssue.keyUnavailable
        }
        providers.removeAll { $0.id == id }
        if activeProviderID == id {
            activeProviderID = providers.first?.id
        }
        savePreferences()
    }

    func send(_ prompt: String?, photo: Data? = nil, in conversationID: UUID, answerLanguage: String) throws {
        guard inFlight == nil, var conversation = conversation(conversationID) else { return }
        guard let provider = activeProvider else { throw IntelligenceIssue.providerRequired }
        let key: String
        do {
            key = try IntelligenceKeychain.read(provider.id) ?? ""
        } catch {
            throw IntelligenceIssue.keyUnavailable
        }
        let newPhotoID = photo == nil ? nil : UUID()
        var requestPhoto = photo
        if let prompt {
            let draft = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !draft.isEmpty else { return }
            conversation.messages.append(IntelligenceMessage(
                role: .user, text: String(draft.prefix(12_000)), photoID: newPhotoID
            ))
            if conversation.title.isEmpty { conversation.title = String(draft.prefix(60)) }
        } else if let id = conversation.messages.last?.photoID {
            guard let savedPhoto = photoData(id) else { throw IntelligenceIssue.photo }
            requestPhoto = savedPhoto
        }
        let request: URLRequest
        do {
            request = try service.request(
                provider: provider, key: key, messages: conversation.messages,
                language: answerLanguage, context: conversation.studyContext, photo: requestPhoto
            )
        } catch {
            throw Self.issue(for: error)
        }
        if prompt != nil {
            try storeOutgoing(conversation, photo: photo, photoID: newPhotoID)
        }

        let requestID = UUID()
        generation = requestID
        sendingConversationID = conversationID
        sendIssue = nil
        sendIssueConversationID = nil
        inFlight = Task {
            do {
                let text = try await service.reply(to: request)
                guard generation == requestID, var updated = self.conversation(conversationID) else { return }
                updated.messages.append(IntelligenceMessage(role: .assistant, text: text))
                try update(updated)
            } catch {
                guard generation == requestID else { return }
                sendIssue = Self.issue(for: error)
                sendIssueConversationID = conversationID
            }
            if generation == requestID { finishRequest() }
        }
    }

    func cancel() {
        inFlight?.cancel()
        finishRequest()
    }

    private func savePreferences() {
        let value = IntelligencePreferences(providers: providers, activeProviderID: activeProviderID)
        guard let data = try? JSONEncoder().encode(value) else { return }
        UserDefaults.standard.set(data, forKey: configurationKey)
    }

    private func photoURL(_ id: UUID) -> URL {
        storageURL.deletingLastPathComponent()
            .appending(path: "chat-photos", directoryHint: .isDirectory)
            .appending(path: id.uuidString + ".jpg")
    }

    private func storeOutgoing(_ conversation: IntelligenceConversation, photo: Data?, photoID: UUID?) throws {
        guard let photo, let photoID else {
            try update(conversation)
            return
        }
        let destination = photoURL(photoID)
        do {
            try FileManager.default.createDirectory(
                at: destination.deletingLastPathComponent(), withIntermediateDirectories: true
            )
            try photo.write(to: destination, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            try update(conversation)
        } catch {
            try? FileManager.default.removeItem(at: destination)
            throw IntelligenceIssue.storage
        }
    }

    private func update(_ conversation: IntelligenceConversation) throws {
        guard let index = conversations.firstIndex(where: { $0.id == conversation.id }) else { return }
        var next = conversations
        next[index] = conversation
        try store(next)
    }

    private func store(_ records: [IntelligenceConversation]) throws {
        guard storageIssue == nil else { throw IntelligenceIssue.storage }
        do {
            try FileManager.default.createDirectory(
                at: storageURL.deletingLastPathComponent(), withIntermediateDirectories: true
            )
            let data = try JSONEncoder().encode(records)
            try data.write(to: storageURL, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            conversations = records
        } catch {
            throw IntelligenceIssue.storage
        }
    }

    private func finishRequest() {
        generation = nil
        sendingConversationID = nil
        inFlight = nil
    }

    private static func issue(for error: Error) -> IntelligenceIssue {
        if let issue = error as? IntelligenceIssue { return issue }
        if let error = error as? IntelligenceServiceError {
            switch error {
            case .rejected(let status): return .provider(status)
            case .invalidReply: return .blankReply
            case .invalidPhoto: return .photo
            default: return .settings
            }
        }
        return .network
    }
}
