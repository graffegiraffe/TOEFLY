import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

/// A tutor repository whose streams the test writes by hand.
final class ScriptedTutor: TutorRepository, @unchecked Sendable {
    private let lock = NSLock()
    var sendError: APIError?
    var firstStream: [ChatStreamItem] = []
    /// The first stream drops after its events instead of ending.
    var drops = true
    var resumed: [ChatStreamItem]?
    private(set) var resumeCalls: [String?] = []
    private(set) var stopped: [UUID] = []
    private(set) var contexts: [ChatContext?] = []
    var holdOpen = false
    var continuation: AsyncThrowingStream<ChatStreamItem, any Error>.Continuation?

    let thread = TutorThread(id: UUID(), title: "New chat", language: .en, lastMessageAt: nil)

    func threads() async throws(APIError) -> [TutorThread] {
        []
    }

    func createThread(context: ChatContext?) async throws(APIError) -> TutorThread {
        lock.withLock { contexts.append(context) }
        return thread
    }

    func messages(threadId _: UUID) async throws(APIError) -> [TutorMessage] {
        []
    }

    func setLanguage(_ language: ExplanationLanguage, threadId _: UUID) async throws(APIError) -> TutorThread {
        TutorThread(id: thread.id, title: thread.title, language: language, lastMessageAt: nil)
    }

    func send(_: String, context: ChatContext?, threadId _: UUID) async throws(APIError)
        -> AsyncThrowingStream<ChatStreamItem, any Error> {
        lock.withLock { contexts.append(context) }
        if let sendError {
            throw sendError
        }
        let (stream, continuation) = AsyncThrowingStream<ChatStreamItem, any Error>.makeStream()
        firstStream.forEach { continuation.yield($0) }
        if holdOpen {
            self.continuation = continuation
        } else if drops {
            continuation.finish(throwing: URLError(.networkConnectionLost))
        } else {
            continuation.finish()
        }
        return stream
    }

    func resume(threadId _: UUID, messageId _: UUID, lastEventId: String?) async throws(APIError)
        -> AsyncThrowingStream<ChatStreamItem, any Error> {
        lock.withLock { resumeCalls.append(lastEventId) }
        guard let resumed else { throw .offline }
        let (stream, continuation) = AsyncThrowingStream<ChatStreamItem, any Error>.makeStream()
        resumed.forEach { continuation.yield($0) }
        continuation.finish()
        return stream
    }

    func stop(threadId _: UUID, messageId: UUID) async {
        lock.withLock { stopped.append(messageId) }
    }

    func weeklyReview(weekId _: UUID?) async throws(APIError) -> WeeklyReview? {
        nil
    }

    func startInterview(itemSetId _: UUID, weekTaskId _: UUID?) async throws(APIError) -> InterviewSession {
        throw .offline
    }
}

@MainActor
@Suite("Toefly Tutor")
struct TutorTests {
    private let messageId = UUID()

