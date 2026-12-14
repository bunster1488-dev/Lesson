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

/// PDFKit uses zero-based indices, but homework can refer to a book's own page labels.
public enum TextbookPage {
    public static func index(for input: String, pageCount: Int, labelAt: (Int) -> String?) -> Int? {
        guard pageCount > 0, let requested = clean(input) else { return nil }
        let number = Int(requested)
        if let number, number < 1 { return nil }
        let ordinal = number.flatMap { $0 <= pageCount ? $0 - 1 : nil }
        func matches(_ index: Int) -> Bool {
            guard let label = clean(labelAt(index)) else { return false }
            if label == requested { return true }
            // A reference to page 2 may be printed as "002" after a cover and preface.
            if let number { return Int(label) == number }
            return false
        }
        if let ordinal, matches(ordinal) { return ordinal }
        return (0..<pageCount).first(where: matches) ?? ordinal
    }

    /// Keep the physical location in the citation when labels differ or repeat.
    public static func reference(at index: Int, label: String?) -> String {
        let position = String(index + 1)
        guard let label = clean(label), label != position else { return position }
        return "\(label) (PDF \(position))"
    }

    private static func clean(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let label = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !label.isEmpty, label.count <= 48,
              label.rangeOfCharacter(from: .controlCharacters) == nil else { return nil }
        return label
    }
}
