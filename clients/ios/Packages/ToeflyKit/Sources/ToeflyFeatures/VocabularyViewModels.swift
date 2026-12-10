import Foundation
import Observation
import ToeflyCore

/// Vocabulary (docs/07-ux-ui.md §5.14, US-15.06): search, the chips "Due today (12)", "My words", "Collins units",
/// "Learned", rows with the FSRS dots and the source, and "Review 12 words".
@MainActor
@Observable
public final class VocabularyListViewModel {
    public enum Filter: String, CaseIterable, Sendable {
        case all, due, mine, units, learned
    }

    public enum LoadState: Equatable {
        case loading, loaded
        case failed(APIError)
    }

    public var filter: Filter = .all
    public var query = ""
    public private(set) var loadState: LoadState = .loading
    public private(set) var entries: [VocabularyEntry] = []
    public private(set) var total = 0
    public private(set) var due: DueCards?
    public private(set) var wordSets: [WordSetSummary] = []

    private let repository: any VocabularyRepository

    public init(repository: any VocabularyRepository) {
        self.repository = repository
    }

    public func title(_ filter: Filter) -> String {
        switch filter {
        case .all: "All"
        case .due: "Due today (\(due?.dueCount ?? 0))"
        case .mine: "My words"
        case .units: "Collins units"
        case .learned: "Learned"
        }
    }

    /// "Review 12 words" while cards wait (AC-15.03.1).
    public var reviewTitle: String? {
        guard let count = due?.cards.count, count > 0 else { return nil }
        return "Review \(count) word\(count == 1 ? "" : "s")"
    }

    public var totalText: String {
        "\(total) word\(total == 1 ? "" : "s")"
    }

    public var emptyTitle: String {
        query.isEmpty && filter == .all ? "Your dictionary is empty" : "No words match"
    }

    public var emptyText: String? {
        query.isEmpty && filter == .all ? "Tap a word in a reading text to save it, or add a Collins unit." : nil
    }

    private var entryFilter: EntryFilter {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        var result = EntryFilter(query: text.isEmpty ? nil : text)
        switch filter {
        case .due: result.due = true
        case .mine: result.origin = .tap
        case .learned: result.status = .mastered
        case .all, .units: break
        }
        return result
    }

