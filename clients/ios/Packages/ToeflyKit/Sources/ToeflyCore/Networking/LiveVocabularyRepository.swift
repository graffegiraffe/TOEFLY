import Foundation
import OpenAPIRuntime
import VocabularyAPI

public struct LiveVocabularyRepository: VocabularyRepository {
    private typealias Schemas = VocabularyAPI.Components.Schemas

    private let client: VocabularyAPI.Client
    private let makeKey: @Sendable () -> String

    public init(
        client: VocabularyAPI.Client,
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.client = client
        self.makeKey = makeKey
    }

    public func lookup(term: String, context: String?) async throws(APIError) -> WordCard {
        try await call {
            let output = try await client.lookupWord(query: .init(term: term, context: context))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            let card = try ok.body.json
            return WordCard(
                lemma: card.lemma,
                data: VocabularyMapping.data(card.data),
                available: card.available,
                entryId: card.entryId.flatMap(UUID.init(uuidString:)),
            )
        }
    }

    public func add(_ word: NewWord) async throws(APIError) -> VocabularyEntry {
        try await call {
            let output = try await client.addVocabularyEntry(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(
                    term: word.term,
                    context: word.context,
                    sourceRef: VocabularyMapping.source(word.source),
                    origin: .tap,
                )),
            )
            switch output {
            case let .created(created): return try VocabularyMapping.entry(created.body.json)
            case let .ok(ok): return try VocabularyMapping.entry(ok.body.json)
            default: throw APIError.unexpected
            }
        }
    }

    public func addAll(_ words: [NewWord], source: WordSource) async throws(APIError) -> WordBatch {
        try await call {
            let output = try await client.addVocabularyEntries(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(
                    words: words.map { .init(term: $0.term, context: $0.context) },
                    sourceRef: VocabularyMapping.source(source),
                    origin: .keyWords,
                )),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            let batch = try ok.body.json
            return WordBatch(added: batch.added, alreadyInDictionary: batch.alreadyInDictionary)
        }
    }

    /// Every page of the filter: the list shows the whole dictionary, not its first hundred words.
    public func entries(_ filter: EntryFilter) async throws(APIError) -> EntryPage {
        try await call {
            var entries: [VocabularyEntry] = []
            var total = 0
            var cursor: String?
            for _ in 0 ..< Self.maxPages {
                let output = try await client.listVocabularyEntries(query: .init(
                    q: filter.query,
                    status: filter.status.flatMap { Schemas.VocabularyStatus(rawValue: $0.rawValue) },
                    origin: filter.origin.flatMap { Schemas.EntryOrigin(rawValue: $0.rawValue) },
                    wordSetId: filter.wordSetId?.lowercased,
                    due: filter.due ? true : nil,
                    limit: 100,
                    cursor: cursor,
                ))
                guard case let .ok(ok) = output else { throw APIError.unexpected }
                let page = try ok.body.json
                entries += try page.items.map(VocabularyMapping.entry)
                total = page.total
                guard page.page.hasMore, let next = page.page.nextCursor else { break }
                cursor = next
            }
            return EntryPage(entries: entries, total: total)
        }
    }

    /// 2000 words; a dictionary beyond that is searched rather than scrolled.
    static let maxPages = 20

    public func entry(id: UUID) async throws(APIError) -> VocabularyEntry {
        try await call {
            let output = try await client.getVocabularyEntry(path: .init(entryId: id.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try VocabularyMapping.entry(ok.body.json)
        }
    }

    public func update(_ entry: VocabularyEntry, patch: EntryPatch) async throws(APIError) -> VocabularyEntry {
        try await call {
            let output = try await client.updateVocabularyEntry(
                path: .init(entryId: entry.id.lowercased),
                headers: .init(ifMatch: "\"\(entry.version)\""),
                body: .json(.init(translationRu: patch.translation, note: patch.note, suspended: patch.suspended)),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try VocabularyMapping.entry(ok.body.json)
        }
    }

    public func delete(entryId: UUID) async throws(APIError) {
        try await call {
            let output = try await client.deleteVocabularyEntry(path: .init(entryId: entryId.lowercased))
            guard case .noContent = output else { throw APIError.unexpected }
        }
    }

    public func dueCards() async throws(APIError) -> DueCards {
        try await call {
            guard case let .ok(ok) = try await client.listDueReviewCards() else { throw APIError.unexpected }
            let list = try ok.body.json
            return try DueCards(
                dueCount: list.dueCount,
                newCount: list.newCount,
                cards: list.items.map(VocabularyMapping.card),
            )
        }
    }

    public func startReview(weekTaskId: UUID?) async throws(APIError) -> ReviewSession {
        try await call {
            let output = try await client.startReviewSession(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(weekTaskId: weekTaskId?.lowercased)),
            )
            guard case let .created(created) = output else { throw APIError.unexpected }
            return try VocabularyMapping.session(created.body.json)
        }
    }

    public func grade(
        cardId: UUID,
        rating: Rating,
        sessionId: UUID,
        sequenceNo: Int,
        elapsedMs: Int,
    ) async throws(APIError) -> ReviewCard {
        try await call {
            let output = try await client.reviewCard(
                path: .init(cardId: cardId.lowercased),
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(
                    rating: Schemas.Rating(rawValue: rating.rawValue) ?? .good,
                    reviewSessionId: sessionId.lowercased,
                    sequenceNo: sequenceNo,
                    elapsedMs: min(max(elapsedMs, 0), 3_600_000),
                )),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try VocabularyMapping.card(ok.body.json)
        }
    }

    public func completeReview(sessionId: UUID) async throws(APIError) -> ReviewSession {
        try await call {
            let output = try await client.completeReviewSession(
                path: .init(sessionId: sessionId.lowercased),
                headers: .init(idempotencyKey: makeKey()),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try VocabularyMapping.session(ok.body.json)
        }
    }

    public func wordSets() async throws(APIError) -> [WordSetSummary] {
        try await call {
            guard case let .ok(ok) = try await client.listWordSets() else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap(VocabularyMapping.wordSet)
        }
    }

    public func wordSet(id: UUID) async throws(APIError) -> WordSet {
        try await call {
            let output = try await client.getWordSet(path: .init(wordSetId: id.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            let set = try ok.body.json
            guard let summary = VocabularyMapping.wordSet(set.value1) else { throw APIError.unexpected }
            return WordSet(summary: summary, words: set.value2.words.map {
                WordSetWord(
                    lemma: $0.lemma,
                    partOfSpeech: $0.partOfSpeech,
                    definition: $0.definitionEn,
                    example: $0.exampleEn,
                    ipa: $0.ipa,
                )
            })
        }
    }

    public func enroll(wordSetId: UUID) async throws(APIError) -> Int {
        try await call {
            let output = try await client.enrollWordSet(
                path: .init(wordSetId: wordSetId.lowercased),
                headers: .init(idempotencyKey: makeKey()),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.added
        }
    }

    public func suggestions(itemSetId: UUID) async throws(APIError) -> [WordSuggestion] {
        try await call {
            let output = try await client.suggestWords(body: .json(.init(itemSetId: itemSetId.lowercased)))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.items.map {
                WordSuggestion(
                    lemma: $0.lemma,
                    partOfSpeech: $0.partOfSpeech,
                    definition: $0.definitionEn,
                    sentence: $0.sentence,
                )
            }
        }
    }
}

enum VocabularyMapping {
    typealias Schemas = VocabularyAPI.Components.Schemas

    static func data(_ dto: Schemas.WordData) -> WordData {
        WordData(
            partOfSpeech: dto.partOfSpeech,
            definition: dto.definitionEn,
            example: dto.exampleEn,
            translation: dto.translationRu,
            ipa: dto.ipa,
        )
    }

    static func source(_ source: WordSource) -> Schemas.SourceRef? {
        guard source.itemSetId != nil || source.label != nil else { return nil }
        return Schemas.SourceRef(itemSetId: source.itemSetId?.lowercased, label: source.label)
    }

    static func summary(_ dto: Schemas.CardSummary) throws -> CardSummary {
        guard let id = UUID(uuidString: dto.id) else { throw APIError.unexpected }
        return CardSummary(
            id: id,
            state: CardState(rawValue: dto.state.rawValue) ?? .new,
            due: dto.due,
            stability: dto.stability,
            suspended: dto.suspended,
        )
    }

    static func entry(_ dto: Schemas.VocabularyEntry) throws -> VocabularyEntry {
        guard let id = UUID(uuidString: dto.id) else { throw APIError.unexpected }
        return try VocabularyEntry(
            id: id,
            lemma: dto.lemma,
            data: data(dto.data),
            note: dto.note,
            contexts: dto.contexts.map { EntryContext(sentence: $0.sentence, sourceLabel: $0.sourceLabel) },
            origin: EntryOrigin(rawValue: dto.origin.rawValue) ?? .tap,
            wordSetId: dto.wordSetId.flatMap(UUID.init(uuidString:)),
            enriched: dto.enriched,
            status: VocabularyStatus(rawValue: dto.status.rawValue) ?? .new,
            card: summary(dto.card),
            version: dto.version,
            alreadyInDictionary: dto.alreadyInDictionary ?? false,
        )
    }

    static func card(_ dto: Schemas.ReviewCard) throws -> ReviewCard {
        guard let id = UUID(uuidString: dto.id), let entryId = UUID(uuidString: dto.entryId)
        else { throw APIError.unexpected }
        return try ReviewCard(
            id: id,
            entryId: entryId,
            lemma: dto.lemma,
            data: data(dto.data),
            contextSentence: dto.contextSentence,
            format: CardFormat(rawValue: dto.format.rawValue) ?? .wordToDefinition,
            card: summary(dto.card),
            intervals: ReviewIntervals(
                again: Int(dto.intervals.again),
                hard: Int(dto.intervals.hard),
                good: Int(dto.intervals.good),
                easy: Int(dto.intervals.easy),
            ),
        )
    }

    static func session(_ dto: Schemas.ReviewSession) throws -> ReviewSession {
        guard let id = UUID(uuidString: dto.id) else { throw APIError.unexpected }
        return try ReviewSession(
            id: id,
            completed: dto.status == .completed,
            planned: dto.planned,
            reviewed: dto.reviewed,
            nextDueInSeconds: dto.nextDueInSeconds.map { Int($0) },
            cards: dto.cards.map(card),
        )
    }

    static func wordSet(_ dto: Schemas.WordSetSummary) -> WordSetSummary? {
        UUID(uuidString: dto.id).map {
            WordSetSummary(
                id: $0,
                unitNo: dto.unitNo,
                title: dto.title,
                theme: dto.theme.rawValue,
                wordsTotal: dto.wordsTotal,
                inDictionary: dto.inDictionary,
                learned: dto.learned,
            )
        }
    }
}
