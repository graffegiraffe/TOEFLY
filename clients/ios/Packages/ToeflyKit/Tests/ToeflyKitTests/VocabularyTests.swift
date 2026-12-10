import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

@Suite("Vocabulary: labels, the cloze and the review queue")
struct VocabularyLogicTests {
    @Test("AC-15.03.2 intervals under the grade buttons and the summary of a session")
    func ac15032Labels() {
        #expect(VocabularyText.interval(0) == "now")
        #expect(VocabularyText.interval(60) == "1m")
        #expect(VocabularyText.interval(600) == "10m")
        #expect(VocabularyText.interval(7200) == "2h")
        #expect(VocabularyText.interval(259_200) == "3d")
        #expect(VocabularyText.interval(90 * 86400) == "3mo")
        #expect(VocabularyText.interval(400 * 86400) == "1y")
        #expect(VocabularyText.spokenInterval(60) == "in 1 minute")
        #expect(VocabularyText.spokenInterval(7200) == "in 2 hours")
        #expect(VocabularyText.spokenInterval(86400) == "in 1 day")
        #expect(VocabularyText.nextIn(21600) == "6 h")
        #expect(VocabularyText.nextIn(300) == "5 min")
        #expect(VocabularyText.nextIn(86400) == "1 day")
        #expect(VocabularyText.nextIn(3 * 86400) == "3 days")
    }

    @Test("AC-15.06.3 the four stability dots: New 0, Learning 1, Review 2–3, Mastered 4")
    func ac15063Dots() {
        #expect(VocabularyText.stabilityDots(.new, stability: 0) == 0)
        #expect(VocabularyText.stabilityDots(.learning, stability: 1) == 1)
        #expect(VocabularyText.stabilityDots(.review, stability: 8) == 2)
        #expect(VocabularyText.stabilityDots(.review, stability: 30) == 3)
        #expect(VocabularyText.stabilityDots(.review, stability: 95) == 4)
        #expect(VocabularyText.stabilityDots(.mastered, stability: 120) == 4)
    }

    @Test("AC-15.03.2 the cloze cuts the word or its inflected form out of the sentence")
    func ac15032Cloze() throws {
        let cut = try #require(VocabularyText.cloze("Coral cover declined after the heat wave.", lemma: "decline"))
        #expect(cut.before == "Coral cover ")
        #expect(cut.after == " after the heat wave.")
        #expect(VocabularyText.cloze("Nothing here.", lemma: "habitat") == nil)
        #expect(VocabularyText.cloze(nil, lemma: "habitat") == nil)
    }

    @Test("AC-15.03.5 Again brings a card back after the others; with only waiting cards the earliest shows at once")
    func ac15035Queue() {
        let (first, second) = (UUID(), UUID())
        var queue = ReviewQueue([first, second])
        #expect(queue.current(now: testNow) == first)
        queue.answer(first, learning: true, dueAt: testNow.addingTimeInterval(60))
        #expect(queue.current(now: testNow) == second, "the other card comes first")
        queue.answer(second, learning: false, dueAt: testNow.addingTimeInterval(86400))
        #expect(queue.current(now: testNow) == first, "learn ahead: the session never stalls")
        #expect(!queue.finished)
        #expect(queue.done == 2 && queue.shown == 2 && queue.total == 2)
        queue.answer(first, learning: false, dueAt: testNow.addingTimeInterval(86400))
        #expect(queue.finished)
        #expect(queue.current(now: testNow) == nil)
    }

    @Test("AC-15.01.1 every word of a reading text has a link that gives the word back, accents included")
    func ac15011Links() throws {
        for word in ["café", "naïve", "don't", "well-known", "Zürich", "gym"] {
            let url = try #require(WordLookupViewModel.link(word), "\(word) has a link")
            #expect(WordLookupViewModel.term(from: url) == word)
        }
        #expect(try WordLookupViewModel.term(from: #require(URL(string: "https://toefly.app/?term=x"))) == nil)
    }

    @Test("AC-15.01.1 a tap selects a word; the sentence around it becomes the context")
    func ac15011Term() {
        #expect(WordLookupViewModel.term("“heat,") == "heat")
        #expect(WordLookupViewModel.term("1990") == nil)
        #expect(WordLookupViewModel.term("well-known") == "well-known")
        let text = "Cities are warm.  Dark roofs absorb heat during the day! Parks help."
        #expect(WordLookupViewModel.sentence(in: text, around: "absorb") == "Dark roofs absorb heat during the day!")
        #expect(WordLookupViewModel.sentence(in: text, around: "snow") == nil)
    }
}

