import Foundation
#if canImport(CommonCrypto) && canImport(CryptoKit)
import CommonCrypto
import CryptoKit
#endif

public enum PortablePlannerError: Error, Equatable, Sendable {
    case invalidPasswordOrArchive
    case unavailable
}

/// The encrypted Android archive. Nothing is decrypted until the user enters a password.
/// Only the school JSON and class selection may cross into the planner.
public struct PortablePlannerBackup: Sendable {
    public static let maxBytes = 32 * 1_024 * 1_024
    private static let format = "lesson-encrypted-backup"
    private static let tagBytes = 16

    private let salt: Data
    private let iv: Data
    private let ciphertextAndTag: Data

    /// A nil result leaves ordinary Android/iOS JSON to PlannerBackup.decode.
    public static func detect(_ bytes: Data) throws -> Self? {
        guard bytes.count <= maxBytes else { throw PlannerError.exceededLimit }
        try PlannerBackup.checkDepth(bytes)
        do {
            return try JSONDecoder().decode(Envelope.self, from: bytes).archive
        } catch let error as PlannerError {
            throw error
        } catch {
            throw PlannerError.invalidData
        }
    }

    /// Use off the main actor: the Android format fixes PBKDF2 at 600,000 rounds.
    public func decode(password: String) throws -> PlannerData {
        guard (8...256).contains(password.utf16.count) else {
            throw PortablePlannerError.invalidPasswordOrArchive
        }
        #if canImport(CommonCrypto) && canImport(CryptoKit)
        let key = try deriveKey(password: password)
        var plaintext: Data
        do {
            let sealed = try AES.GCM.SealedBox(
                nonce: AES.GCM.Nonce(data: iv),
                ciphertext: ciphertextAndTag.dropLast(Self.tagBytes),
                tag: ciphertextAndTag.suffix(Self.tagBytes)
            )
            plaintext = try AES.GCM.open(sealed, using: key, authenticating: Data(Self.format.utf8))
        } catch {
            // Do not distinguish a bad password from an altered tag or ciphertext.
            throw PortablePlannerError.invalidPasswordOrArchive
        }
        defer { plaintext.resetBytes(in: plaintext.indices) }
        return try Self.decodeAuthenticatedPayload(plaintext)
        #else
        throw PortablePlannerError.unavailable
        #endif
    }

    #if canImport(CommonCrypto) && canImport(CryptoKit)
    private func deriveKey(password: String) throws -> SymmetricKey {
        let saltBytes = [UInt8](salt)
        var derived = Data(count: 32)
        defer { derived.resetBytes(in: derived.indices) }
        let status = derived.withUnsafeMutableBytes { (buffer: UnsafeMutableRawBufferPointer) -> Int32 in
            guard let destination = buffer.bindMemory(to: UInt8.self).baseAddress else {
                return Int32(kCCParamError)
            }
            return password.withCString { passwordBytes in
                CCKeyDerivationPBKDF(
                    CCPBKDFAlgorithm(kCCPBKDF2), passwordBytes, password.utf8.count,
                    saltBytes, saltBytes.count, CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                    600_000, destination, buffer.count
                )
            }
        }
        guard status == Int32(kCCSuccess) else { throw PortablePlannerError.unavailable }
        return SymmetricKey(data: derived)
    }
    #endif

    private struct Envelope: Decodable {
        let archive: PortablePlannerBackup?

        enum CodingKeys: CodingKey { case format, version, salt, iv, data }

        init(from decoder: Decoder) throws {
            let fields = try decoder.container(keyedBy: CodingKeys.self)
            guard try fields.decode(String.self, forKey: .format) == PortablePlannerBackup.format else {
                archive = nil
                return
            }
            guard try fields.decode(Int.self, forKey: .version) == 1 else {
                throw PlannerError.unsupportedBackup
            }
            let salt = try fields.decode(Data.self, forKey: .salt)
            let iv = try fields.decode(Data.self, forKey: .iv)
            let data = try fields.decode(Data.self, forKey: .data)
            guard salt.count == 16, iv.count == 12, data.count > PortablePlannerBackup.tagBytes else {
                throw PlannerError.invalidData
            }
            archive = PortablePlannerBackup(salt: salt, iv: iv, ciphertextAndTag: data)
        }
    }

    // Never model chat, keys, providers, alarms or other private settings in this decoder.
    private struct Payload: Decodable {
        struct Settings: Decodable {
            let className: String?
            enum CodingKeys: String, CodingKey { case className = "school-class" }

            init(from decoder: Decoder) throws {
                let fields = try decoder.container(keyedBy: CodingKeys.self)
                className = fields.contains(.className) ? try fields.decode(String.self, forKey: .className) : nil
            }
        }
        let school: String
        let settings: Settings
    }

    static func decodeAuthenticatedPayload(_ bytes: Data) throws -> PlannerData {
        guard bytes.count <= maxBytes else { throw PlannerError.exceededLimit }
        try PlannerBackup.checkDepth(bytes)
        do {
            let decoder = JSONDecoder()
            let payload = try decoder.decode(Payload.self, from: bytes)
            guard payload.school.utf8.count <= PlannerBackup.maxBytes else { throw PlannerError.exceededLimit }
            let school = Data(payload.school.utf8)
            try PlannerBackup.checkDepth(school)
            struct SchoolHeader: Decodable { let format: String }
            guard try decoder.decode(SchoolHeader.self, from: school).format == "lesson-backup" else {
                throw PlannerError.unsupportedBackup
            }

            var plan = try PlannerBackup.decode(school)
            if let name = payload.settings.className {
                guard name.utf16.count <= 30, name.rangeOfCharacter(from: .controlCharacters) == nil else {
                    throw PlannerError.invalidData
                }
                plan.className = name.trimmingCharacters(in: .whitespacesAndNewlines)
            }
            return plan
        } catch let error as PlannerError {
            throw error
        } catch {
            // Decoding errors can contain data from the authenticated payload.
            throw PlannerError.invalidData
        }
    }
}
