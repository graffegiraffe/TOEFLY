import Foundation

/// `VocabularyStatus` (docs/03 §11): `LEARNING` covers learning and relearning, `MASTERED` is a stability of 90 days
/// or more (AC-15.06.3).
public enum VocabularyStatus: String, Sendable, Equatable, CaseIterable {
    // `MASTERED` is the canonical value of docs/00-README.md.
    // swiftlint:disable:next inclusive_language
    case new = "NEW", learning = "LEARNING", review = "REVIEW", mastered = "MASTERED"

    public var label: String {
        rawValue.prefix(1) + rawValue.dropFirst().lowercased()
    }
}

public enum CardState: String, Sendable, Equatable {
    case new = "NEW", learning = "LEARNING", review = "REVIEW", relearning = "RELEARNING"
}

/// The four FSRS grades (AC-15.03.2).
public enum Rating: String, Sendable, Equatable, CaseIterable {
    case again = "AGAIN", hard = "HARD", good = "GOOD", easy = "EASY"

    public var label: String {
        rawValue.prefix(1) + rawValue.dropFirst().lowercased()
    }
}

/// Word → definition, definition → word, or the gap in a sentence (AC-15.03.2).
public enum CardFormat: String, Sendable, Equatable {
    case wordToDefinition = "WORD_TO_DEFINITION", definitionToWord = "DEFINITION_TO_WORD", cloze = "CLOZE"
}

public enum EntryOrigin: String, Sendable, Equatable {
    case tap = "TAP", keyWords = "KEY_WORDS", collinsUnit = "COLLINS_UNIT", manual = "MANUAL"
}

/// Dictionary data of a lemma, shared by every learner (INV-VOC-06); nil fields are still being made.
public struct WordData: Sendable, Equatable {
    public var partOfSpeech: String?
    public var definition: String?
    public var example: String?
    public var translation: String?
    public var ipa: String?

    public init(
        partOfSpeech: String? = nil,
        definition: String? = nil,
        example: String? = nil,
        translation: String? = nil,
        ipa: String? = nil,
    ) {
        self.partOfSpeech = partOfSpeech
        self.definition = definition
        self.example = example
        self.translation = translation
        self.ipa = ipa
    }
}

/// The card of a tapped word before it is saved (AC-15.01.1).
public struct WordCard: Sendable, Equatable {
    public var lemma: String
    public var data: WordData
    /// False while the dictionary data is not there; the word can be saved anyway.
    public var available: Bool
    /// The entry of the learner with this lemma ("Already in your dictionary").
    public var entryId: UUID?

    public init(lemma: String, data: WordData, available: Bool, entryId: UUID? = nil) {
        self.lemma = lemma
        self.data = data
        self.available = available
        self.entryId = entryId
    }
}

/// Where a saved word came from: the item set and its title ("from: Longevity essay").
public struct WordSource: Sendable, Equatable {
    public var itemSetId: UUID?
    public var label: String?

    public init(itemSetId: UUID? = nil, label: String? = nil) {
        self.itemSetId = itemSetId
        self.label = label
    }
}

/// A word to save with the sentence it was met in.
public struct NewWord: Sendable, Equatable {
    public var term: String
    public var context: String?
    public var source: WordSource

    public init(term: String, context: String? = nil, source: WordSource = WordSource()) {
        self.term = term
        self.context = context
        self.source = source
    }
}

public struct EntryContext: Sendable, Equatable {
    public var sentence: String
    public var sourceLabel: String

    public init(sentence: String, sourceLabel: String) {
        self.sentence = sentence
        self.sourceLabel = sourceLabel
    }
}

/// The FSRS card of an entry.
public struct CardSummary: Sendable, Equatable {
    public var id: UUID
    public var state: CardState
    public var due: Date
    /// Days until the probability to recall drops to 90%.
    public var stability: Double
    public var suspended: Bool

    public init(id: UUID, state: CardState, due: Date, stability: Double, suspended: Bool = false) {
        self.id = id
        self.state = state
        self.due = due
        self.stability = stability
        self.suspended = suspended
    }
}

/// `VocabularyEntry` (docs/05-api-contracts.md §6.10).
public struct VocabularyEntry: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var lemma: String
    public var data: WordData
    public var note: String?
    public var contexts: [EntryContext]
    public var origin: EntryOrigin
    public var wordSetId: UUID?
    /// False while the dictionary data is still being made.
    public var enriched: Bool
    public var status: VocabularyStatus
    public var card: CardSummary
    public var version: Int
    /// Only in the answer to a save: the lemma was there already (AC-15.01.3).
    public var alreadyInDictionary: Bool

    public init(
        id: UUID,
        lemma: String,
        data: WordData,
        note: String? = nil,
        contexts: [EntryContext] = [],
        origin: EntryOrigin = .tap,
        wordSetId: UUID? = nil,
        enriched: Bool = true,
        status: VocabularyStatus,
        card: CardSummary,
        version: Int = 0,
        alreadyInDictionary: Bool = false,
    ) {
        self.id = id
        self.lemma = lemma
        self.data = data
        self.note = note
        self.contexts = contexts
        self.origin = origin
        self.wordSetId = wordSetId
        self.enriched = enriched
        self.status = status
        self.card = card
        self.version = version
        self.alreadyInDictionary = alreadyInDictionary
    }

    /// "from: Longevity essay" of the latest context.
    public var sourceText: String? {
        contexts.last.map { "from: \($0.sourceLabel)" }
    }
}

