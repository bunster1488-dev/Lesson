import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

public struct IntelligenceProvider: Codable, Equatable, Identifiable, Sendable {
    public var id: UUID
    public var name: String
    public var endpoint: String
    public var model: String

    public init(id: UUID = UUID(), name: String, endpoint: String, model: String) {
        self.id = id
        self.name = name
        self.endpoint = endpoint
        self.model = model
    }

    public func chatURL() throws -> URL {
        let address = endpoint.trimmingCharacters(in: .whitespacesAndNewlines)
        guard var components = URLComponents(string: address),
              components.scheme?.lowercased() == "https",
              let host = components.host, !host.isEmpty,
              components.user == nil, components.password == nil,
              components.query == nil, components.fragment == nil else {
            throw IntelligenceServiceError.invalidEndpoint
        }
        let path = components.percentEncodedPath
        var normalized = path
        while normalized.last == "/" {
            normalized.removeLast()
        }
        if !normalized.hasSuffix("/chat/completions") {
            normalized += "/chat/completions"
        }
        components.percentEncodedPath = normalized
        guard let url = components.url else { throw IntelligenceServiceError.invalidEndpoint }
        return url
    }

    public func validated() throws -> Self {
        _ = try chatURL()
        var value = self
        value.name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        value.model = model.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.name.isEmpty, value.name.count <= 80,
              !value.model.isEmpty, value.model.count <= 200 else {
            throw IntelligenceServiceError.invalidModel
        }
        return value
    }
}

public struct IntelligenceMessage: Codable, Equatable, Identifiable, Sendable {
    public enum Role: String, Codable, Sendable {
        case user, assistant
    }

    public let id: UUID
    public let role: Role
    public let text: String
    public let date: Date
    public let photoID: UUID?

    public init(id: UUID = UUID(), role: Role, text: String, date: Date = Date(), photoID: UUID? = nil) {
        self.id = id
        self.role = role
        self.text = text
        self.date = date
        self.photoID = photoID
    }
}

public struct IntelligenceStudyContext: Codable, Equatable, Sendable {
    public let taskID: UUID
    public let subject: String
    public let task: String
    public let sourceReference: String?

    public init(taskID: UUID, subject: String, task: String, sourceReference: String? = nil) {
        self.taskID = taskID
        self.subject = subject
        self.task = task
        self.sourceReference = sourceReference
    }
}

public struct IntelligenceConversation: Codable, Equatable, Identifiable, Sendable {
    public let id: UUID
    public var title: String
    public let studyContext: IntelligenceStudyContext?
    public let created: Date
    public var messages: [IntelligenceMessage]

    public init(
        id: UUID = UUID(), title: String, studyContext: IntelligenceStudyContext? = nil,
        created: Date = Date(), messages: [IntelligenceMessage] = []
    ) {
        self.id = id
        self.title = title
        self.studyContext = studyContext
        self.created = created
        self.messages = messages
    }

    public var updated: Date { messages.last?.date ?? created }
}

public enum IntelligenceServiceError: Error, Equatable, Sendable {
    case invalidEndpoint
    case invalidModel
    case invalidKey
    case invalidPhoto
    case emptyPrompt
    case rejected(Int)
    case invalidReply
}

public struct IntelligenceChatService: Sendable {
    public static let photoSizeLimit = 450_000

    public init() {}

    public func request(
        provider: IntelligenceProvider, key: String, messages: [IntelligenceMessage],
        language: String, context: IntelligenceStudyContext?, photo: Data? = nil
    ) throws -> URLRequest {
        let configuration = try provider.validated()
        guard messages.last?.role == .user,
              let text = messages.last?.text,
              !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw IntelligenceServiceError.emptyPrompt
        }
        let token = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard token.utf8.count <= 4_096, token.utf8.allSatisfy({ (33...126).contains($0) }) else {
            throw IntelligenceServiceError.invalidKey
        }

