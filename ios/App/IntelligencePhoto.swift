import Foundation
import ImageIO
import LessonCore
import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers

enum IntelligencePhoto {
    static func load(_ item: PhotosPickerItem) async throws -> Data {
        guard let sourceData = try await item.loadTransferable(type: Data.self),
              sourceData.count <= 35_000_000 else { throw IntelligenceIssue.photo }
        return try await Task.detached(priority: .userInitiated) {
            try resize(sourceData)
        }.value
    }

    static func resize(_ data: Data) throws -> Data {
        let options = [
            kCGImageSourceCreateThumbnailFromImageAlways as String: true,
            kCGImageSourceCreateThumbnailWithTransform as String: true,
            kCGImageSourceThumbnailMaxPixelSize as String: 1_400
        ] as [String: Any]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else {
            throw IntelligenceIssue.photo
        }
        for quality in [0.80, 0.60, 0.40] {
            let result = NSMutableData()
            guard let target = CGImageDestinationCreateWithData(result, UTType.jpeg.identifier as CFString, 1, nil)
            else { throw IntelligenceIssue.photo }
            let properties = [kCGImageDestinationLossyCompressionQuality as String: quality] as CFDictionary
            CGImageDestinationAddImage(target, image, properties)
            if CGImageDestinationFinalize(target), result.length <= IntelligenceChatService.photoSizeLimit {
                return result as Data
            }
        }
        throw IntelligenceIssue.photo
    }
}

@MainActor
struct IntelligencePhotoPreview: View {
    let data: Data
    let accessibilityTitle: String

    var body: some View {
        if let image = UIImage(data: data) {
            Image(uiImage: image)
                .resizable()
                .scaledToFit()
                .frame(maxWidth: 250, maxHeight: 190, alignment: .leading)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .accessibilityLabel(accessibilityTitle)
        }
    }
}

@MainActor
struct IntelligenceSavedPhoto: View {
    let id: UUID
    let language: LessonLanguage
    @State private var data: Data?

    var body: some View {
        ZStack(alignment: .leading) {
            if let data {
                IntelligencePhotoPreview(data: data, accessibilityTitle: language.text("Фото", "Fotografie", "Photo"))
            }
        }
        .task(id: id) { data = IntelligenceChatStore.shared.photoData(id) }
    }
}
