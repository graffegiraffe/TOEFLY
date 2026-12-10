import Foundation

/// The personal dictionary, FSRS reviews, Collins word sets and key words (vocabulary-service,
/// docs/05-api-contracts.md §6.10).
public protocol VocabularyRepository: Sendable {
    /// The card of a tapped word before it is saved (AC-15.01.1).
    func lookup(term: String, context: String?) async throws(APIError) -> WordCard
    /// "Save word" (AC-15.01.2); a lemma already there comes back with `alreadyInDictionary` (AC-15.01.3).
    func add(_ word: NewWord) async throws(APIError) -> VocabularyEntry
    /// "Add all" of the key words (AC-15.02.2).
    func addAll(_ words: [NewWord], source: WordSource) async throws(APIError) -> WordBatch
    func entries(_ filter: EntryFilter) async throws(APIError) -> EntryPage
    func entry(id: UUID) async throws(APIError) -> VocabularyEntry
    /// Translation, note or "Suspend" with `If-Match` (AC-15.06.2).
    func update(_ entry: VocabularyEntry, patch: EntryPatch) async throws(APIError) -> VocabularyEntry
    func delete(entryId: UUID) async throws(APIError)
    /// The queue of today: due cards plus the new ones (AC-15.03.1).
    func dueCards() async throws(APIError) -> DueCards
    func startReview(weekTaskId: UUID?) async throws(APIError) -> ReviewSession
    /// One FSRS grade; `sequenceNo` keeps a repeated request from counting twice (INV-VOC-04).
    func grade(
        cardId: UUID,
        rating: Rating,
        sessionId: UUID,
        sequenceNo: Int,
        elapsedMs: Int,
    ) async throws(APIError) -> ReviewCard
    func completeReview(sessionId: UUID) async throws(APIError) -> ReviewSession
    func wordSets() async throws(APIError) -> [WordSetSummary]
    func wordSet(id: UUID) async throws(APIError) -> WordSet
    /// Adds the words of a unit to the dictionary; a repeat adds nothing (AC-15.04.2).
    func enroll(wordSetId: UUID) async throws(APIError) -> Int
    /// 5–10 key words of the text of an item set (AC-15.02.1); `503` when AI is out.
    func suggestions(itemSetId: UUID) async throws(APIError) -> [WordSuggestion]
}
