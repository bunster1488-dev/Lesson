import LessonCore
import SwiftUI

struct LessonNotesScreen: View {
    let language: LessonLanguage
    @State private var notes: [LessonPersonalNote] = []
    @State private var draft: LessonPersonalNote?
    @State private var query = ""
    @State private var error: String?
    @State private var readable = false

    private var file: LessonLocalFile<[LessonPersonalNote]> {
        .init(url: URL.applicationSupportDirectory.appending(path: "Lesson/Notes.json"))
    }
    private var shown: [LessonPersonalNote] {
        notes.filter { query.isEmpty || $0.title.localizedCaseInsensitiveContains(query) ||
                       $0.text.localizedCaseInsensitiveContains(query) }
            .sorted { $0.modified > $1.modified }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 13) {
                HStack {
                    LessonHeading(title: language.text("Заметки", "Notițe", "Notes"))
                    Button { draft = LessonPersonalNote() } label: {
                        Image(systemName: "square.and.pencil")
                    }
                    .buttonStyle(LessonAction(selected: true))
                    .accessibilityLabel(language.text("Новая заметка", "Notiță nouă", "New note"))
                    .disabled(!readable)
                }
                if !readable, error == nil {
                    ProgressView()
                }
                TextField(language.text("Найти заметку", "Caută o notiță", "Find a note"), text: $query)
                    .modifier(LessonField())
                if shown.isEmpty {
                    Text(language.text("Здесь будут ваши заметки.", "Notițele vor apărea aici.", "Your notes will appear here."))
                        .foregroundStyle(LessonStyle.muted)
                }
                ForEach(shown) { note in
                    Button { draft = note } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(note.title.isEmpty ? language.text("Без заголовка", "Fără titlu", "Untitled") : note.title)
                                .font(LessonStyle.title(20))
                            Text(note.text).lineLimit(2).foregroundStyle(LessonStyle.muted)
                            Text(note.modified, style: .date).font(LessonStyle.font(13))
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .buttonStyle(LessonAction())
                }
                if let error { Text(error).foregroundStyle(.red) }
            }
            .padding(20)
        }
        .task {
            do { notes = try file.load(default: []); readable = true }
            catch { self.error = error.localizedDescription }
        }
        .sheet(item: $draft) { note in
            LessonNoteEditor(language: language, note: note,
                             delete: notes.contains(where: { $0.id == note.id }) ? { try remove(note.id) } : nil,
                             save: save)
        }
    }

    private func save(_ note: LessonPersonalNote) throws {
        var next = notes.filter { $0.id != note.id }
        var changed = note
        changed.modified = .now
        next.append(changed)
        try file.save(next)
        notes = next
    }

    private func remove(_ id: UUID) throws {
        let next = notes.filter { $0.id != id }
        try file.save(next)
        notes = next
    }
}

private struct LessonNoteEditor: View {
    let language: LessonLanguage
    @State var note: LessonPersonalNote
    let delete: (() throws -> Void)?
    let save: (LessonPersonalNote) throws -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var error: String?
    @State private var confirmDelete = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 14) {
                TextField(language.text("Заголовок", "Titlu", "Title"), text: $note.title)
                    .modifier(LessonField())
                TextEditor(text: $note.text)
                    .scrollContentBackground(.hidden)
                    .modifier(LessonField())
                    .accessibilityLabel(language.text("Текст заметки", "Textul notiței", "Note text"))
                if let error { Text(error).foregroundStyle(.red) }
            }
            .padding(20)
            .background(LessonStyle.canvas.ignoresSafeArea())
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(language.text("Отмена", "Renunță", "Cancel")) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(language.text("Сохранить", "Salvează", "Save")) { finish { try save(note) } }
                        .disabled((note.title + note.text).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
                if delete != nil {
                    ToolbarItem(placement: .bottomBar) {
                        Button(role: .destructive) { confirmDelete = true } label: {
                            Label(language.text("Удалить", "Șterge", "Delete"), systemImage: "trash")
                        }
                    }
                }
            }
            .confirmationDialog(language.text("Удалить заметку?", "Ștergi notița?", "Delete note?"), isPresented: $confirmDelete) {
                if let delete {
                    Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive) { finish(delete) }
                }
            }
        }
    }

    private func finish(_ action: () throws -> Void) {
        do { try action(); dismiss() }
        catch { self.error = error.localizedDescription }
    }
}