@Suite("Vocabulary screens")
@MainActor
struct VocabularyTests {
    @Test("AC-15.03.1 AC-15.03.3 a review: show the answer, grade with the intervals, Again returns, the summary")
    func ac15031Review() async throws {
        let fixture = LearningFixture()
        let model = ReviewSessionViewModel(repository: fixture.vocabulary)
        let completed = Box(false)
        model.onCompleted = { completed.value = true }
        await model.start()
        #expect(model.stage == .reviewing)
        #expect(model.progressText == "1 of 3")
        let first = try #require(model.card)
        #expect(VocabularyText.interval(first.intervals.again) == "1m")
        #expect(VocabularyText.interval(first.intervals.good) == "3d")
        await model.grade(.good)
        #expect(model.card?.id == first.id, "grades wait for the answer")
        model.reveal()
        await model.grade(.again)
        #expect(model.card?.id != first.id, "Again returns after the other cards")
        #expect(model.progressText == "2 of 3")
        while model.stage == .reviewing {
            model.reveal()
            await model.grade(.good)
        }
        #expect(model.summaryTitle == "Well done")
        #expect(model.summaryText == "3 reviewed · next in 6 h")
        #expect(completed.value)
    }

    @Test("docs/07 §5.14 iOS: a swipe right is Good, a swipe left is Again; before the answer a swipe shows it")
    func swipes() async throws {
        let fixture = LearningFixture()
        let model = ReviewSessionViewModel(repository: fixture.vocabulary)
        await model.start()
        let first = try #require(model.card)
        await model.swipe(right: true)
        #expect(model.revealed)
        #expect(model.card?.id == first.id)
        await model.swipe(right: false)
        let again = try #require(try await fixture.vocabulary.entry(id: first.entryId))
        #expect(again.status == .learning)
        let second = try #require(model.card)
        model.reveal()
        await model.swipe(right: true)
        #expect(try await fixture.vocabulary.entry(id: second.entryId).card.state == .review)
    }

    @Test("AC-15.03.4 with nothing due the session completes at once")
    func ac15034Empty() async {
        let fixture = LearningFixture()
        let first = ReviewSessionViewModel(repository: fixture.vocabulary)
        await first.start()
        while first.stage == .reviewing {
            first.reveal()
            await first.grade(.easy)
        }
        let empty = ReviewSessionViewModel(repository: fixture.vocabulary)
        await empty.start()
        #expect(empty.summaryTitle == "Nothing to review today")
        #expect(empty.summaryText == "0 reviewed · next in 6 h")
    }

    @Test("A failed grade keeps the card and says so")
    func failedGrade() async throws {
        let fixture = LearningFixture()
        let flaky = FlakyVocabulary(inner: fixture.vocabulary)
        let model = ReviewSessionViewModel(repository: flaky)
        await model.start()
        let card = try #require(model.card)
        flaky.failGrades = true
        model.reveal()
        await model.grade(.good)
        #expect(model.gradeError == .offline)
        #expect(model.card?.id == card.id)
        flaky.failGrades = false
        await model.grade(.good)
        #expect(model.card?.id != card.id)
        let failing = ReviewSessionViewModel(repository: FailingVocabulary())
        await failing.start()
        #expect(failing.stage == .failed(.offline))
        await failing.retry()
        #expect(failing.stage == .failed(.offline))
    }

