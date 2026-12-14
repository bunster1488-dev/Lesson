import Foundation

public struct DiaryOCRCell: Sendable {
    public var text: String
    public var x: Double
    public var y: Double
    public var height: Double
    public var redInk: Bool

    public init(text: String, x: Double, y: Double, height: Double, redInk: Bool = false) {
        self.text = text
        self.x = x
        self.y = y
        self.height = height
        self.redInk = redInk
    }
}

public struct DiaryReadingRow: Equatable, Identifiable, Sendable {
    public let id: UUID
    public var subjectID: Int64?
    public var assignment: String
    public var grade: String
    public var maximum: Double
    public var date: Date?
    public var source: String
    public var selected: Bool

    public init(subjectID: Int64? = nil, assignment: String = "", grade: String = "", maximum: Double = 10,
                date: Date? = nil, source: String = "", selected: Bool = true) {
        id = UUID()
        self.subjectID = subjectID
        self.assignment = assignment
        self.grade = grade
        self.maximum = maximum
        self.date = date
        self.source = source
        self.selected = selected
    }

    public var gradeValue: Double? {
        guard let value = Double(grade.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: ",", with: ".")), value.isFinite, value >= 0, value <= maximum else { return nil }
        return value
    }
}

public enum DiaryReading {
    public static func inferDate(_ text: String, reference: Date, calendar: Calendar = .current) -> Date? {
        let source = normalized(text)
        let first = source.split(whereSeparator: { !$0.isLetter }).first.map(String.init)
        let dateText = first.map { isWeekday($0) && source.hasPrefix($0)
            ? String(source.dropFirst($0.count)).trimmingCharacters(in: separators) : source } ?? source
        let referenceYear = calendar.component(.year, from: reference)
        if let fields = captures(#"^\s*(?:дата|data|date)?\s*(\d{1,2})[./-](\d{1,2})(?:[./-](\d{4}|\d{2}))?\s*$"#, in: dateText),
           let day = Int(fields[0]), let month = Int(fields[1]) {
            let raw = Int(fields[2])
            let year = raw.map { $0 < 100 ? referenceYear / 100 * 100 + $0 : $0 } ?? referenceYear
            return date(day: day, month: month, year: year, calendar: calendar)
        }
        let words = source.split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init)
        guard let index = words.firstIndex(where: { monthNumber($0) != nil }),
              let month = monthNumber(words[index]) else { return nil }
        let adjacent = [index - 1, index + 1]
        guard let day = adjacent.compactMap({ words.indices.contains($0) ? Int(words[$0]) : nil })
            .first(where: { (1...31).contains($0) }) else { return nil }
        let year = words.compactMap(Int.init).first(where: { (1900...2200).contains($0) }) ?? referenceYear
        return date(day: day, month: month, year: year, calendar: calendar)
    }

