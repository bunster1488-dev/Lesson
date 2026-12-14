import Foundation

public struct StudyMaterial: Codable, Equatable, Identifiable, Sendable {
    public enum Kind: String, Codable, Sendable {
        case pdf, text
    }

    public let id: UUID
    public var title: String
    public let kind: Kind
    public var note: String
    public var lastPage: Int
    public var bookmarkedPages: [Int]

    public init(title: String, kind: Kind, note: String = "") {
        id = UUID()
        self.title = title
        self.kind = kind
        self.note = note
        lastPage = 0
        bookmarkedPages = []
    }

    public var filename: String { id.uuidString + "." + kind.rawValue }

    public mutating func toggleBookmark(_ page: Int) {
        guard page >= 0 else { return }
        if bookmarkedPages.contains(page) {
            bookmarkedPages.removeAll { $0 == page }
        } else {
            bookmarkedPages.append(page)
            bookmarkedPages.sort()
        }
    }
}