    @Test("AC-15.06.1 My words: search, Due today, My words, Learned and the Collins units")
    func ac15061List() async {
        let fixture = LearningFixture()
        let model = VocabularyListViewModel(repository: fixture.vocabulary)
        await model.load()
        #expect(model.entries.count == 6)
        #expect(model.totalText == "6 words")
        #expect(model.title(.due) == "Due today (2)")
        #expect(model.reviewTitle == "Review 3 words")
        await model.select(.due)
        #expect(Set(model.entries.map(\.lemma)) == ["abundant", "decline", "habitat"])
        await model.select(.mine)
        #expect(Set(model.entries.map(\.lemma)) == ["sustain", "abundant", "fluctuate"])
        await model.select(.learned)
        #expect(model.entries.map(\.lemma) == ["organism"])
        await model.select(.units)
        #expect(model.wordSets.map(\.countsText) == ["5 words · 1 learned", "3 words · 0 learned"])
        await model.select(.all)
        model.query = "abun"
        await model.load()
        #expect(model.entries.map(\.lemma) == ["abundant"])
        #expect(model.entries.first?.sourceText == "from: Coral reefs")
        model.query = "zz"
        await model.load()
        #expect(model.entries.isEmpty && model.emptyTitle == "No words match" && model.emptyText == nil)
        let failing = VocabularyListViewModel(repository: FailingVocabulary())
        await failing.load()
        #expect(failing.loadState == .failed(.offline))
        #expect(failing.emptyTitle == "Your dictionary is empty")
    }

    @Test("AC-15.06.1 the dictionary reads every page, not only the first hundred words")
    func ac15061Pages() async throws {
        let entry = { (lemma: String) in
            #"{"id":""# + UUID().uuidString.lowercased() + #"","lemma":""# + lemma + #"","data":{},"contexts":[],"#
                + #""origin":"TAP","enriched":true,"status":"NEW","card":{"id":""# + UUID().uuidString.lowercased()
                + #"","state":"NEW","due":"2026-11-18T12:02:22.5Z","stability":0,"difficulty":5,"reps":0,"lapses":0,"#
                + #""suspended":false},"createdAt":"2026-11-18T12:02:22Z","updatedAt":"2026-11-18T12:02:22Z","#
                + #""version":1}"#
        }
        let first = #"{"items":["# + entry("abate")
            + #"],"page":{"hasMore":true,"limit":100,"nextCursor":"c2"},"total":2}"#
        let second = #"{"items":["# + entry("zeal") + #"],"page":{"hasMore":false,"limit":100},"total":2}"#
        let transport = ScriptedTransport(replies: [(200, first), (200, second)])
        let clients = APIClients(configuration: .local, transport: transport, tokens: StaticTokens())
        let page = try await LiveVocabularyRepository(client: clients.vocabulary).entries(EntryFilter())
        #expect(page.entries.map(\.lemma) == ["abate", "zeal"])
        #expect(page.total == 2)
        let paths = await transport.paths
        #expect(paths.count == 2)
        #expect(paths.last?.contains("cursor=c2") == true)
    }

    @Test("AC-15.06.2 a word: translation and note, Suspend and Resume, Delete with a confirmation")
    func ac15062Word() async throws {
        let fixture = LearningFixture()
        let list = try await fixture.vocabulary.entries(EntryFilter(query: "sustain"))
        let id = try #require(list.entries.first?.id)
        let model = WordDetailViewModel(entryId: id, repository: fixture.vocabulary)
        let changed = Box(0)
        model.onChanged = { changed.value += 1 }
        await model.load()
        #expect(model.entry?.data.ipa == "/səˈsteɪn/")
        #expect(model.statusText == "Review")
        #expect(model.dots == 2)
        await model.save(translation: "поддерживать, сохранять", note: "Use with energy")
        #expect(model.entry?.data.translation == "поддерживать, сохранять")
        #expect(model.entry?.note == "Use with energy")
        await model.save(translation: "поддерживать, сохранять", note: "Use with energy")
        #expect(changed.value == 1, "an unchanged form sends nothing")
        await model.toggleSuspended()
        #expect(model.statusText == "Suspended")
        await model.toggleSuspended()
        #expect(model.entry?.card.suspended == false)
        // Another device changed the word: 412, the fresh copy is read.
        let stale = try #require(model.entry)
        _ = try await fixture.vocabulary.update(stale, patch: EntryPatch(note: "elsewhere"))
        await model.save(translation: "x", note: "y")
        #expect(model.error?.message == "This word changed on another device. Check it and try again.")
        #expect(model.entry?.note == "elsewhere")
        model.isConfirmingDelete = true
        await model.delete()
        #expect(model.loadState == .deleted)
        #expect(!model.isConfirmingDelete)
        #expect(try await fixture.vocabulary.entries(EntryFilter()).total == 5)
    }

