import Foundation

public struct StudyDeck: Codable, Equatable, Identifiable, Sendable {
    public let id: UUID
    public var name: String

    fileprivate init(id: UUID = UUID(), name: String) {
        self.id = id
        self.name = name
    }
}

public enum StudyRating: Int, CaseIterable, Identifiable, Sendable {
    case again = 1, hard, good, easy

    public var id: Int { rawValue }
}

public struct StudyCard: Codable, Equatable, Identifiable, Sendable {
    public let id: UUID
    public let deckID: UUID
    public var front: String
    public var back: String
    public private(set) var dueDay: Int
    public private(set) var interval: Int = 0
    public private(set) var reviewCount: Int = 0
    public private(set) var lapseCount: Int = 0
    private var stability: Double = 0
    private var difficulty: Double = 0
    private var lastDay: Int = 0

    fileprivate init(deckID: UUID, front: String, back: String, dueDay: Int) {
        id = UUID()
        self.deckID = deckID
        self.front = front
        self.back = back
        self.dueDay = dueDay
    }

    public static func localDay(_ date: Date = .now, calendar: Calendar = .current) -> Int {
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        let components = gregorian.dateComponents([.year, .month, .day], from: date)
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(secondsFromGMT: 0)!
        return Int((utc.date(from: components) ?? date).timeIntervalSince1970 / 86_400)
    }

    // Same FSRS-6 weights and 90% desired retention as Lesson Android.
    private static let weights = [
        0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001,
        1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014,
        1.8729, 0.5425, 0.0912, 0.0658, 0.1542
    ]

    fileprivate mutating func review(on day: Int, rating: StudyRating) {
        let weights = Self.weights
        let grade = Double(rating.rawValue)
        let previousStability = stability > 0 ? stability : Double(max(interval, 1))
        let previousDifficulty = (1...10).contains(difficulty) ? difficulty : initialDifficulty(3)
        let previousDay = stability > 0 ? lastDay : dueDay - interval
        let elapsed = Double(max(day - previousDay, 0))
        let factor = pow(0.9, -1 / weights[20]) - 1
        let retrievability = pow(1 + factor * elapsed / previousStability, -weights[20])
        let newStability: Double
        if reviewCount == 0 {
            newStability = weights[rating.rawValue - 1]
        } else if day == previousDay {
            let multiplier = exp(weights[17] * (grade - 3 + weights[18])) * pow(previousStability, -weights[19])
            newStability = previousStability * (rating == .again ? multiplier : max(1, multiplier))
        } else if rating == .again {
            let recallLoss = exp(weights[14] * (1 - retrievability))
            let longTerm = weights[11] * pow(previousDifficulty, -weights[12])
                * (pow(previousStability + 1, weights[13]) - 1) * recallLoss
            newStability = min(longTerm, previousStability / exp(weights[17] * weights[18]))
        } else {
            let gradeMultiplier = rating == .hard ? weights[15] : rating == .easy ? weights[16] : 1
            let gain = exp(weights[8]) * (11 - previousDifficulty) * pow(previousStability, -weights[9])
                * (exp(weights[10] * (1 - retrievability)) - 1) * gradeMultiplier
            newStability = previousStability * (1 + gain)
        }

        if reviewCount == 0 {
            difficulty = initialDifficulty(grade)
        } else {
            let delta = -weights[6] * (grade - 3) * (10 - previousDifficulty) / 9
            difficulty = min(10, max(1, weights[7] * initialDifficulty(4) + (1 - weights[7]) * (previousDifficulty + delta)))
        }
        stability = min(100_000, max(0.001, newStability))
        interval = min(3_650, max(1, Int(stability.rounded())))
        dueDay = day + (rating == .again ? 0 : interval)
        lastDay = day
        reviewCount += 1
        if rating == .again { lapseCount += 1 }
    }

    private func initialDifficulty(_ grade: Double) -> Double {
        min(10, max(1, Self.weights[4] - exp(Self.weights[5] * (grade - 1)) + 1))
    }
}

public struct StudyCards: Codable, Equatable, Sendable {
    public private(set) var decks: [StudyDeck] = []
    public private(set) var cards: [StudyCard] = []

    public init() {}

    public mutating func saveDeck(id: UUID? = nil, name: String) throws -> UUID {
        let name = try validatedText(name, maxLength: 200)
        if let id {
            guard let index = decks.firstIndex(where: { $0.id == id }) else { throw EditError.missing }
            decks[index].name = name
            return id
        }
        let deck = StudyDeck(name: name)
        decks.append(deck)
        return deck.id
    }

    @discardableResult
    public mutating func saveCard(id: UUID? = nil, deckID: UUID, front: String, back: String, today: Int) throws -> UUID {
        guard decks.contains(where: { $0.id == deckID }) else { throw EditError.missing }
        let front = try validatedText(front, maxLength: 4_000)
        let back = try validatedText(back, maxLength: 4_000)
        if let id {
            guard let index = cards.firstIndex(where: { $0.id == id && $0.deckID == deckID }) else { throw EditError.missing }
            cards[index].front = front
            cards[index].back = back
            return id
        }
        let card = StudyCard(deckID: deckID, front: front, back: back, dueDay: today)
        cards.append(card)
        return card.id
    }

    public mutating func deleteDeck(_ id: UUID) {
        decks.removeAll { $0.id == id }
        cards.removeAll { $0.deckID == id }
    }

    public mutating func deleteCard(_ id: UUID) {
        cards.removeAll { $0.id == id }
    }

    public func dueCards(deckID: UUID? = nil, on day: Int) -> [StudyCard] {
        cards.filter { (deckID == nil || $0.deckID == deckID) && $0.dueDay <= day }
            .sorted { ($0.dueDay, $0.id.uuidString) < ($1.dueDay, $1.id.uuidString) }
    }

    public mutating func review(_ card: StudyCard, on day: Int, rating: StudyRating) throws {
        guard let index = cards.firstIndex(where: { $0.id == card.id && $0.dueDay <= day }),
              cards[index].reviewCount == card.reviewCount
        else { throw EditError.missing }
        cards[index].review(on: day, rating: rating)
    }

    public enum EditError: Error, Equatable {
        case emptyText, tooLong, missing
    }

    private func validatedText(_ text: String, maxLength: Int) throws -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { throw EditError.emptyText }
        guard trimmed.count <= maxLength else { throw EditError.tooLong }
        return trimmed
    }
}