    @Test("AC-17.01.1 the answer streams token by token after a tool line and ends")
    func ac17011Streaming() async throws {
        let fixture = LearningFixture()
        let chat = TutorChatViewModel(repository: fixture.tutor)
        #expect(!chat.canSend)
        chat.input = "When do I use the past simple?"
        #expect(chat.canSend)
        await chat.send()
        #expect(chat.input.isEmpty)
        #expect(chat.title == "When do I use the past simple?")
        let reply = try #require(chat.turns.last?.reply)
        #expect(reply.status == .done)
        #expect(reply.text.hasPrefix("Good question. Before I explain"))
        #expect(reply.text.hasSuffix("I missed the meeting."))
        #expect(reply.tools == [.init(
            name: "getLearnerModel",
            label: "Looked at your recent mistakes",
            finished: true,
        )])
        #expect(!chat.isStreaming)
        chat.input = String(repeating: "a", count: 2001)
        #expect(!chat.canSend, "AC-17.01.1: up to 2000 characters")
    }

    @Test("AC-17.01.3 the thread list, a thread's history and New chat")
    func ac17013Threads() async throws {
        let chat = TutorChatViewModel(repository: LearningFixture().tutor)
        await chat.load()
        let thread = try #require(chat.threads.first)
        #expect(thread.title == "Present perfect or past simple?")
        await chat.open(thread)
        #expect(chat.history.map(\.isUser) == [true, false])
        #expect(chat.title == "Present perfect or past simple?")
        await chat.send("And with 'just'?")
        #expect(chat.turns.count == 1)
        chat.newChat()
        #expect(chat.thread == nil)
        #expect(chat.history.isEmpty)
        #expect(chat.turns.isEmpty)
        #expect(chat.title == "Toefly Tutor")
    }

    @Test("AC-17.01.2 the context of the screen goes with the message and can be removed")
    func ac17012Context() async {
        let tutor = ScriptedTutor()
        tutor.drops = false
        let context = ChatContext(type: .submissionReview, ref: UUID(), label: "Your essay · Email")
        let chat = TutorChatViewModel(repository: tutor, context: context)
        #expect(chat.suggestions.first == "Why is this wrong?")
        await chat.send("Why is my score 3.5?")
        #expect(tutor.contexts == [context, context])
        chat.removeContext()
        #expect(chat.context == nil)
        #expect(chat.suggestions.first == "What should I focus on this week?")
        await chat.send("Thanks")
        #expect(tutor.contexts.last == .some(nil))
    }

    @Test("AC-17.01.4 a dropped answer resumes with Last-Event-ID")
    func ac17014Resume() async throws {
        let tutor = ScriptedTutor()
        tutor.firstStream = [
            ChatStreamItem(id: "1", event: .meta(messageId: messageId)),
            ChatStreamItem(id: "2", event: .token("Look at ")),
        ]
        tutor.resumed = [
            ChatStreamItem(id: "2", event: .token("Look at ")),
            ChatStreamItem(id: "3", event: .token("the verb.")),
            ChatStreamItem(id: "4", event: .done(messageId: messageId)),
        ]
        let chat = TutorChatViewModel(repository: tutor, sleep: noSleep)
        await chat.send("Why?")
        let reply = try #require(chat.turns.last?.reply)
        #expect(tutor.resumeCalls == ["2"])
        #expect(reply.status == .done)
        #expect(reply.text == "Look at Look at the verb.", "the client appends what the stream replays after its id")
    }

    @Test("AC-17.01.4 an answer not resumed within 30 s is interrupted; Retry sends it again")
    func ac17014Interrupted() async throws {
        let tutor = ScriptedTutor()
        tutor.firstStream = [
            ChatStreamItem(id: "1", event: .meta(messageId: messageId)),
            ChatStreamItem(id: "2", event: .token("Partial")),
        ]
        let clock = TestClock()
        let chat = TutorChatViewModel(repository: tutor, sleep: { _ in clock.advance(10) }, now: clock.closure)
        await chat.send("Why?")
        let turn = try #require(chat.turns.last)
        #expect(turn.reply.status == .interrupted)
        #expect(turn.reply.text == "Partial")
        #expect(tutor.resumeCalls.count == 3)
        tutor.drops = false
        tutor.firstStream = [ChatStreamItem(id: "9", event: .done(messageId: messageId))]
        await chat.retry(turn)
        #expect(chat.turns.count == 1)
        #expect(chat.turns.last?.reply.status == .done)
    }

    @Test("Stop keeps the partial text and stops the generation")
    func stopKeepsText() async {
        let tutor = ScriptedTutor()
        tutor.holdOpen = true
        tutor.firstStream = [
            ChatStreamItem(id: "1", event: .meta(messageId: messageId)),
            ChatStreamItem(id: "2", event: .token("Half an ")),
        ]
        let chat = TutorChatViewModel(repository: tutor, sleep: noSleep)
        let sending = Task { await chat.send("Explain") }
        while chat.turns.last?.reply.text.isEmpty ?? true {
            await Task.yield()
        }
        #expect(chat.isStreaming)
        chat.stop()
        await sending.value
        #expect(chat.turns.last?.reply.status == .stopped)
        #expect(chat.turns.last?.reply.text == "Half an ")
        for _ in 0 ..< 20 where tutor.stopped.isEmpty {
            await Task.yield()
        }
        #expect(tutor.stopped == [messageId])
        tutor.continuation?.finish()
    }

    @Test("New chat while the answer streams stops it and clears the chat")
    func newChatWhileStreaming() async {
        let tutor = ScriptedTutor()
        tutor.holdOpen = true
        tutor.firstStream = [
            ChatStreamItem(id: "1", event: .meta(messageId: messageId)),
            ChatStreamItem(id: "2", event: .token("Half an ")),
        ]
        let chat = TutorChatViewModel(repository: tutor, sleep: noSleep)
        let sending = Task { await chat.send("Explain") }
        while chat.turns.last?.reply.text.isEmpty ?? true {
            await Task.yield()
        }
        chat.newChat()
        await sending.value
        #expect(chat.turns.isEmpty)
        #expect(chat.thread == nil)
        #expect(!chat.isStreaming)
        tutor.continuation?.finish()
    }

    @Test("AC-17.01.5 AC-17.04.4 AC-17.05.2 refusals before the answer")
    func ac17015Refusals() async {
        let tutor = ScriptedTutor()
        tutor.sendError = .server(status: 403, title: "Entitlement required", traceId: nil)
        let chat = TutorChatViewModel(repository: tutor)
        await chat.send("Hello")
        #expect(chat.isPaywalled)
        #expect(chat.turns.last?.reply.status == .failed("Ask Toefly Tutor anything with Pro."))
        let message = { (status: Int) in TutorChatViewModel.message(for: .server(
            status: status,
            title: "T",
            traceId: nil,
        )) }
        #expect(message(409) == "Chat is unavailable during an exam.")
        #expect(message(429) == "You're sending messages too fast. Try again in a minute.")
        #expect(message(422) == "I can't help with that message. Ask me about your TOEFL preparation.")
        #expect(message(400) == "Your message is too long. Keep it under 2,000 characters.")
        #expect(message(503) == "Toefly Tutor is unavailable right now. Try again later.")
        #expect(TutorChatViewModel.message(for: .offline) == APIError.offline.message)
    }

    @Test("AC-17.06.1 Explain in Russian switches the language of the thread")
    func ac17061Language() async {
        let chat = TutorChatViewModel(repository: LearningFixture().tutor)
        await chat.toggleLanguage()
        #expect(chat.language == .en, "no thread yet")
        await chat.send("Explain the past simple")
        await chat.toggleLanguage()
        #expect(chat.language == .ru)
        await chat.send("Ещё раз")
        #expect(chat.turns.last?.reply.text.hasPrefix("Сначала подумай сам") == true)
        await chat.toggleLanguage()
        #expect(chat.language == .en)
    }

    @Test("The reply: retract, errors, emoji and replays after the end")
    func replyReducer() {
        var reply = ChatReply()
        reply.apply(ChatStreamItem(id: "1", event: .token("Hi 👋")))
        #expect(reply.text == "Hi ")
        #expect(reply.status == .streaming)
        reply.apply(ChatStreamItem(id: "2", event: .tool(name: "t", label: "Opened Week 3", finished: false)))
        reply.apply(ChatStreamItem(id: "3", event: .tool(name: "t", label: "Opened Week 3", finished: true)))
        #expect(reply.tools.count == 1)
        reply.apply(ChatStreamItem(id: nil, event: .action(id: "a", title: "Add to my week")))
        reply.apply(ChatStreamItem(id: "4", event: .retract("I can't help with that.")))
        #expect(reply.status == .retracted)
        #expect(reply.text == "I can't help with that.")
        #expect(reply.lastEventId == "4")
        reply.apply(ChatStreamItem(id: "5", event: .token("ignored")))
        #expect(reply.text == "I can't help with that.")
        var failed = ChatReply()
        failed.apply(ChatStreamItem(id: "1", event: .failure(status: 503, title: nil)))
        #expect(failed.status == .failed("The answer was interrupted."))
        #expect(!failed.isActive)
    }

    @Test("SSE events of the answer stream")
    func streamEvents() {
        let id = UUID()
        #expect(ChatStreamEvent
            .parse(event: "meta", data: #"{"messageId":"\#(id.uuidString)"}"#) == .meta(messageId: id))
        #expect(ChatStreamEvent.parse(event: "token", data: #"{"t":"Hi"}"#) == .token("Hi"))
        #expect(ChatStreamEvent.parse(event: "tool", data: #"{"name":"x","status":"finished"}"#)
            == .tool(name: "x", label: "x", finished: true))
        #expect(ChatStreamEvent.parse(event: "action", data: #"{"actionId":"a","title":"Add"}"#) == .action(
            id: "a",
            title: "Add",
        ))
        #expect(ChatStreamEvent.parse(event: "action", data: "{}") == nil)
        #expect(ChatStreamEvent.parse(event: "retract", data: #"{"replacement":"No"}"#) == .retract("No"))
        #expect(ChatStreamEvent.parse(event: "done", data: nil) == .done(messageId: nil))
        #expect(ChatStreamEvent.parse(event: "error", data: #"{"status":429,"title":"Slow down"}"#)
            == .failure(status: 429, title: "Slow down"))
        #expect(ChatStreamEvent.parse(event: "ping", data: "{}") == nil)
        #expect(subcategoryTitle("GRAMMAR.SUBJECT_VERB_AGREEMENT") == "Subject verb agreement")
        #expect(subcategoryTitle("") == "")
    }
}