    @Test("docs/07 §5.14 a word's examples: the newest contexts first, no sentence twice, two lines at most")
    func wordExamples() async throws {
        let fixture = LearningFixture()
        let list = try await fixture.vocabulary.entries(EntryFilter(query: "sustain"))
        let id = try #require(list.entries.first?.id)
        let model = WordDetailViewModel(entryId: id, repository: fixture.vocabulary)
        await model.load()
        // The dictionary example is the sentence the word was saved from: it shows once, with its source.
        let saved = WordDetailViewModel.Example(
            sentence: "Cities need parks to sustain cool air.",
            source: "Urban heat islands",
        )
        #expect(model.examples == [saved])
        var entry = try #require(model.entry)
        entry.contexts = [
            EntryContext(sentence: "Old sentence.", sourceLabel: "Unit 1"),
            EntryContext(sentence: "New sentence.", sourceLabel: "Unit 2"),
        ]
        entry.data.example = "Another example."
        #expect(WordDetailViewModel.examples(of: entry).map(\.sentence) == ["New sentence.", "Old sentence."])
        entry.contexts = [EntryContext(sentence: "Seen once. ", sourceLabel: "Unit 1")]
        entry.data.example = "seen once."
        #expect(WordDetailViewModel.examples(of: entry) == [.init(sentence: "Seen once. ", source: "Unit 1")])
        entry.contexts = []
        #expect(WordDetailViewModel.examples(of: entry) == [.init(sentence: "seen once.", source: nil)])
    }

    @Test("AC-15.04.1 AC-15.04.2 a Collins unit: the table of its words and adding the missing ones")
    func ac15041Unit() async throws {
        let fixture = LearningFixture()
        let id = try #require(UUID(uuidString: FixtureVocabulary.unitThreeId))
        let model = WordSetViewModel(wordSetId: id, repository: fixture.vocabulary)
        await model.load()
        #expect(model.title == "Unit 3 · Life Science")
        #expect(model.wordSet?.words.first?.lemma == "habitat")
        #expect(model.wordSet?.words.first?.ipa == "/ˈhæbɪtæt/")
        #expect(model.enrollTitle == "Add 3 words to my dictionary")
        await model.enroll()
        #expect(model.message == "Added 3 words to your dictionary")
        #expect(model.enrollTitle == nil)
        await model.enroll()
        #expect(model.message == "All the words are already in your dictionary")
        let missing = WordSetViewModel(wordSetId: UUID(), repository: fixture.vocabulary)
        await missing.load()
        #expect(missing.loadState == .failed(.server(status: 404, title: "Request failed", traceId: "fixture-trace")))
    }

    @Test("AC-15.01.1 AC-15.01.2 AC-15.01.3 the card of a tapped word, Save word, Already in your dictionary")
    func ac15011Lookup() async throws {
        let fixture = LearningFixture()
        let source = WordSource(label: "Urban heat islands")
        let known = WordLookupViewModel(term: "decline", context: nil, source: source, repository: fixture.vocabulary)
        await known.load()
        #expect(known.savedText == "Already in your dictionary")
        #expect(!known.canSave)
        let fresh = WordLookupViewModel(
            term: "mitigate",
            context: "Trees mitigate the heat.",
            source: source,
            repository: fixture.vocabulary,
        )
        await fresh.load()
        guard case let .card(card) = fresh.state else {
            Issue.record("the card opens")
            return
        }
        #expect(card.data.translation == "смягчать")
        #expect(card.available)
        await fresh.save()
        #expect(fresh.savedText == "Saved to your dictionary")
        let entry = try #require(try await fixture.vocabulary.entries(EntryFilter(query: "mitigate")).entries.first)
        #expect(entry.contexts.first?.sentence == "Trees mitigate the heat.")
        #expect(entry.sourceText == "from: Urban heat islands")
        #expect(entry.status == .new)
        let again = try await fixture.vocabulary.add(NewWord(term: "Mitigate", context: "Parks mitigate it."))
        #expect(again.alreadyInDictionary)
        #expect(again.contexts.count == 2)
        let unknown = WordLookupViewModel(term: "xyzzy", context: nil, source: source, repository: fixture.vocabulary)
        await unknown.load()
        #expect(unknown.canSave, "a word without dictionary data can be saved anyway")
        let failing = WordLookupViewModel(term: "x", context: nil, source: source, repository: FailingVocabulary())
        await failing.load()
        #expect(failing.state == .failed(.offline))
        #expect(!failing.canSave)
    }

