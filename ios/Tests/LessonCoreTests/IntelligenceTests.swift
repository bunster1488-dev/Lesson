import Foundation
@testable import LessonCore
import XCTest

final class IntelligenceTests: XCTestCase {
    func testProviderBuildsChatEndpointAndRefusesCredentialsInURL() throws {
        let compatible = IntelligenceProvider(name: "OpenRouter", endpoint: "https://openrouter.ai/api/v1/", model: "demo")
        XCTAssertEqual(try compatible.chatURL().absoluteString, "https://openrouter.ai/api/v1/chat/completions")

        let exact = IntelligenceProvider(name: "OpenAI", endpoint: "https://api.openai.com/v1/chat/completions", model: "example")
        XCTAssertEqual(try exact.chatURL().absoluteString, exact.endpoint)

        for value in ["http://example.org/api", "https://key@example.org/api",
                      "https://example.org/api?key=hidden", "https://example.org/api#token"] {
            let draft = IntelligenceProvider(name: "Remote", endpoint: value, model: "example")
            XCTAssertThrowsError(try draft.chatURL()) { error in
                XCTAssertEqual(error as? IntelligenceServiceError, .invalidEndpoint)
            }
        }
    }

    func testCompletionRequestLimitsContextAndDoesNotPutKeyInPayload() throws {
        let provider = IntelligenceProvider(name: "OpenRouter", endpoint: "https://openrouter.ai/api/v1", model: "example")
        var messages = Array(repeating: IntelligenceMessage(role: .assistant, text: "Older answer"), count: 30)
        messages[0] = IntelligenceMessage(role: .assistant, text: "Out of history window")
        messages.append(IntelligenceMessage(role: .user, text: "Подскажи первый шаг."))
        let context = IntelligenceStudyContext(taskID: UUID(), subject: "Математика", task: "Упростить (2x + 1)²")
        let service = IntelligenceChatService()
        let request = try service.request(provider: provider, key: "credential-for-test", messages: messages,
                                          language: "Russian", context: context)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer credential-for-test")
        let body = try XCTUnwrap(request.httpBody)
        XCTAssertFalse(String(decoding: body, as: UTF8.self).contains("credential-for-test"))
        let root = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
        XCTAssertEqual(root["model"] as? String, "example")
        XCTAssertEqual(root["stream"] as? Bool, false)
        let wire = try XCTUnwrap(root["messages"] as? [[String: String]])
        XCTAssertEqual(wire.count, 26)
        XCTAssertEqual(wire.first?["role"], "system")
        XCTAssertTrue(wire[1]["content"]?.contains(context.task) ?? false)
        XCTAssertEqual(wire.last?["content"], "Подскажи первый шаг.")
        XCTAssertFalse(wire.contains { $0["content"] == "Out of history window" })
    }

    func testPhotoIsSentAsJpegInLatestUserMessageOnly() throws {
        let service = IntelligenceChatService()
        let provider = IntelligenceProvider(name: "Provider", endpoint: "https://example.org/v1", model: "vision")
        let messages = [
            IntelligenceMessage(role: .user, text: "Previous photo", photoID: UUID()),
            IntelligenceMessage(role: .assistant, text: "Previous answer"),
            IntelligenceMessage(role: .user, text: "Explain this photo", photoID: UUID())
        ]
        let photo = Data([0xff, 0xd8, 0xff, 0xd9])
        let request = try service.request(provider: provider, key: "key", messages: messages,
                                          language: "English", context: nil, photo: photo)
        let body = try XCTUnwrap(request.httpBody)
        let root = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
        let wire = try XCTUnwrap(root["messages"] as? [[String: Any]])
        XCTAssertEqual(wire[1]["content"] as? String, "Previous photo")
        let parts = try XCTUnwrap(wire.last?["content"] as? [[String: Any]])
        XCTAssertEqual(parts.first?["text"] as? String, "Explain this photo")
        XCTAssertEqual(parts.last?["type"] as? String, "image_url")
        let imageURL = try XCTUnwrap(parts.last?["image_url"] as? [String: String])
        XCTAssertEqual(imageURL["url"], "data:image/jpeg;base64," + photo.base64EncodedString())
        XCTAssertThrowsError(try service.request(provider: provider, key: "key", messages: messages,
                                                 language: "English", context: nil, photo: Data([0, 1, 2]))) {
            XCTAssertEqual($0 as? IntelligenceServiceError, .invalidPhoto)
        }
    }

