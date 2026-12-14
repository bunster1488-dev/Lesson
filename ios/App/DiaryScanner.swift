import CoreImage
import ImageIO
import LessonCore
import PhotosUI
import SwiftUI
import UIKit
import Vision

struct DiaryScannerScreen: View {
    let store: PlannerStore
    let language: LessonLanguage
    @State private var photo: PhotosPickerItem?
    @State private var camera = false
    @State private var processing = false
    @State private var rows: [DiaryReadingRow] = []
    @State private var includeHomework = true
    @State private var includeGrades = true
    @State private var status: String?
    @State private var isError = false
    @State private var recognition: Task<Void, Never>?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                LessonHeading(title: language.text("Сканер дневника", "Scaner de agendă", "Diary scanner"),
                              subtitle: language.text("Сверьте домашние задания и оценки перед сохранением.",
                                    "Verifică temele și notele înainte de a le salva.", "Review homework and grades before saving."))
                HStack {
                    if UIImagePickerController.isSourceTypeAvailable(.camera) {
                        Button { camera = true } label: {
                            Label(language.text("Камера", "Cameră", "Camera"), systemImage: "camera")
                        }
                        .buttonStyle(LessonAction(selected: true))
                    }
                    PhotosPicker(selection: $photo, matching: .images) {
                        Label(language.text("Фото", "Fotografie", "Photo"), systemImage: "photo")
                    }
                    .buttonStyle(LessonAction())
                }
                .disabled(processing)
                if processing { ProgressView().accessibilityLabel(language.text("Распознавание", "Recunoaștere", "Recognizing")) }
                if let status { Text(status).foregroundStyle(isError ? .red : LessonStyle.muted) }
                if !rows.isEmpty {
                    HStack {
                        importToggle(language.text("Домашка", "Teme", "Homework"), value: $includeHomework)
                        importToggle(language.text("Оценки", "Note", "Grades"), value: $includeGrades)
                    }
                }
                ForEach($rows) { $row in
                    review($row)
                }
                if !rows.isEmpty {
                    Button(language.text("Добавить строку", "Adaugă un rând", "Add row")) {
                        rows.append(DiaryReadingRow())
                    }.buttonStyle(LessonAction())
                    Button(language.text("Импортировать выбранное", "Importă selecția", "Import selection"), action: commit)
                        .buttonStyle(LessonAction(selected: true))
                        .disabled(processing || (!includeHomework && !includeGrades) || !rows.contains(where: \.selected))
                }
            }
            .padding(20)
        }
        .sheet(isPresented: $camera) {
            DiaryCamera {
                camera = false
                if let data = $0 { begin { data } }
            }
            .ignoresSafeArea()
        }
        .onChange(of: photo) { _, selected in
            if let selected { begin { try await selected.loadTransferable(type: Data.self) } }
        }
        .onDisappear { recognition?.cancel() }
    }

    private func importToggle(_ label: String, value: Binding<Bool>) -> some View {
        Button { value.wrappedValue.toggle() } label: {
            Label(label, systemImage: value.wrappedValue ? "checkmark.circle.fill" : "circle")
        }
        .buttonStyle(LessonAction(selected: value.wrappedValue))
        .accessibilityAddTraits(value.wrappedValue ? .isSelected : [])
    }

    private func review(_ row: Binding<DiaryReadingRow>) -> some View {
        VStack(alignment: .leading, spacing: 9) {
            importToggle(language.text("Включить строку", "Include rândul", "Include row"), value: row.selected)
            if !row.wrappedValue.source.isEmpty {
                Text(row.wrappedValue.source).foregroundStyle(LessonStyle.muted).font(LessonStyle.font(13))
            }
            Menu {
                ForEach(store.data.subjects) { subject in
                    Button(subject.name) { row.subjectID.wrappedValue = subject.id }
                }
            } label: {
                HStack {
                    Text(store.subject(row.wrappedValue.subjectID ?? -1)?.name ??
                         language.text("Выбрать предмет", "Alege disciplina", "Select subject"))
                    Spacer()
                    Image(systemName: "chevron.down")
                }
                .modifier(LessonField())
            }
            .disabled(store.data.subjects.isEmpty)
            if store.data.subjects.isEmpty {
                Text(language.text("Добавьте предмет в «Плане».", "Adaugă disciplina în Plan.", "Add the subject in Plan."))
                    .foregroundStyle(LessonStyle.muted)
            }
            if includeHomework {
                TextField(language.text("Домашнее задание", "Temă", "Homework"), text: row.assignment, axis: .vertical)
                    .modifier(LessonField())
            }
            if includeGrades {
                HStack {
                    TextField(language.text("Оценка", "Notă", "Grade"), text: row.grade)
                        .keyboardType(.decimalPad).modifier(LessonField())
                    Menu {
                        ForEach([5, 10, 12, 20, 100], id: \.self) { scale in
                            Button(String(scale)) { row.maximum.wrappedValue = Double(scale) }
                        }
                    } label: {
                        Label("/ \(Int(row.wrappedValue.maximum))", systemImage: "chevron.down")
                    }
                }
            }
            if row.wrappedValue.date == nil {
                Button(language.text("Указать дату", "Alege data", "Set a date")) { row.date.wrappedValue = .now }
                    .buttonStyle(LessonAction())
            } else {
                DatePicker(language.text("Дата", "Dată", "Date"),
                           selection: Binding(get: { row.wrappedValue.date ?? .now }, set: { row.date.wrappedValue = $0 }),
                           displayedComponents: .date).modifier(LessonField())
            }
        }
        .padding(12)
        .background(LessonStyle.surface.opacity(0.55), in: RoundedRectangle(cornerRadius: 20))
    }

    private func begin(load: @escaping () async throws -> Data?) {
        recognition?.cancel()
        processing = true
        status = nil
        let subjects = store.data.subjects
        let timetable = store.timetable
        recognition = Task {
            defer { if !Task.isCancelled { processing = false } }
            do {
                guard let data = try await load() else { throw DiaryPhotoError.unreadable }
                try Task.checkCancellation()
                let found = try await DiaryImageText.recognize(data)
                try Task.checkCancellation()
                guard !found.isEmpty else { throw DiaryPhotoError.noText }
                let interpreted = DiaryReading.makeRows(from: found, subjects: subjects, timetable: timetable)
                if interpreted.isEmpty {
                    rows = [DiaryReadingRow(source: found.prefix(48).map(\.text).joined(separator: "\n"))]
                    setStatus(language.text("Проверьте распознанный текст и заполните нужные поля.",
                         "Verifică textul și completează câmpurile necesare.", "Review the detected text and fill the relevant fields."))
                } else {
                    rows = interpreted
                }
            } catch is CancellationError {
            } catch {
                let message = language.text("Не удалось прочитать фото дневника.", "Agenda nu a putut fi citită.", "The diary photo could not be read.")
                setStatus(message, error: true)
            }
        }
    }

    private func commit() {
        var assignments: [(subjectId: Int64, text: String, dueDay: Int64)] = []
        var grades: [(subjectId: Int64, value: Double, maximum: Double, day: Int64)] = []
        for row in rows where row.selected {
            let assignment = row.assignment.trimmingCharacters(in: .whitespacesAndNewlines)
            let wantsAssignment = includeHomework && !assignment.isEmpty
            let wantsGrade = includeGrades && !row.grade.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            guard wantsAssignment || wantsGrade else { continue }
            guard let subject = row.subjectID else {
                setStatus(language.text("Выберите предмет для каждой строки.", "Alege disciplina pentru fiecare rând.", "Choose a subject for each row."), error: true)
                return
            }
            let day = row.date.map { PlannerDate.epochDay(for: $0) }
            if wantsAssignment { assignments.append((subject, assignment, day ?? PlannerHomework.noDeadline)) }
            if wantsGrade {
                guard let day, let value = row.gradeValue else {
                    setStatus(language.text("Проверьте оценку и её дату.", "Verifică nota și data.", "Check the grade and its date."), error: true)
                    return
                }
                grades.append((subject, value, row.maximum, day))
            }
        }
        guard !assignments.isEmpty || !grades.isEmpty else { return }
        do {
            try store.importDiary(assignments: assignments, grades: grades)
            rows.removeAll()
            photo = nil
            setStatus(language.text("Выбранные записи сохранены.", "Înregistrările selectate au fost salvate.", "Selected entries saved."))
        } catch { setStatus(error.localizedDescription, error: true) }
    }

    private func setStatus(_ value: String, error: Bool = false) {
        status = value
        isError = error
    }
}