    public func load() async {
        if loadState != .loaded {
            loadState = .loading
        }
        do {
            due = try await repository.dueCards()
            if filter == .units {
                wordSets = try await repository.wordSets()
            } else {
                let page = try await repository.entries(entryFilter)
                entries = page.entries
                total = page.total
            }
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    public func select(_ filter: Filter) async {
        self.filter = filter
        await load()
    }
}

/// Word detail (docs/07-ux-ui.md §5.14): the word, IPA, the definition, the Russian translation, the sentences it
/// was met in, the note, "Suspend" and "Delete" with a confirmation (AC-15.06.2).
@MainActor
@Observable
public final class WordDetailViewModel {
    public enum LoadState: Equatable {
        case loading, loaded
        case failed(APIError)
        case deleted
    }

    public let entryId: UUID
    public private(set) var loadState: LoadState = .loading
    public private(set) var entry: VocabularyEntry?
    public private(set) var saving = false
    public private(set) var error: APIError?
    public var isConfirmingDelete = false
    public var onChanged: (() -> Void)?

    private let repository: any VocabularyRepository

    public init(entryId: UUID, repository: any VocabularyRepository) {
        self.entryId = entryId
        self.repository = repository
    }

    public var statusText: String {
        guard let entry else { return "" }
        return entry.card.suspended ? "Suspended" : entry.status.label
    }

    public var dots: Int {
        entry.map { VocabularyText.stabilityDots($0.status, stability: $0.card.stability) } ?? 0
    }

    /// One line under Examples: a sentence the word was saved from with its source, or the dictionary example.
    public struct Example: Equatable, Sendable {
        public let sentence: String
        public let source: String?

        public init(sentence: String, source: String?) {
            self.sentence = sentence
            self.source = source
        }
    }

    public var examples: [Example] {
        entry.map(Self.examples(of:)) ?? []
    }

    /// The newest sentences the word was saved from, then the dictionary example, two lines at most as on the web; a
    /// sentence that repeats a line above is left out (docs/07 §5.14).
    public nonisolated static func examples(of entry: VocabularyEntry) -> [Example] {
        var lines = entry.contexts.reversed().map { Example(sentence: $0.sentence, source: $0.sourceLabel) }
        if let example = entry.data.example, !example.isEmpty {
            lines.append(Example(sentence: example, source: nil))
        }
        var seen = Set<String>()
        let unique = lines.filter { line in
            seen.insert(line.sentence.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()).inserted
        }
        return Array(unique.prefix(2))
    }

    public func load() async {
        do {
            entry = try await repository.entry(id: entryId)
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    /// Saves the translation and the note; empty text removes them.
    public func save(translation: String, note: String) async {
        guard let entry else { return }
        let trimmedTranslation = translation.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedNote = note.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmedTranslation != (entry.data.translation ?? "") || trimmedNote != (entry.note ?? "") else { return }
        await change(EntryPatch(translation: trimmedTranslation, note: trimmedNote))
    }

    /// "Suspend" leaves the card out of the reviews; "Resume" brings it back (AC-15.06.2).
    public func toggleSuspended() async {
        guard let entry else { return }
        await change(EntryPatch(suspended: !entry.card.suspended))
    }

    private func change(_ patch: EntryPatch) async {
        guard let entry, !saving else { return }
        saving = true
        error = nil
        do {
            self.entry = try await repository.update(entry, patch: patch)
            onChanged?()
        } catch .server(status: 412, _, _) {
            // Changed elsewhere: read the entry again, the learner repeats the change on the fresh copy.
            self.entry = try? await repository.entry(id: entryId)
            error = .server(
                status: 412,
                title: "This word changed on another device. Check it and try again.",
                traceId: nil,
            )
        } catch {
            self.error = error
        }
        saving = false
    }

    public func delete() async {
        isConfirmingDelete = false
        do {
            try await repository.delete(entryId: entryId)
            loadState = .deleted
            onChanged?()
        } catch {
            self.error = error
        }
    }
}

/// A Collins Vocabulary unit (AC-15.04.1, AC-15.04.2): the table of its words and "Add N words to my dictionary".
@MainActor
@Observable
public final class WordSetViewModel {
    public enum LoadState: Equatable {
        case loading, loaded
        case failed(APIError)
    }

    public let wordSetId: UUID
    public private(set) var loadState: LoadState = .loading
    public private(set) var wordSet: WordSet?
    public private(set) var enrolling = false
    public private(set) var message: String?
    public private(set) var error: APIError?

    private let repository: any VocabularyRepository

    public init(wordSetId: UUID, repository: any VocabularyRepository) {
        self.wordSetId = wordSetId
        self.repository = repository
    }

    public var title: String {
        wordSet.map { "Unit \($0.summary.unitNo) · \($0.summary.title)" } ?? "Collins unit"
    }

    /// "Add 3 words to my dictionary" until all of them are in.
    public var enrollTitle: String? {
        guard let summary = wordSet?.summary else { return nil }
        let missing = summary.wordsTotal - summary.inDictionary
        return missing > 0 ? "Add \(missing) word\(missing == 1 ? "" : "s") to my dictionary" : nil
    }

    public func load() async {
        do {
            wordSet = try await repository.wordSet(id: wordSetId)
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    public func enroll() async {
        guard !enrolling else { return }
        enrolling = true
        error = nil
        do {
            let added = try await repository.enroll(wordSetId: wordSetId)
            message = added == 0 ? "All the words are already in your dictionary"
                : "Added \(added) word\(added == 1 ? "" : "s") to your dictionary"
            wordSet = try await repository.wordSet(id: wordSetId)
        } catch {
            self.error = error
        }
        enrolling = false
    }
}

/// The card of a tapped word (AC-15.01.1–3): definition, part of speech, example, Russian, IPA and "Save word";
/// a lemma already in the dictionary says so.
@MainActor
@Observable
public final class WordLookupViewModel {
    public enum State: Equatable {
        case loading
        case failed(APIError)
        case card(WordCard)
    }

    public let term: String
    public let context: String?
    public let source: WordSource
    public private(set) var state: State = .loading
    public private(set) var saving = false
    /// "Saved to your dictionary" or "Already in your dictionary".
    public private(set) var savedText: String?
    public private(set) var error: APIError?

    private let repository: any VocabularyRepository

    public init(term: String, context: String?, source: WordSource, repository: any VocabularyRepository) {
        self.term = term
        self.context = context
        self.source = source
        self.repository = repository
    }

    public func load() async {
        do {
            let card = try await repository.lookup(term: term, context: context)
            state = .card(card)
            if card.entryId != nil {
                savedText = "Already in your dictionary"
            }
        } catch {
            state = .failed(error)
        }
    }

    public var canSave: Bool {
        if case .card = state {
            return savedText == nil && !saving
        }
        return false
    }

    public func save() async {
        guard canSave else { return }
        saving = true
        error = nil
        do {
            let entry = try await repository.add(NewWord(term: term, context: context, source: source))
            savedText = entry.alreadyInDictionary ? "Already in your dictionary" : "Saved to your dictionary"
        } catch {
            self.error = error
        }
        saving = false
    }

    /// AC-15.01.1: a tap selects a word; anything that is not letters is left alone.
    public nonisolated static func term(_ raw: String) -> String? {
        let trimmed = raw.trimmingCharacters(in: CharacterSet.letters.inverted)
        guard !trimmed.isEmpty, trimmed.count <= 80,
              trimmed.unicodeScalars
                  .allSatisfy({ CharacterSet.letters.contains($0) || "'’-".unicodeScalars.contains($0) })
        else { return nil }
        return trimmed
    }

    /// The link of a word of a reading text; the word rides in the query, so letters of any alphabet survive.
    public nonisolated static func link(_ word: String) -> URL? {
        var components = URLComponents()
        components.scheme = "toefly-word"
        components.host = "lookup"
        components.queryItems = [URLQueryItem(name: "term", value: word)]
        return components.url
    }

    /// The word of a link made by `link(_:)`.
    public nonisolated static func term(from url: URL) -> String? {
        guard url.scheme == "toefly-word" else { return nil }
        return URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?
            .first { $0.name == "term" }?.value.flatMap(term)
    }

    /// The sentence of `text` with the word, at most 300 characters (the context of the entry).
    public nonisolated static func sentence(in text: String, around term: String) -> String? {
        // Sentence ends: ".", "!" or "?" before a space (swift-corelibs-foundation has no sentence enumeration).
        let sentences = text.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "([.!?]) ", with: "$1\n", options: .regularExpression)
            .split(separator: "\n")
            .map { $0.trimmingCharacters(in: .whitespaces) }
        return sentences.first { $0.localizedCaseInsensitiveContains(term) }.map { String($0.prefix(300)) }
    }
}

/// "Key words" under the review of a Reading or Listening task (AC-15.02.1, AC-15.02.2): 5–10 academic words of the
/// text and "Add all"; hidden when AI is out.
@MainActor
@Observable
public final class KeyWordsViewModel {
    public let itemSetId: UUID
    public let label: String?
    public private(set) var words: [WordSuggestion] = []
    public private(set) var unavailable = false
    public private(set) var adding = false
    public private(set) var addedText: String?

    private let repository: any VocabularyRepository

    public init(itemSetId: UUID, label: String?, repository: any VocabularyRepository) {
        self.itemSetId = itemSetId
        self.label = label
        self.repository = repository
    }

    public func load() async {
        do {
            words = try await repository.suggestions(itemSetId: itemSetId)
            unavailable = false
        } catch {
            unavailable = true
        }
    }

    public func addAll() async {
        guard !words.isEmpty, !adding else { return }
        adding = true
        do {
            let batch = try await repository.addAll(
                words.map { NewWord(term: $0.lemma, context: $0.sentence) },
                source: WordSource(itemSetId: itemSetId, label: label),
            )
            addedText = batch.added == 0 ? "All the key words are in your dictionary"
                : "Added \(batch.added) word\(batch.added == 1 ? "" : "s") to your dictionary"
        } catch {
            addedText = error.message
        }
        adding = false
    }
}
