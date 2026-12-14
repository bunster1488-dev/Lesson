import Foundation

public enum StudyMath {
    public enum MathError: Error, Equatable {
        case invalidExpression, tooComplex, unsupportedOperation, divisionByZero, outsideRealNumbers
    }

    public struct Result: Equatable, Sendable {
        public enum Outcome: Equatable, Sendable {
            case number(Double), roots([Double]), allRealNumbers, noRealRoots, expression
        }

        public var outcome: Outcome
        public var normalized: String
        public var steps: [String]
        public var graph: Polynomial?
    }

    public struct Polynomial: Equatable, Sendable {
        public let square: Double
        public let linear: Double
        public let constant: Double

        fileprivate init(_ square: Double = 0, _ linear: Double = 0, _ constant: Double = 0) {
            self.square = square
            self.linear = linear
            self.constant = constant
        }

        fileprivate var isConstant: Bool { square == 0 && linear == 0 }

        public func value(at x: Double) -> Double {
            (square * x + linear) * x + constant
        }

        fileprivate func plus(_ value: Polynomial) throws -> Polynomial {
            try Polynomial(square + value.square, linear + value.linear, constant + value.constant).checked()
        }

        fileprivate func scaled(by value: Double) throws -> Polynomial {
            try Polynomial(square * value, linear * value, constant * value).checked()
        }

        fileprivate func multiplied(by value: Polynomial) throws -> Polynomial {
            guard square == 0 || value.square == 0, square * value.linear + linear * value.square == 0
            else { throw MathError.unsupportedOperation }
            return try Polynomial(
                square * value.constant + linear * value.linear + constant * value.square,
                linear * value.constant + constant * value.linear,
                constant * value.constant
            ).checked()
        }

        fileprivate func divided(by value: Polynomial) throws -> Polynomial {
            guard value.isConstant else { throw MathError.unsupportedOperation }
            guard value.constant != 0 else { throw MathError.divisionByZero }
            return try Polynomial(square / value.constant, linear / value.constant, constant / value.constant).checked()
        }

        fileprivate func raised(to exponent: Polynomial) throws -> Polynomial {
            guard exponent.isConstant else { throw MathError.unsupportedOperation }
            if isConstant {
                guard constant != 0 || exponent.constant >= 0 else { throw MathError.divisionByZero }
                return try Polynomial(0, 0, pow(constant, exponent.constant)).checked()
            }
            switch exponent.constant {
            case 0: return Polynomial(0, 0, 1)
            case 1: return self
            case 2: return try multiplied(by: self)
            default: throw MathError.unsupportedOperation
            }
        }

        fileprivate func checked() throws -> Polynomial {
            guard square.isFinite, linear.isFinite, constant.isFinite else { throw MathError.outsideRealNumbers }
            return self
        }

        fileprivate var description: String {
            var terms: [String] = []
            for (coefficient, variable) in [(square, "x²"), (linear, "x"), (constant, "")] where coefficient != 0 {
                let sign = coefficient < 0 ? "−" : terms.isEmpty ? "" : "+"
                let magnitude = !variable.isEmpty && abs(coefficient) == 1 ? "" : StudyMath.format(abs(coefficient))
                terms.append(sign + magnitude + variable)
            }
            return terms.isEmpty ? "0" : terms.joined()
        }
    }

    public static func solve(_ input: String) throws -> Result {
        guard input.count <= 256 else { throw MathError.tooComplex }
        let normalized = try normalize(input)
        let pieces = normalized.split(separator: "=", omittingEmptySubsequences: false)
        guard (1...2).contains(pieces.count) else { throw MathError.invalidExpression }

        if pieces.count == 2 && pieces[0] == "y" {
            var parser = Parser(pieces[1])
            let graph = try parser.parse()
            return Result(outcome: .expression, normalized: normalized, steps: ["y = " + graph.description], graph: graph)
        }

        var parser = Parser(pieces[0])
        let left = try parser.parse()
        guard pieces.count == 2 else {
            let outcome: Result.Outcome = left.isConstant ? .number(left.constant) : .expression
            return Result(outcome: outcome, normalized: normalized, steps: [left.description], graph: left.isConstant ? nil : left)
        }

        var rightParser = Parser(pieces[1])
        let equation = try left.plus(rightParser.parse().scaled(by: -1))
        var steps = [normalized, equation.description + " = 0"]
        let a = equation.square
        let b = equation.linear
        let c = equation.constant
        let outcome: Result.Outcome
        if a == 0 && b == 0 {
            outcome = c == 0 ? .allRealNumbers : .noRealRoots
        } else if a == 0 {
            let root = try Polynomial(0, 0, -c / b).checked().constant
            steps.append("x = (" + format(-c) + ") / (" + format(b) + ")")
            outcome = .roots([root])
        } else {
            let scale = max(abs(a), abs(b), abs(c))
            let scaledA = a / scale
            let scaledB = b / scale
            let scaledC = c / scale
            let square = scaledB * scaledB
            let product = 4 * scaledA * scaledC
            let raw = square - product
            let discriminant = abs(raw) <= max(square, abs(product)) * 8 * Double.ulpOfOne ? 0 : raw
            steps.append("Δ = b² − 4ac")
            if discriminant < 0 {
                steps.append("Δ < 0")
                outcome = .noRealRoots
            } else if discriminant == 0 {
                steps.append("x = −b / (2a)")
                let root = try Polynomial(0, 0, -scaledB / (2 * scaledA)).checked().constant
                outcome = .roots([root])
            } else {
                steps.append("x = (−b ± √Δ) / (2a)")
                let q = -0.5 * (scaledB + (scaledB >= 0 ? 1 : -1) * sqrt(discriminant))
                let roots = [q / scaledA, scaledC / q]
                guard roots.allSatisfy(\.isFinite) else { throw MathError.outsideRealNumbers }
                outcome = .roots(roots.sorted())
            }
        }
        return Result(outcome: outcome, normalized: normalized, steps: steps, graph: equation.isConstant ? nil : equation)
    }