    public static func matchSubject(_ text: String, in subjects: [PlannerSubject]) -> (
        subject: PlannerSubject, remainder: String
    )? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let candidates = subjects.map { ($0, normalized($0.name)) }.sorted { $0.1.count > $1.1.count }
        let source = normalized(trimmed)
        for (subject, name) in candidates where !name.isEmpty && source.hasPrefix(name) {
            let tail = source.dropFirst(name.count)
            if tail.first?.isLetter != true && tail.first?.isNumber != true {
                return (subject, String(trimmed.dropFirst(name.count)).trimmingCharacters(in: separators))
            }
        }
        guard let token = trimmed.split(whereSeparator: { !$0.isLetter }).first, token.count >= 2 else { return nil }
        let prefix = normalized(String(token))
        let matching = candidates.filter { _, name in
            let canonical = aliases.first { $0.contains(prefix) }
            return name.hasPrefix(prefix) || canonical?.contains(where: { name.hasPrefix($0) }) == true
        }
        guard matching.count == 1 else { return nil }
        return (matching[0].0, String(trimmed.dropFirst(token.count)).trimmingCharacters(in: separators))
    }

    public static func makeRows(from cells: [DiaryOCRCell], subjects: [PlannerSubject], timetable: PlannerTimetable,
                                reference: Date = .now, calendar: Calendar = .current) -> [DiaryReadingRow] {
        let sorted = cells.filter { !$0.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }.sorted { $0.y < $1.y }
        var lines: [[DiaryOCRCell]] = []
        for cell in sorted {
            if let first = lines.last?.first, abs(first.y - cell.y) <= min(max(first.height, cell.height) / 2, 0.018) {
                lines[lines.count - 1].append(cell)
            } else {
                lines.append([cell])
            }
        }

        var result: [DiaryReadingRow] = []
        var currentDate: Date?
        var currentMonth: Int?
        var positions: [Column: Double] = [:]
        for unsortedLine in lines {
            let line = unsortedLine.sorted { $0.x < $1.x }
            let source = line.map(\.text).joined(separator: " ")
            let headingCells = line.compactMap { cell in column(cell.text).map { ($0, cell.x) } }
            if !headingCells.isEmpty {
                for (kind, x) in headingCells { positions[kind] = x }
                continue
            }
            let words = normalized(source).split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init)
            if let month = words.compactMap(monthNumber).first { currentMonth = month }
            if let date = inferDate(source, reference: reference, calendar: calendar) {
                currentDate = date
                continue
            }
            if words.contains(where: isWeekday) {
                if let month = currentMonth, let number = words.compactMap(Int.init).first(where: { (1...31).contains($0) }) {
                    currentDate = date(day: number, month: month, year: calendar.component(.year, from: reference), calendar: calendar)
                } else {
                    currentDate = nil
                }
                continue
            }
            if words.isEmpty || words.contains(where: { monthNumber($0) != nil }) && words.allSatisfy({ monthNumber($0) != nil || Int($0) != nil }) {
                continue
            }

            let rawSubject = line.first { nearestColumn($0.x, positions: positions) == .subject }?.text
            let slot = captures(#"^\s*([1-9]|1[0-9])(?:[.)]|\s)"#, in: source).flatMap { Int($0[0]) }
            let clean = source.replacingOccurrences(of: #"^\s*[0-9]{1,2}\s*[.)]?\s+"#, with: "", options: .regularExpression)
            let matched = matchSubject(rawSubject ?? clean, in: subjects)
            let scheduled: PlannerSubject? = currentDate.flatMap { day in
                guard let slot else { return nil }
                let epochDay = PlannerDate.epochDay(for: day, timeZone: calendar.timeZone)
                return timetable.lessons(on: epochDay).first { $0.slot == slot }?.subject
            }
            let grades = line.filter {
                $0.redInk || nearestColumn($0.x, positions: positions) == .grade
            }.compactMap { gradeToken($0.text) }

            let assignmentColumn = line.filter { nearestColumn($0.x, positions: positions) == .assignment }
                .map(\.text).joined(separator: " ")
            let fallbackText = matched?.remainder ?? (scheduled == nil ? "" : clean)
            let assignment = assignmentColumn.isEmpty ? fallbackText : assignmentColumn
            guard !assignment.isEmpty || !grades.isEmpty else { continue }
            result.append(DiaryReadingRow(subjectID: scheduled?.id ?? matched?.subject.id, assignment: assignment,
                                           grade: grades.first ?? "", date: currentDate, source: source))
        }
        return result
    }

    private enum Column { case subject, assignment, grade, ignored }

    private static let aliases = [
        ["рум", "румын", "ром", "rom", "romana", "limba romana", "limbaromana"],
        ["мат", "матем", "математика", "mat", "matem", "matematica", "math", "mathematics"],
        ["гео", "геогр", "география", "geo", "geografie", "geography"],
        ["био", "биол", "биология", "bio", "biologie", "biology"],
        ["ист", "история", "ist", "istorie", "history"],
        ["хим", "химия", "chim", "chimie", "chemistry"],
        ["физ", "физика", "fiz", "fizica", "physics"],
        ["англ", "англий", "engl", "engleza", "english"]
    ]

    private static let months: [[String]] = [
        ["январь", "января", "янв", "ianuarie", "january", "jan"],
        ["февраль", "февраля", "фев", "februarie", "february", "feb"],
        ["март", "марта", "мар", "martie", "march", "mar"],
        ["апрель", "апреля", "апр", "aprilie", "april", "apr"],
        ["май", "мая", "mai", "may"], ["июнь", "июня", "iunie", "june", "jun"],
        ["июль", "июля", "iulie", "july", "jul"],
        ["август", "августа", "авг", "august", "aug"],
        ["сентябрь", "сентября", "сен", "septembrie", "september", "sep"],
        ["октябрь", "октября", "окт", "octombrie", "october", "oct"],
        ["ноябрь", "ноября", "ноя", "noiembrie", "november", "nov"],
        ["декабрь", "декабря", "дек", "decembrie", "december", "dec"]
    ]
    private static let weekdays: Set<String> = [
        "понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье",
        "пн", "вт", "ср", "чт", "пт", "сб", "вс",
        "luni", "marti", "miercuri", "joi", "vineri", "sambata", "duminica",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"
    ]

    private static let separators = CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: ".:–—-"))

    private static func normalized(_ input: String) -> String {
        input.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "en_US_POSIX"))
    }

    public static func isCalendarMargin(_ text: String) -> Bool {
        let words = normalized(text).split(whereSeparator: { !$0.isLetter }).map(String.init)
        return !words.isEmpty && words.allSatisfy { isWeekday($0) || monthNumber($0) != nil }
    }

    private static func isWeekday(_ token: String) -> Bool { weekdays.contains(token) }
    private static func monthNumber(_ token: String) -> Int? {
        months.firstIndex { matches in matches.contains { normalized($0) == token } }.map { $0 + 1 }
    }

    private static func date(day: Int, month: Int, year: Int, calendar: Calendar) -> Date? {
        let components = DateComponents(year: year, month: month, day: day, hour: 12)
        guard let result = calendar.date(from: components),
              calendar.component(.day, from: result) == day,
              calendar.component(.month, from: result) == month else { return nil }
        return result
    }

    private static func column(_ text: String) -> Column? {
        switch normalized(text).trimmingCharacters(in: separators) {
        case "предмет", "предметы", "дисциплина", "disciplina", "subject", "subjects": .subject
        case "домашнее задание", "домашнее", "задание", "tema", "tema pentru acasa", "homework": .assignment
        case "оценка", "оценки", "nota", "note", "grade", "mark": .grade
        case "подпись", "подпись преподавателя", "день отсутствия", "опоздание", "semnatura", "absenta",
             "intarziere", "signature", "absence", "late": .ignored
        default: nil
        }
    }

    private static func nearestColumn(_ x: Double, positions: [Column: Double]) -> Column? {
        guard let nearest = positions.min(by: { abs(x - $0.value) < abs(x - $1.value) }),
              abs(x - nearest.value) < 0.15 else { return nil }
        return nearest.key
    }

    private static func gradeToken(_ text: String) -> String? {
        let value = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard value.range(of: #"^[0-9]{1,3}(?:[.,][0-9]{1,2})?$"#, options: .regularExpression) != nil,
              let number = Double(value.replacingOccurrences(of: ",", with: ".")), number <= 100 else { return nil }
        return value
    }

    private static func captures(_ pattern: String, in value: String) -> [String]? {
        guard let expression = try? NSRegularExpression(pattern: pattern),
              let match = expression.firstMatch(in: value, range: NSRange(value.startIndex..., in: value)) else { return nil }
        return (1..<match.numberOfRanges).map { index in
            Range(match.range(at: index), in: value).map { String(value[$0]) } ?? ""
        }
    }
}
