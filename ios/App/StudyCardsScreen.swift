import LessonCore
import SwiftUI

struct CardsScreen: View {
    let language: LessonLanguage

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var collection = StudyCards()
    @State private var selectedDeck: UUID?
    @State private var editor: Editor?
    @State private var front = ""
    @State private var back = ""
    @State private var deleteTarget: Editor?
    @State private var queue: [UUID] = []
    @State private var revealing = false
    @State private var reviewing = false
    @State private var reviewDay = 0
    @State private var loaded = false
    @State private var failure: String?

    private var file: LessonLocalFile<StudyCards> {
        .init(url: URL.lessonStudyDirectory.appendingPathComponent("cards.json"))
    }

    private enum Editor: Equatable {
        case deck(UUID?)
        case card(UUID?)
    }

    private var today: Int { StudyCard.localDay() }
    private var deck: StudyDeck? { collection.decks.first { $0.id == selectedDeck } }
    private var selectedCards: [StudyCard] { collection.cards.filter { $0.deckID == selectedDeck } }
    private var due: [StudyCard] { collection.dueCards(deckID: selectedDeck, on: today) }
    private var reviewCard: StudyCard? { collection.cards.first { $0.id == queue.first } }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if let failure { StudyMessage(text: failure) }
                if loaded {
                    if reviewing {
                        reviewPanel
                    } else {
                        overview
                        if let editor { editPanel(editor) }
                        if let deck { deckPanel(deck) } else { deckList }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .task { load() }
        .confirmationDialog(
            language.text("Удалить?", "Ștergi?", "Delete?"),
            isPresented: Binding(get: { deleteTarget != nil }, set: { if !$0 { deleteTarget = nil } }),
            titleVisibility: .visible,
            presenting: deleteTarget
        ) { target in
            Button(language.text("Удалить", "Șterge", "Delete"), role: .destructive) { delete(target) }
        } message: { target in
            if case .deck = target {
                Text(language.text("Колода удалится вместе с карточками.", "Setul și fișele sale vor fi șterse.", "The deck and all its cards will be removed."))
            }
        }
    }

    private var overview: some View {
        StudyPanel {
            StudyHeading(title: language.text("Карточки", "Fișe", "Flashcards"), icon: "rectangle.on.rectangle")
            Text(language.text("К повторению · \(due.count)", "De repetat · \(due.count)", "Due · \(due.count)"))
                .font(.title3.weight(.medium))
                .accessibilityIdentifier("study.cards.due")
            if !due.isEmpty {
                Button(language.text("Начать повторение", "Începe repetarea", "Start review")) {
                    reviewDay = today
                    queue = due.map(\.id)
                    revealing = false
                    reviewing = true
                }
                .buttonStyle(StudyActionStyle(prominent: true))
            }
            Button(language.text("Новая колода", "Set nou", "New deck")) { edit(.deck(nil)) }
                .buttonStyle(StudyActionStyle())
        }
    }

    private var deckList: some View {
        Group {
            if collection.decks.isEmpty {
                StudyMessage(text: language.text(
                    "Создайте колоду по предмету и добавьте первую пару «вопрос — ответ».",
                    "Creează un set pentru o materie și adaugă prima întrebare și răspuns.",
                    "Create a deck for a subject and add your first question and answer."
                ))
            }
            ForEach(collection.decks) { item in
                StudyPanel {
                    Button {
                        selectedDeck = item.id
                        editor = nil
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 5) {
                                Text(item.name).font(.headline)
                                let count = collection.dueCards(deckID: item.id, on: today).count
                                StudyMessage(text: language.text("К повторению · \(count)", "De repetat · \(count)", "Due · \(count)"))
                            }
                            Spacer(minLength: 8)
                            Image(systemName: "chevron.right")
                                .foregroundStyle(LessonStyle.accent)
                                .accessibilityHidden(true)
                        }
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private func deckPanel(_ deck: StudyDeck) -> some View {
        Group {
            StudyPanel {
                Button {
                    selectedDeck = nil
                    editor = nil
                } label: {
                    Label(language.text("Все колоды", "Toate seturile", "All decks"), systemImage: "chevron.left")
                }
                .buttonStyle(StudyActionStyle())
                Text(deck.name).font(.title3.bold())
                Button(language.text("Добавить карточку", "Adaugă o fișă", "Add card")) { edit(.card(nil)) }
                    .buttonStyle(StudyActionStyle(prominent: true))
                Button(language.text("Переименовать", "Redenumește", "Rename")) { edit(.deck(deck.id)) }
                    .buttonStyle(StudyActionStyle())
                Button(language.text("Удалить колоду", "Șterge setul", "Delete deck"), role: .destructive) {
                    deleteTarget = .deck(deck.id)
                }
                .buttonStyle(StudyActionStyle())
            }
            ForEach(selectedCards) { card in
                StudyPanel {
                    Text(card.front).font(.headline)
                    Text(card.back).foregroundStyle(LessonStyle.muted)
                    Button(language.text("Редактировать", "Editează", "Edit")) { edit(.card(card.id)) }
                        .buttonStyle(StudyActionStyle())
                    Button(language.text("Удалить карточку", "Șterge fișa", "Delete card"), role: .destructive) {
                        deleteTarget = .card(card.id)
                    }
                    .buttonStyle(StudyActionStyle())
                }
            }
        }
    }

    private func editPanel(_ target: Editor) -> some View {
        StudyPanel {
            switch target {
            case .deck:
                StudyEntry(label: language.text("Название колоды", "Numele setului", "Deck name"), text: $front)
            case .card:
                StudyEntry(label: language.text("Вопрос", "Întrebare", "Question"), text: $front, multiline: true)
                StudyEntry(label: language.text("Ответ", "Răspuns", "Answer"), text: $back, multiline: true)
            }
            HStack {
                Button(language.text("Сохранить", "Salvează", "Save")) { save(target) }
                    .buttonStyle(StudyActionStyle(prominent: true))
                Button(language.text("Отмена", "Anulează", "Cancel")) { editor = nil }
                    .buttonStyle(StudyActionStyle())
            }
        }
    }

    private var reviewPanel: some View {
        StudyPanel {
            if let card = reviewCard {
                StudyHeading(title: language.text("Повторение", "Recapitulare", "Review"), icon: "rectangle.on.rectangle")
                Text(card.front).font(.title2.weight(.semibold))
                if revealing {
                    Divider().accessibilityHidden(true)
                    Text(card.back)
                        .font(.title3)
                        .accessibilityIdentifier("study.cards.answer")
                    ForEach(StudyRating.allCases) { rating in
                        Button(ratingLabel(rating)) { record(card, rating: rating) }
                            .buttonStyle(StudyActionStyle(prominent: rating == .good))
                    }
                } else {
                    Button(language.text("Показать ответ", "Arată răspunsul", "Show answer")) {
                        withAnimation(reduceMotion ? nil : .easeOut(duration: 0.18)) { revealing = true }
                    }
                    .buttonStyle(StudyActionStyle(prominent: true))
                }
            } else {
                StudyHeading(title: language.text("На сегодня всё", "Gata pentru azi", "Done for today"), icon: "checkmark.seal")
            }
            Button(language.text("Вернуться к колодам", "Înapoi la seturi", "Back to decks")) {
                reviewing = false
                queue = []
            }
            .buttonStyle(StudyActionStyle())
        }
    }

    private func ratingLabel(_ rating: StudyRating) -> String {
        switch rating {
        case .again: language.text("Ещё раз", "Din nou", "Again")
        case .hard: language.text("Трудно", "Greu", "Hard")
        case .good: language.text("Хорошо", "Bine", "Good")
        case .easy: language.text("Легко", "Ușor", "Easy")
        }
    }

    private func edit(_ target: Editor) {
        failure = nil
        switch target {
        case .deck(let id):
            front = collection.decks.first { $0.id == id }?.name ?? ""
            back = ""
        case .card(let id):
            let card = collection.cards.first { $0.id == id }
            front = card?.front ?? ""
            back = card?.back ?? ""
        }
        editor = target
    }

    private func save(_ target: Editor) {
        var next = collection
        do {
            switch target {
            case .deck(let id):
                let deckID = try next.saveDeck(id: id, name: front)
                if commit(next) { selectedDeck = deckID; editor = nil }
            case .card(let id):
                guard let selectedDeck else { return }
                try next.saveCard(id: id, deckID: selectedDeck, front: front, back: back, today: today)
                if commit(next) { editor = nil }
            }
        } catch {
            failure = language.text("Проверьте заполнение и длину полей.", "Verifică lungimea și conținutul câmpurilor.", "Check that all fields are filled and within the allowed length.")
        }
    }

    private func delete(_ target: Editor) {
        var next = collection
        switch target {
        case .deck(let id):
            guard let id else { return }
            next.deleteDeck(id)
            if commit(next) { selectedDeck = nil; editor = nil }
        case .card(let id):
            guard let id else { return }
            next.deleteCard(id)
            _ = commit(next)
        }
    }

    private func record(_ card: StudyCard, rating: StudyRating) {
        var next = collection
        do {
            try next.review(card, on: reviewDay, rating: rating)
            guard commit(next) else { return }
            queue.removeFirst()
            if rating == .again { queue.append(card.id) }
            revealing = false
        } catch {
            failure = language.text("Не удалось записать повторение.", "Repetarea nu a putut fi salvată.", "The review could not be recorded.")
        }
    }

    private func load() {
        guard !loaded else { return }
        do {
            collection = try file.load(default: StudyCards())
            loaded = true
        } catch {
            failure = language.text("Не удалось открыть сохранённые карточки.", "Fișele salvate nu au putut fi deschise.", "Saved cards could not be opened.")
        }
    }

    @discardableResult
    private func commit(_ updated: StudyCards) -> Bool {
        do {
            try file.save(updated)
            collection = updated
            failure = nil
            return true
        } catch {
            failure = language.text("Не удалось сохранить карточки.", "Fișele nu au putut fi salvate.", "Cards could not be saved.")
            return false
        }
    }
}