/// "My words" filters (AC-15.06.1).
public struct EntryFilter: Sendable, Equatable {
    public var query: String?
    public var status: VocabularyStatus?
    public var origin: EntryOrigin?
    public var wordSetId: UUID?
    public var due: Bool

    public init(
        query: String? = nil,
        status: VocabularyStatus? = nil,
        origin: EntryOrigin? = nil,
        wordSetId: UUID? = nil,
        due: Bool = false,
    ) {
        self.query = query
        self.status = status
        self.origin = origin
        self.wordSetId = wordSetId
        self.due = due
    }
}

public struct EntryPage: Sendable, Equatable {
    public var entries: [VocabularyEntry]
    public var total: Int

    public init(entries: [VocabularyEntry], total: Int) {
        self.entries = entries
        self.total = total
    }
}

/// A change of an entry; nil fields stay as they are, an empty translation removes it.
public struct EntryPatch: Sendable, Equatable {
    public var translation: String?
    public var note: String?
    public var suspended: Bool?

    public init(translation: String? = nil, note: String? = nil, suspended: Bool? = nil) {
        self.translation = translation
        self.note = note
        self.suspended = suspended
    }
}

public struct WordBatch: Sendable, Equatable {
    public var added: Int
    public var alreadyInDictionary: Int

    public init(added: Int, alreadyInDictionary: Int) {
        self.added = added
        self.alreadyInDictionary = alreadyInDictionary
    }
}

/// Seconds to the next showing after each grade: the "10m", "1d", "3d", "8d" under the buttons.
public struct ReviewIntervals: Sendable, Equatable {
    public var again: Int
    public var hard: Int
    public var good: Int
    public var easy: Int

    public init(again: Int, hard: Int, good: Int, easy: Int) {
        self.again = again
        self.hard = hard
        self.good = good
        self.easy = easy
    }

    public func seconds(_ rating: Rating) -> Int {
        switch rating {
        case .again: again
        case .hard: hard
        case .good: good
        case .easy: easy
        }
    }
}

/// A card of a review session (AC-15.03.2).
public struct ReviewCard: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var entryId: UUID
    public var lemma: String
    public var data: WordData
    /// The sentence of the `CLOZE` format.
    public var contextSentence: String?
    public var format: CardFormat
    public var card: CardSummary
    public var intervals: ReviewIntervals

    public init(
        id: UUID,
        entryId: UUID,
        lemma: String,
        data: WordData,
        contextSentence: String? = nil,
        format: CardFormat,
        card: CardSummary,
        intervals: ReviewIntervals,
    ) {
        self.id = id
        self.entryId = entryId
        self.lemma = lemma
        self.data = data
        self.contextSentence = contextSentence
        self.format = format
        self.card = card
        self.intervals = intervals
    }
}

/// The queue of the day: due cards plus the new ones (AC-15.03.1).
public struct DueCards: Sendable, Equatable {
    public var dueCount: Int
    public var newCount: Int
    public var cards: [ReviewCard]

    public init(dueCount: Int, newCount: Int, cards: [ReviewCard]) {
        self.dueCount = dueCount
        self.newCount = newCount
        self.cards = cards
    }
}

public struct ReviewSession: Sendable, Equatable {
    public var id: UUID
    public var completed: Bool
    public var planned: Int
    public var reviewed: Int
    /// "next in 6 h" after the session.
    public var nextDueInSeconds: Int?
    public var cards: [ReviewCard]

    public init(
        id: UUID,
        completed: Bool,
        planned: Int,
        reviewed: Int,
        nextDueInSeconds: Int? = nil,
        cards: [ReviewCard] = [],
    ) {
        self.id = id
        self.completed = completed
        self.planned = planned
        self.reviewed = reviewed
        self.nextDueInSeconds = nextDueInSeconds
        self.cards = cards
    }
}

/// A Collins Vocabulary unit as a word set (US-15.04).
public struct WordSetSummary: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var unitNo: Int
    public var title: String
    public var theme: String
    public var wordsTotal: Int
    public var inDictionary: Int
    public var learned: Int

    public init(id: UUID, unitNo: Int, title: String, theme: String, wordsTotal: Int, inDictionary: Int, learned: Int) {
        self.id = id
        self.unitNo = unitNo
        self.title = title
        self.theme = theme
        self.wordsTotal = wordsTotal
        self.inDictionary = inDictionary
        self.learned = learned
    }

    /// "20 words · 8 learned".
    public var countsText: String {
        "\(wordsTotal) words · \(learned) learned"
    }
}

public struct WordSetWord: Sendable, Equatable {
    public var lemma: String
    public var partOfSpeech: String
    public var definition: String
    public var example: String?
    public var ipa: String?

    public init(lemma: String, partOfSpeech: String, definition: String, example: String? = nil, ipa: String? = nil) {
        self.lemma = lemma
        self.partOfSpeech = partOfSpeech
        self.definition = definition
        self.example = example
        self.ipa = ipa
    }
}

public struct WordSet: Sendable, Equatable {
    public var summary: WordSetSummary
    public var words: [WordSetWord]

    public init(summary: WordSetSummary, words: [WordSetWord]) {
        self.summary = summary
        self.words = words
    }
}

/// A key word of a text (AC-15.02.1).
public struct WordSuggestion: Sendable, Equatable {
    public var lemma: String
    public var partOfSpeech: String?
    public var definition: String?
    public var sentence: String?

    public init(lemma: String, partOfSpeech: String? = nil, definition: String? = nil, sentence: String? = nil) {
        self.lemma = lemma
        self.partOfSpeech = partOfSpeech
        self.definition = definition
        self.sentence = sentence
    }
}