    @Test("AC-15.02.1 AC-15.02.2 key words of a text and Add all")
    func ac15021KeyWords() async {
        let fixture = LearningFixture()
        let model = KeyWordsViewModel(itemSetId: UUID(), label: "Urban heat islands", repository: fixture.vocabulary)
        await model.load()
        #expect(model.words.map(\.lemma) == ["absorb", "dense", "mitigate", "sustain", "fluctuate"])
        await model.addAll()
        #expect(model.addedText == "Added 3 words to your dictionary")
        await model.addAll()
        #expect(model.addedText == "All the key words are in your dictionary")
        let unavailable = KeyWordsViewModel(itemSetId: UUID(), label: nil, repository: FailingVocabulary())
        await unavailable.load()
        #expect(unavailable.unavailable && unavailable.words.isEmpty)
    }

    @Test("AC-15.01.1 AC-15.02.1 the review of a Reading set shows its text for word cards and its key words")
    func ac15011ReviewText() async throws {
        let fixture = fixtureRepositories(.withPlan)
        let week = try await fixture.planning.week(id: weekThree)
        let done = try #require(week.tasks.first { $0.title == "Daily life: Campus Gym Email" })
        let model = try ReviewViewModel(attemptId: #require(done.lastAttemptId), repository: fixture.practice)
        await model.load()
        #expect(model.readingText.first == "Starting Monday, the campus gym will open at 6 am instead of 7 am.")
        #expect(model.readingText.count == 3)
        #expect(model.sourceTitle != nil)
        #expect(model.keyWordsItemSetId == done.itemSetId)
        let words = try #require(week.tasks.first { $0.title == "Build a sentence: Practice 3" })
        let writing = try ReviewViewModel(attemptId: #require(words.lastAttemptId), repository: fixture.practice)
        await writing.load()
        #expect(writing.readingText.isEmpty && writing.keyWordsItemSetId == nil)
    }

    @Test("docs/07 §5.14 Today shows the vocabulary review from vocabulary-service")
    func todayCard() async {
        let fixture = LearningFixture()
        let today = TodayViewModel(planning: fixture.planning, vocabulary: fixture.vocabulary, now: { testNow })
        await today.load()
        #expect(today.vocabularyCard?.detail == "2 to review · 1 new")
        #expect(today.vocabularyCard?.button == "Review 3 words")
        #expect(today.vocabularyText == nil)
    }

    @Test("AC-15.03.4 a VOCABULARY_REVIEW task opens the review, a unit task its word set; no lookup in an exam")
    func routes() async throws {
        let fixture = LearningFixture(.examInProgress)
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixtureRepositories(.withPlan).practice,
            learning: fixture.services(),
        )
        await app.start()
        let review = WeekTask(
            id: UUID(),
            title: "Review",
            section: .vocabulary,
            kind: .vocabularyReview,
            status: .pending,
            estimatedMinutes: 5,
        )
        #expect(app.route(for: review) == .vocabularyReview(weekTaskId: review.id))
        let unit = try await fixture.task("Collins Vocabulary Unit 3: Life Science")
        #expect(try app.route(for: unit) == .wordSet(#require(UUID(uuidString: FixtureVocabulary.unitThreeId))))
        #expect(app.examRunner != nil)
        #expect(app.wordLookupModel(term: "heat", context: nil, source: WordSource()) == nil, "AC-15.01.4")
        await app.examRunner?.exit()
        #expect(app.wordLookupModel(term: "heat", context: nil, source: WordSource()) != nil)
        #expect(app.vocabularyListModel() != nil)
        #expect(app.wordSetModel(UUID()) != nil)
        #expect(app.wordDetailModel(UUID()) != nil)
        #expect(app.keyWordsModel(itemSetId: UUID(), label: nil) != nil)
        let session = try #require(app.reviewSessionModel(weekTaskId: review.id))
        #expect(session.weekTaskId == review.id)
    }
}

/// vocabulary-service that fails grades on demand.
final class FlakyVocabulary: VocabularyRepository, @unchecked Sendable {
    let inner: any VocabularyRepository
    private let lock = NSLock()
    private var _failGrades = false

    init(inner: any VocabularyRepository) {
        self.inner = inner
    }