@MainActor
@Suite("Weekly review")
struct WeeklyReviewTests {
    private let weekTwo = UUID(uuidString: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a3002") ?? UUID()

    @Test("AC-18.01.2 the review shows what was done, scores, mistakes, strengths and the focus")
    func ac18012Review() async throws {
        let model = WeeklyReviewViewModel(weekId: weekTwo, weekNo: 2, repository: LearningFixture().tutor)
        #expect(model.state == .loading)
        await model.load()
        #expect(model.state == .ready)
        #expect(model.title == "Week 2 review")
        #expect(model.doneText == "14 of 16 tasks · 4 h 10 min")
        #expect(model.overallText == "Overall 4.5 (+0.5)")
        let review = try #require(model.review)
        #expect(review.bands.map(\.section) == ["Reading", "Listening", "Writing", "Speaking"])
        #expect(review.topMistakes.map(\.title) == ["Present instead of past simple", "The /θ/ sound"])
        #expect(review.topMistakes.first?.example?.right == "Yesterday I missed the bus.")
        #expect(review.topMistakes.first?.units == ["Round-Up Unit 4: Past simple"])
        #expect(review.strengths.count == 2)
        #expect(review.focus.map(\.title) == ["Past simple", "Fluency"])
        let reading = try #require(review.sections.first)
        #expect(model.sectionTitle(reading.section) == "Reading")
        #expect(model.sectionPercent(reading) == 1)
        #expect(WeeklyReviewViewModel.minutes(45) == "45 min")
        #expect(WeeklyReviewViewModel.minutes(120) == "2 h")
    }

    @Test("The current week has no review yet")
    func notReady() async {
        let model = WeeklyReviewViewModel(weekId: weekThree, weekNo: 3, repository: LearningFixture().tutor)
        await model.load()
        #expect(model.state == .notReady)
        #expect(model.doneText == nil)
        #expect(model.overallText == nil)
        let failing = WeeklyReviewViewModel(weekId: weekThree, weekNo: 3, repository: ScriptedFailingTutor())
        await failing.load()
        #expect(failing.state == .failed(.offline))
    }

    @Test("AC-05.02.2 Home shows that the Week 2 review is ready until it is opened")
    func ac05022HomeCard() async throws {
        let fixture = LearningFixture()
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixtureRepositories(.withPlan).practice,
            learning: fixture.services(),
        )
        await app.start()
        let home = try #require(app.home)
        await home.load()
        #expect(home.reviewCardTitle == "Your Week 2 review is ready")
        let review = try #require(home.latestReview)
        let model = try #require(app.weeklyReviewModel(weekId: review.weekId, weekNo: review.weekNo))
        #expect(model.state == .ready, "the review Home loaded opens at once")
        app.openWeeklyReview(review)
        #expect(app.homePath == [.weeklyReview(weekId: weekTwo, weekNo: 2)])
        #expect(home.reviewCardTitle == nil)
        let task = try await fixture.task("Email: Missing a Meeting")
        #expect(app.openTaskModel(for: task) != nil)
        let closed = try await fixture.task("Complete the Words: Coral reefs")
        #expect(app.openTaskModel(for: closed) == nil)
        app.screenContext = ChatContext(type: .week, ref: weekThree, label: "Week 3")
        #expect(app.tutorChatModel()?.context?.label == "Week 3")
        app.leaveContext(weekTwo)
        #expect(app.screenContext?.label == "Week 3", "the next screen keeps its own chip")
        app.leaveContext(weekThree)
        #expect(app.screenContext == nil, "AC-17.01.2 the chip does not follow the student to other screens")
        app.screenContext = ChatContext(type: .week, ref: weekThree, label: "Week 3")
        await app.signOut()
        #expect(app.homePath.isEmpty)
        #expect(app.screenContext == nil)
    }