    public static func format(_ value: Double) -> String {
        if value == 0 { return "0" }
        if abs(value) >= 0.01, abs(value) < 1_000_000, value.rounded() != value {
            for denominator in 2...100 {
                let candidate = (value * Double(denominator)).rounded()
                if abs(value - candidate / Double(denominator)) < 1e-12 * abs(value) {
                    return "\(Int(candidate))/\(denominator)"
                }
            }
        }
        return String(format: "%.12g", locale: Locale(identifier: "en_US_POSIX"), value)
    }

    private static func normalize(_ input: String) throws -> String {
        let tokens = input.split(whereSeparator: \.isWhitespace)
        for (left, right) in zip(tokens, tokens.dropFirst()) {
            if let tail = left.last, let head = right.first,
               (tail.isNumber || tail == "." || tail == ","),
               (head.isNumber || head == "." || head == ",") {
                throw MathError.invalidExpression
            }
        }
        return input.lowercased()
            .replacingOccurrences(of: "−", with: "-")
            .replacingOccurrences(of: "×", with: "*")
            .replacingOccurrences(of: "·", with: "*")
            .replacingOccurrences(of: "÷", with: "/")
            .replacingOccurrences(of: "²", with: "^2")
            .replacingOccurrences(of: "³", with: "^3")
            .replacingOccurrences(of: "√(", with: "sqrt(")
            .replacingOccurrences(of: ",", with: ".")
            .replacingOccurrences(of: "х", with: "x")
            .filter { !$0.isWhitespace }
    }

    private struct Parser {
        let chars: [Character]
        var index = 0

        init(_ text: Substring) { chars = Array(text) }

        var peek: Character? { index < chars.count ? chars[index] : nil }

        mutating func take(_ token: Character) -> Bool {
            guard peek == token else { return false }
            index += 1
            return true
        }

        mutating func parse() throws -> Polynomial {
            let value = try sum()
            guard peek == nil else { throw MathError.invalidExpression }
            return value
        }

        mutating func sum() throws -> Polynomial {
            var value = try product()
            while true {
                if take("+") {
                    value = try value.plus(product())
                } else if take("-") {
                    value = try value.plus(product().scaled(by: -1))
                } else {
                    return value
                }
            }
        }

        mutating func product() throws -> Polynomial {
            var value = try sign()
            while true {
                if take("/") {
                    value = try value.divided(by: sign())
                } else if take("*") || peek == "(" || peek?.isLetter == true {
                    value = try value.multiplied(by: sign())
                } else {
                    return value
                }
            }
        }

        mutating func sign() throws -> Polynomial {
            if take("-") { return try sign().scaled(by: -1) }
            if take("+") { return try sign() }
            let value = try atom()
            if take("^") { return try value.raised(to: sign()) }
            return value
        }

        mutating func atom() throws -> Polynomial {
            if take("(") {
                let value = try sum()
                guard take(")") else { throw MathError.invalidExpression }
                return value
            }
            guard let first = peek else { throw MathError.invalidExpression }
            if first.isLetter {
                if take("x") { return Polynomial(0, 1, 0) }
                let start = index
                while peek?.isLetter == true { index += 1 }
                let name = String(chars[start..<index])
                if name == "pi" || name == "π" { return Polynomial(0, 0, .pi) }
                if name == "e" { return Polynomial(0, 0, exp(1)) }
                guard take("(") else { throw MathError.invalidExpression }
                let value = try sum()
                guard take(")") else { throw MathError.invalidExpression }
                guard value.isConstant else { throw MathError.unsupportedOperation }
                let result: Double
                switch name {
                case "sqrt": result = sqrt(value.constant)
                case "abs": result = abs(value.constant)
                case "sin": result = sin(value.constant)
                case "cos": result = cos(value.constant)
                case "tan": result = tan(value.constant)
                case "log": result = log10(value.constant)
                case "ln": result = log(value.constant)
                default: throw MathError.invalidExpression
                }
                return try Polynomial(0, 0, result).checked()
            }
            let start = index
            while peek?.isASCII == true && (peek?.isNumber == true || peek == ".") { index += 1 }
            if let next = peek, next == "e", index + 1 < chars.count {
                let lookahead = chars[index + 1]
                if lookahead.isASCII && (lookahead.isNumber || lookahead == "+" || lookahead == "-") {
                    index += 1
                    if !take("+") { _ = take("-") }
                    while peek?.isASCII == true && peek?.isNumber == true { index += 1 }
                }
            }
            guard index > start, let value = Double(String(chars[start..<index])) else { throw MathError.invalidExpression }
            return try Polynomial(0, 0, value).checked()
        }
    }
}