    var failGrades: Bool {
        get { lock.withLock { _failGrades } }
        set { lock.withLock { _failGrades = newValue } }
    }

    func lookup(term: String, context: String?) async throws(APIError) -> WordCard {
        try await inner.lookup(term: term, context: context)
    }

    func add(_ word: NewWord) async throws(APIError) -> VocabularyEntry {
        try await inner.add(word)
    }

    func addAll(_ words: [NewWord], source: WordSource) async throws(APIError) -> WordBatch {
        try await inner.addAll(words, source: source)
    }

    func entries(_ filter: EntryFilter) async throws(APIError) -> EntryPage {
        try await inner.entries(filter)
    }

    func entry(id: UUID) async throws(APIError) -> VocabularyEntry {
        try await inner.entry(id: id)
    }

    func update(_ entry: VocabularyEntry, patch: EntryPatch) async throws(APIError) -> VocabularyEntry {
        try await inner.update(entry, patch: patch)
    }

    func delete(entryId: UUID) async throws(APIError) {
        try await inner.delete(entryId: entryId)
    }

    func dueCards() async throws(APIError) -> DueCards {
        try await inner.dueCards()
    }

    func startReview(weekTaskId: UUID?) async throws(APIError) -> ReviewSession {
        try await inner.startReview(weekTaskId: weekTaskId)
    }

    func grade(cardId: UUID, rating: Rating, sessionId: UUID, sequenceNo: Int, elapsedMs: Int) async throws(APIError)
        -> ReviewCard {
        if failGrades {
            throw .offline
        }
        return try await inner.grade(
            cardId: cardId,
            rating: rating,
            sessionId: sessionId,
            sequenceNo: sequenceNo,
            elapsedMs: elapsedMs,
        )
    }

    func completeReview(sessionId: UUID) async throws(APIError) -> ReviewSession {
        try await inner.completeReview(sessionId: sessionId)
    }

    func wordSets() async throws(APIError) -> [WordSetSummary] {
        try await inner.wordSets()
    }

    func wordSet(id: UUID) async throws(APIError) -> WordSet {
        try await inner.wordSet(id: id)
    }

    func enroll(wordSetId: UUID) async throws(APIError) -> Int {
        try await inner.enroll(wordSetId: wordSetId)
    }

    func suggestions(itemSetId: UUID) async throws(APIError) -> [WordSuggestion] {
        try await inner.suggestions(itemSetId: itemSetId)
    }
}

/// vocabulary-service without a network.
struct FailingVocabulary: VocabularyRepository {
    func lookup(term _: String, context _: String?) async throws(APIError) -> WordCard {
        throw .offline
    }

    func add(_: NewWord) async throws(APIError) -> VocabularyEntry {
        throw .offline
    }

    func addAll(_: [NewWord], source _: WordSource) async throws(APIError) -> WordBatch {
        throw .offline
    }

    func entries(_: EntryFilter) async throws(APIError) -> EntryPage {
        throw .offline
    }

    func entry(id _: UUID) async throws(APIError) -> VocabularyEntry {
        throw .offline
    }

    func update(_: VocabularyEntry, patch _: EntryPatch) async throws(APIError) -> VocabularyEntry {
        throw .offline
    }

    func delete(entryId _: UUID) async throws(APIError) {
        throw .offline
    }

    func dueCards() async throws(APIError) -> DueCards {
        throw .offline
    }

    func startReview(weekTaskId _: UUID?) async throws(APIError) -> ReviewSession {
        throw .offline
    }

    func grade(cardId _: UUID, rating _: Rating, sessionId _: UUID, sequenceNo _: Int, elapsedMs _: Int)
        async throws(APIError) -> ReviewCard {
        throw .offline
    }

    func completeReview(sessionId _: UUID) async throws(APIError) -> ReviewSession {
        throw .offline
    }

    func wordSets() async throws(APIError) -> [WordSetSummary] {
        throw .offline
    }

    func wordSet(id _: UUID) async throws(APIError) -> WordSet {
        throw .offline
    }

    func enroll(wordSetId _: UUID) async throws(APIError) -> Int {
        throw .offline
    }

    func suggestions(itemSetId _: UUID) async throws(APIError) -> [WordSuggestion] {
        throw .offline
    }
}