    @Test("Without the phase 12c services Writing tasks open later")
    func withoutServices() async throws {
        let fixture = LearningFixture()
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixtureRepositories(.withPlan).practice,
        )
        let email = try await fixture.task("Email: Missing a Meeting")
        #expect(app.openTaskModel(for: email) == nil)
        #expect(app.tutorChatModel() == nil)
        #expect(app.weeklyReviewModel(weekId: weekThree, weekNo: 3) == nil)
    }

    @Test("A done task without a response says so; a failed load shows the error")
    func openTaskStates() async {
        let fixture = LearningFixture()
        let done = WeekTask(
            id: UUID(), title: "Email", section: .writing, taskType: .writeEmail, status: .done, estimatedMinutes: 7,
            itemSetId: UUID(),
        )
        let model = OpenTaskViewModel(task: done, services: fixture.services(), profiles: fixture.profiles)
        await model.load()
        guard case let .unavailable(text) = model.stage else {
            Issue.record("expected unavailable")
            return
        }
        #expect(text == "This response is not available on this device.")
        #expect(model.chatContext == nil)
        var missing = done
        missing.itemSetId = nil
        let noSet = OpenTaskViewModel(task: missing, services: fixture.services(), profiles: fixture.profiles)
        await noSet.load()
        guard case .unavailable = noSet.stage else {
            Issue.record("expected unavailable")
            return
        }
        var open = done
        open.status = .pending
        let failing = OpenTaskViewModel(task: open, services: fixture.services(), profiles: fixture.profiles)
        await failing.load()
        guard case .failed = failing.stage else {
            Issue.record("an unknown item set fails")
            return
        }
    }
}

struct ScriptedFailingTutor: TutorRepository {
    func threads() async throws(APIError) -> [TutorThread] {
        throw .offline
    }

    func createThread(context _: ChatContext?) async throws(APIError) -> TutorThread {
        throw .offline
    }

    func messages(threadId _: UUID) async throws(APIError) -> [TutorMessage] {
        throw .offline
    }

    func setLanguage(_: ExplanationLanguage, threadId _: UUID) async throws(APIError) -> TutorThread {
        throw .offline
    }

    func send(_: String, context _: ChatContext?, threadId _: UUID) async throws(APIError)
        -> AsyncThrowingStream<ChatStreamItem, any Error> {
        throw .offline
    }

    func resume(threadId _: UUID, messageId _: UUID, lastEventId _: String?) async throws(APIError)
        -> AsyncThrowingStream<ChatStreamItem, any Error> {
        throw .offline
    }

    func stop(threadId _: UUID, messageId _: UUID) async {}

    func weeklyReview(weekId _: UUID?) async throws(APIError) -> WeeklyReview? {
        throw .offline
    }

    func startInterview(itemSetId _: UUID, weekTaskId _: UUID?) async throws(APIError) -> InterviewSession {
        throw .offline
    }
}