    func testTextbookContextPreservesReferenceAndAcceptsSavedOlderChats() throws {
        let legacy = IntelligenceStudyContext(taskID: UUID(), subject: "Biology", task: "Read the chapter")
        let legacyData = try JSONEncoder().encode(legacy)
        XCTAssertNil(try JSONDecoder().decode(IntelligenceStudyContext.self, from: legacyData).sourceReference)
        let reference = "Biology · p. 55"
        let context = IntelligenceStudyContext(taskID: UUID(), subject: "Biology",
                                               task: "Arthropods have jointed appendages.", sourceReference: reference)
        let provider = IntelligenceProvider(name: "Provider", endpoint: "https://example.org/v1", model: "vision")
        let request = try IntelligenceChatService().request(
            provider: provider, key: "", messages: [IntelligenceMessage(role: .user, text: "Explain this page")],
            language: "English", context: context
        )
        let root = try XCTUnwrap(JSONSerialization.jsonObject(with: XCTUnwrap(request.httpBody)) as? [String: Any])
        let wire = try XCTUnwrap(root["messages"] as? [[String: String]])
        XCTAssertTrue(wire.first?["content"]?.contains("cite the provided reference") ?? false)
        XCTAssertTrue(wire[1]["content"]?.contains(reference) ?? false)
        XCTAssertTrue(wire[1]["content"]?.contains(context.task) ?? false)
        XCTAssertEqual(wire.last?["content"], "Explain this page")
    }

    func testReplyDistinguishesHTTPErrorAndMissingText() throws {
        let service = IntelligenceChatService()
        let response = Data(#"{"choices":[{"message":{"content":" Start by multiplying each term. "}}]}"#.utf8)
        XCTAssertEqual(try service.responseText(data: response, status: 200), "Start by multiplying each term.")
        XCTAssertThrowsError(try service.responseText(data: response, status: 429)) {
            XCTAssertEqual($0 as? IntelligenceServiceError, .rejected(429))
        }
        let refusal = Data(#"{"choices":[{"message":{"content":null}}]}"#.utf8)
        XCTAssertThrowsError(try service.responseText(data: refusal, status: 200)) {
            XCTAssertEqual($0 as? IntelligenceServiceError, .invalidReply)
        }
    }

    func testStudyQueuePersistsTimerAndPausesOnSwitch() throws {
        var queue = IntelligenceStudyQueue()
        let now = Date(timeIntervalSince1970: 10_000)
        XCTAssertTrue(queue.add(title: "Problem 2", subject: "Math", minutes: 1))
        XCTAssertFalse(queue.add(title: " Problem 2 ", subject: "Math"))
        XCTAssertTrue(queue.add(title: "Read chapter", subject: "Biology", minutes: 20))
        let first = queue.tasks[0].id
        let second = queue.tasks[1].id
        XCTAssertEqual(queue.tasks[0].minutes, 5)

        queue.resume(first, at: now)
        queue.resume(second, at: now.addingTimeInterval(105))
        let restored = try JSONDecoder().decode(
            IntelligenceStudyQueue.self, from: JSONEncoder().encode(queue)
        )
        XCTAssertEqual(restored, queue)
        XCTAssertNil(restored.tasks[0].startedAt)
        XCTAssertEqual(restored.tasks[0].elapsedBeforeResume, 105)
        XCTAssertEqual(restored.tasks[1].elapsed(at: now.addingTimeInterval(150)), 45)
        queue.finish(second, at: now.addingTimeInterval(160))
        queue.resume(second, at: now.addingTimeInterval(190))
        XCTAssertNil(queue.tasks[1].startedAt)
        XCTAssertEqual(queue.tasks[1].elapsedBeforeResume, 55)
    }
}