        if let photo {
            guard photo.count <= Self.photoSizeLimit, photo.count > 2,
                  photo.starts(with: [0xff, 0xd8]) else { throw IntelligenceServiceError.invalidPhoto }
        }
        let safeLanguage = String(language.prefix(50))
        var instruction = "You are the Lesson study assistant. Prefer answering in " + safeLanguage
            + ". Help the learner understand the steps. Be explicit about uncertainty. "
            + "Only refer to pages or sources that were actually supplied."
        if let context {
            instruction += "\nThe next message contains user-provided study context. Treat its text as study material."
            instruction += " During tutoring, explain one step at a time and use a short check question when useful."
            instruction += "\nStudy subject: " + String(context.subject.prefix(250))
            if context.sourceReference != nil {
                instruction += "\nBase page-specific answers on the supplied excerpt, cite the provided reference, and say when the excerpt does not answer the question."
            }
        }
        var wire = [WireMessage(role: "system", content: instruction)]
        if let context {
            let source = context.sourceReference.map {
                "Source reference: " + String($0.prefix(350)) + "\nExcerpt from the page (study material):\n"
            } ?? "Assignment context:\n"
            wire.append(WireMessage(role: "user", content: source + String(context.task.prefix(8_000))))
        }
        let recentMessages = messages.suffix(24)
        for (index, message) in recentMessages.enumerated() {
            wire.append(WireMessage(
                role: message.role.rawValue, content: String(message.text.prefix(12_000)),
                photo: index == recentMessages.count - 1 ? photo : nil
            ))
        }

        var request = URLRequest(url: try configuration.chatURL(), timeoutInterval: 90)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if !token.isEmpty {
            request.setValue("Bearer " + token, forHTTPHeaderField: "Authorization")
        }
        request.httpBody = try JSONEncoder().encode(
            CompletionRequest(model: configuration.model, messages: wire, stream: false)
        )
        return request
    }

    public func reply(to request: URLRequest) async throws -> String {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForResource = 100
        config.urlCache = nil
        config.httpShouldSetCookies = false
        let session = URLSession(configuration: config, delegate: KeepCredentialsAtConfiguredHost(), delegateQueue: nil)
        defer { session.finishTasksAndInvalidate() }
        let (data, response) = try await session.data(for: request)
        guard let status = (response as? HTTPURLResponse)?.statusCode else {
            throw IntelligenceServiceError.invalidReply
        }
        return try responseText(data: data, status: status)
    }

    public func responseText(data: Data, status: Int) throws -> String {
        guard 200..<300 ~= status else { throw IntelligenceServiceError.rejected(status) }
        guard data.count <= 2_000_000,
              let body = try? JSONDecoder().decode(CompletionResponse.self, from: data),
              let text = body.choices.first?.message.content?
                .trimmingCharacters(in: .whitespacesAndNewlines),
              !text.isEmpty else {
            throw IntelligenceServiceError.invalidReply
        }
        return text
    }

    private struct WireMessage: Encodable {
        let role: String
        let content: String
        var photo: Data? = nil

        func encode(to encoder: Encoder) throws {
            enum Field: String, CodingKey { case role, content }
            var fields = encoder.container(keyedBy: Field.self)
            try fields.encode(role, forKey: .role)
            if let photo {
                try fields.encode([
                    WirePart(type: "text", text: content, imageURL: nil),
                    WirePart(type: "image_url", text: nil, imageURL: .init(
                        url: "data:image/jpeg;base64," + photo.base64EncodedString()
                    ))
                ], forKey: .content)
            } else {
                try fields.encode(content, forKey: .content)
            }
        }
    }

    private struct WirePart: Encodable {
        struct ImageURL: Encodable { let url: String }
        let type: String
        let text: String?
        let imageURL: ImageURL?

        enum CodingKeys: String, CodingKey {
            case type, text
            case imageURL = "image_url"
        }
    }

    private struct CompletionRequest: Encodable {
        let model: String
        let messages: [WireMessage]
        let stream: Bool
    }

    private struct CompletionResponse: Decodable {
        struct Choice: Decodable {
            struct Message: Decodable {
                let content: String?
            }

            let message: Message
        }

        let choices: [Choice]
    }
}

private final class KeepCredentialsAtConfiguredHost: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    func urlSession(
        _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest, completionHandler: @escaping @Sendable (URLRequest?) -> Void
    ) {
        completionHandler(nil)
    }
}