private enum DiaryPhotoError: Error { case unreadable, noText }

private enum DiaryImageText {
    static func recognize(_ data: Data) async throws -> [DiaryOCRCell] {
        try await Task.detached(priority: .userInitiated) {
            guard data.count <= 30 * 1024 * 1024,
                  let source = CGImageSourceCreateWithData(data as CFData, nil),
                  let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                    kCGImageSourceCreateThumbnailFromImageAlways: true,
                    kCGImageSourceCreateThumbnailWithTransform: true,
                    kCGImageSourceThumbnailMaxPixelSize: 2200
                  ] as CFDictionary) else { throw DiaryPhotoError.unreadable }
            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            let available = try request.supportedRecognitionLanguages()
            let languages = ["ru", "ro", "en"].compactMap { prefix in available.first { $0.hasPrefix(prefix) } }
            if !languages.isEmpty { request.recognitionLanguages = languages }
            request.usesLanguageCorrection = true
            try VNImageRequestHandler(cgImage: image).perform([request])
            let primary = cells(request: request, image: image, orientation: .up)
            var margin: [DiaryOCRCell] = []

            for orientation: CGImagePropertyOrientation in [.left, .right] {
                let rotated = VNRecognizeTextRequest()
                rotated.recognitionLevel = .accurate
                if !languages.isEmpty { rotated.recognitionLanguages = languages }
                guard (try? VNImageRequestHandler(cgImage: image, orientation: orientation).perform([rotated])) != nil else { continue }
                for observation in rotated.results ?? [] {
                    guard let text = observation.topCandidates(1).first?.string,
                          DiaryReading.isCalendarMargin(text) else { continue }
                    let box = observation.boundingBox
                    let y = orientation == .left ? box.minX : 1 - box.maxX
                    let x = orientation == .left ? box.midY : 1 - box.midY
                    guard x < 0.27, !primary.contains(where: { $0.text.caseInsensitiveCompare(text) == .orderedSame && abs($0.y - y) < 0.15 }),
                          !margin.contains(where: { $0.text.caseInsensitiveCompare(text) == .orderedSame && abs($0.y - y) < 0.10 })
                    else { continue }
                    margin.append(DiaryOCRCell(text: text, x: x, y: y, height: Double(box.height)))
                }
                if cells(request: rotated, image: image, orientation: orientation).count > max(primary.count * 2, 4) {
                    let ci = CIImage(cgImage: image).oriented(orientation)
                    if let rendered = CIContext().createCGImage(ci, from: ci.extent) {
                        return cells(request: rotated, image: rendered, orientation: .up)
                    }
                }
            }
            return primary + margin
        }.value
    }

    private static func cells(request: VNRecognizeTextRequest, image: CGImage,
                              orientation: CGImagePropertyOrientation) -> [DiaryOCRCell] {
        (request.results ?? []).compactMap { observation in
            guard let text = observation.topCandidates(1).first?.string else { return nil }
            let box = observation.boundingBox
            return DiaryOCRCell(text: text, x: box.minX, y: 1 - box.midY, height: box.height,
                                redInk: orientation == .up && isRedInk(in: image, box: box))
        }
    }

    private static func isRedInk(in image: CGImage, box: CGRect) -> Bool {
        let rectangle = CGRect(x: box.minX * CGFloat(image.width), y: (1 - box.maxY) * CGFloat(image.height),
                               width: box.width * CGFloat(image.width), height: box.height * CGFloat(image.height))
        guard let cropped = image.cropping(to: rectangle.integral) else { return false }
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        var bytes = [UInt8](repeating: 0, count: 20 * 12 * 4)
        return bytes.withUnsafeMutableBytes { buffer in
            guard let context = CGContext(data: buffer.baseAddress, width: 20, height: 12, bitsPerComponent: 8,
                                          bytesPerRow: 80, space: colorSpace,
                                          bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            context.draw(cropped, in: CGRect(x: 0, y: 0, width: 20, height: 12))
            var redCount = 0
            for offset in stride(from: 0, to: buffer.count, by: 4) {
                let red = Int(buffer[offset]), green = Int(buffer[offset + 1]), blue = Int(buffer[offset + 2])
                if red > 70 && red > green + 48 && red > blue + 42 { redCount += 1 }
            }
            return redCount >= 7
        }
    }
}

private struct DiaryCamera: UIViewControllerRepresentable {
    var picked: (Data?) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(callback: picked) }
    func makeUIViewController(context: Context) -> UIImagePickerController {
        let view = UIImagePickerController()
        view.sourceType = .camera
        view.delegate = context.coordinator
        return view
    }
    func updateUIViewController(_ uiViewController: UIImagePickerController, context: Context) {}

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        var callback: (Data?) -> Void
        init(callback: @escaping (Data?) -> Void) { self.callback = callback }
        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { callback(nil) }
        func imagePickerController(_ picker: UIImagePickerController,
                                   didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            callback((info[.originalImage] as? UIImage)?.jpegData(compressionQuality: 0.88))
        }
    }
}
