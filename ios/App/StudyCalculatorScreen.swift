import LessonCore
import PhotosUI
import SwiftUI
import VisionKit

struct CalculatorScreen: View {
    let language: LessonLanguage

    @State private var input = ""
    @State private var result: StudyMath.Result?
    @State private var failure: String?
    @State private var photo: PhotosPickerItem?
    @State private var scanning = false
    @State private var scanSource: Data?
    @State private var seenLines: [String] = []
    @State private var history: [String] = []
    @State private var historyLoaded = false
    @State private var camera = false

    private var historyFile: LessonLocalFile<[String]> {
        .init(url: URL.lessonStudyDirectory.appendingPathComponent("math-history.json"))
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                StudyPanel {
                    StudyHeading(title: language.text("Решить задачу", "Rezolvă exercițiul", "Solve a problem"), icon: "function")
                    StudyEntry(label: "2(x + 3) = 9", text: $input, multiline: true)
                        .font(.system(.body, design: .monospaced))
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    if scanning {
                        ProgressView(language.text("Распознаю текст", "Recunosc textul", "Recognizing text"))
                    }
                    if !seenLines.isEmpty {
                        StudyMessage(text: language.text("Проверьте текст, затем решите задачу.", "Verifică textul înainte de a rezolva.", "Check the recognized text before solving."))
                        if seenLines.count > 1 {
                            ForEach(Array(seenLines.enumerated()), id: \.offset) { _, line in
                                Button(line) { input = line }
                                    .buttonStyle(StudyActionStyle())
                            }
                        }
                    }
                    Button(language.text("Решить", "Rezolvă", "Solve")) { solve() }
                        .buttonStyle(StudyActionStyle(prominent: true))
                        .disabled(scanning || input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        .accessibilityIdentifier("study.calculator.solve")
                    PhotosPicker(selection: $photo, matching: .images) {
                        Label(language.text("Выбрать фото", "Alege o fotografie", "Choose photo"), systemImage: "photo")
                    }
                    .buttonStyle(StudyActionStyle())
                    .disabled(scanning)
                    if VNDocumentCameraViewController.isSupported {
                        Button {
                            camera = true
                        } label: {
                            Label(language.text("Сканировать камерой", "Scanează cu camera", "Scan with camera"), systemImage: "viewfinder")
                        }
                        .buttonStyle(StudyActionStyle())
                        .disabled(scanning)
                    }
                }
                if let failure { StudyMessage(text: failure) }
                if let result { resultPanel(result) }
                if !history.isEmpty {
                    StudyPanel {
                        Text(language.text("История", "Istoric", "History")).font(.headline)
                        ForEach(history, id: \.self) { previous in
                            Button(previous) {
                                input = previous
                                solve()
                            }
                            .buttonStyle(StudyActionStyle())
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .task {
            do {
                history = try historyFile.load(default: [])
                historyLoaded = true
            } catch {
                failure = storageIssue
            }
        }
        .task(id: photo) {
            guard let photo else { return }
            do {
                guard let data = try await photo.loadTransferable(type: Data.self) else {
                    failure = recognitionIssue
                    return
                }
                try Task.checkCancellation()
                scanSource = data
            } catch is CancellationError {
                return
            } catch {
                failure = recognitionIssue
            }
            self.photo = nil
        }
        .task(id: scanSource) {
            guard let scanSource else { return }
            await readImage(scanSource)
        }
        .sheet(isPresented: $camera) {
            StudyCameraScan { outcome in
                camera = false
                if case .captured(let data) = outcome {
                    scanSource = data
                } else if case .failed = outcome {
                    failure = recognitionIssue
                }
            }
            .ignoresSafeArea()
        }
    }

    private var recognitionIssue: String {
        language.text("Не удалось распознать фото. Можно ввести пример вручную.",
                      "Fotografia nu a putut fi recunoscută. Poți scrie exercițiul manual.",
                      "The photo could not be recognized. You can enter the problem manually.")
    }

    private var storageIssue: String {
        language.text("Не удалось открыть или сохранить историю.", "Istoricul nu a putut fi deschis sau salvat.", "History could not be opened or saved.")
    }

    private func resultPanel(_ value: StudyMath.Result) -> some View {
        StudyPanel {
            Text(language.text("Результат", "Rezultat", "Result")).font(.headline)
            Text(answer(value)).font(.title2.weight(.semibold))
                .foregroundStyle(LessonStyle.accent)
                .textSelection(.enabled)
                .accessibilityIdentifier("study.calculator.answer")
            if value.steps.count > 1 {
                ForEach(Array(value.steps.enumerated()), id: \.offset) { _, step in
                    Text(step).font(.system(.body, design: .monospaced)).textSelection(.enabled)
                }
            }
            if let polynomial = value.graph {
                StudyPolynomialGraph(polynomial: polynomial)
                    .frame(height: 156)
                    .accessibilityLabel(language.text("График от −10 до 10", "Grafic de la −10 la 10", "Graph from −10 to 10"))
            }
        }
    }

    private func answer(_ value: StudyMath.Result) -> String {
        switch value.outcome {
        case .number(let number): StudyMath.format(number)
        case .roots(let roots): "x = " + roots.map(StudyMath.format).joined(separator: "  ·  ")
        case .allRealNumbers: language.text("Подходит любое x", "Orice valoare x este soluție", "Every real x is a solution")
        case .noRealRoots: language.text("Нет действительных корней", "Fără soluții reale", "No real roots")
        case .expression: value.steps.last ?? value.normalized
        }
    }

    private func solve() {
        do {
            let solution = try StudyMath.solve(input)
            result = solution
            failure = nil
            guard historyLoaded else { return }
            let recent = Array(([solution.normalized] + history.filter { $0 != solution.normalized }).prefix(20))
            do {
                try historyFile.save(recent)
                history = recent
            } catch {
                failure = storageIssue
            }
        } catch let error as StudyMath.MathError {
            result = nil
            switch error {
            case .divisionByZero:
                failure = language.text("Деление на ноль.", "Împărțire la zero.", "Division by zero.")
            case .outsideRealNumbers:
                failure = language.text("Результат выходит за пределы действительных чисел.", "Rezultatul este în afara domeniului real.", "The result is outside the supported real-number range.")
            case .unsupportedOperation:
                failure = language.text("Попробуйте выражение или уравнение степени до 2.", "Încearcă o expresie sau o ecuație de grad cel mult 2.", "Try an arithmetic expression or an equation of degree at most 2.")
            case .invalidExpression, .tooComplex:
                failure = language.text("Проверьте числа, знаки и скобки.", "Verifică numerele, semnele și parantezele.", "Check the numbers, signs and parentheses.")
            }
        } catch {
            result = nil
            failure = language.text("Не удалось решить пример.", "Exercițiul nu a putut fi rezolvat.", "The problem could not be solved.")
        }
    }

    private func readImage(_ data: Data) async {
        scanning = true
        failure = nil
        result = nil
        seenLines = []
        defer { scanning = false }
        do {
            let reader = Task.detached(priority: .userInitiated) { try StudyImageText.read(data, math: true) }
            let lines = try await withTaskCancellationHandler {
                try await reader.value
            } onCancel: {
                reader.cancel()
            }
            try Task.checkCancellation()
            guard !lines.isEmpty else { failure = recognitionIssue; return }
            seenLines = Array(lines.prefix(8))
            let equation = seenLines.first { $0.contains("=") && (try? StudyMath.solve($0)) != nil }
            input = equation ?? seenLines.first { (try? StudyMath.solve($0)) != nil } ?? seenLines[0]
        } catch is CancellationError {
            return
        } catch {
            failure = recognitionIssue
        }
    }
}

private struct StudyPolynomialGraph: View {
    let polynomial: StudyMath.Polynomial

    var body: some View {
        Canvas { context, size in
            let middle = CGPoint(x: size.width / 2, y: size.height / 2)
            let low = (0...120).map { polynomial.value(at: Double($0) / 6 - 10) }
            let extent = max(10, low.compactMap { $0.isFinite ? abs($0) : nil }.max() ?? 10)
            var axes = Path()
            axes.move(to: CGPoint(x: 0, y: middle.y))
            axes.addLine(to: CGPoint(x: size.width, y: middle.y))
            axes.move(to: CGPoint(x: middle.x, y: 0))
            axes.addLine(to: CGPoint(x: middle.x, y: size.height))
            context.stroke(axes, with: .color(LessonStyle.muted.opacity(0.5)), lineWidth: 1)
            var plot = Path()
            var drawing = false
            for (index, value) in low.enumerated() {
                guard value.isFinite else { drawing = false; continue }
                let x = CGFloat(index) * size.width / 120
                let y = middle.y - CGFloat(value / extent) * middle.y
                if drawing { plot.addLine(to: CGPoint(x: x, y: y)) }
                else { plot.move(to: CGPoint(x: x, y: y)); drawing = true }
            }
            context.stroke(plot, with: .color(LessonStyle.accent), lineWidth: 2)
        }
        .padding(12)
        .background(LessonStyle.accent.opacity(0.08), in: RoundedRectangle(cornerRadius: 14))
    }
}

private struct StudyCameraScan: UIViewControllerRepresentable {
    enum Outcome { case captured(Data), canceled, failed }
    var onResult: (Outcome) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onResult: onResult) }

    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let camera = VNDocumentCameraViewController()
        camera.delegate = context.coordinator
        return camera
    }

    func updateUIViewController(_ controller: VNDocumentCameraViewController, context: Context) {}

    final class Coordinator: NSObject, VNDocumentCameraViewControllerDelegate {
        let onResult: (Outcome) -> Void
        init(onResult: @escaping (Outcome) -> Void) { self.onResult = onResult }

        func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) {
            onResult(.canceled)
        }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFailWithError error: Error) {
            onResult(.failed)
        }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFinishWith scan: VNDocumentCameraScan) {
            guard scan.pageCount > 0, let data = scan.imageOfPage(at: 0).jpegData(compressionQuality: 0.88) else {
                onResult(.failed)
                return
            }
            onResult(.captured(data))
        }
    }
}
