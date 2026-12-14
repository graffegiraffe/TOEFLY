import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

@Suite("Diagnostic and mock exam: clock, numbering and the report")
struct ExamLogicTests {
    @Test("AC-06.02.1 the server clock: a drift over 2 s is corrected in favour of the server")
    func ac06021ServerClock() {
        var clock = ExamClock()
        clock.measure(serverTime: testNow.addingTimeInterval(5), receivedAt: testNow)
        #expect(clock.offset == 5)
        clock.measure(serverTime: testNow.addingTimeInterval(16.5), receivedAt: testNow.addingTimeInterval(10))
        #expect(clock.offset == 5, "1.5 s of drift is kept")
        clock.measure(serverTime: testNow.addingTimeInterval(12), receivedAt: testNow.addingTimeInterval(10))
        #expect(clock.offset == 2, "3 s of drift: the server wins")
        let deadline = testNow.addingTimeInterval(100)
        #expect(clock.secondsLeft(until: deadline, now: testNow) == 98)
        #expect(clock.secondsLeft(until: deadline, now: testNow.addingTimeInterval(200)) == 0)
    }

    @Test("AC-06.02.6 notices 5 minutes and 1 minute before the end, none a short module starts below")
    func ac06026Warnings() {
        #expect(ExamWarnings.due(left: 301, shown: []) == nil)
        #expect(ExamWarnings.due(left: 300, shown: []) == 300)
        #expect(ExamWarnings.due(left: 59, shown: [300]) == 60)
        #expect(ExamWarnings.due(left: 59, shown: []) == 60, "only the tightest one is shown")
        #expect(ExamWarnings.due(left: 0, shown: []) == nil)
        #expect(ExamWarnings.silent(timeLimitSeconds: 180) == [300])
        #expect(ExamWarnings.text(300) == "5 minutes left")
        #expect(ExamWarnings.text(60) == "1 minute left")
    }

    @Test("AC-03.01.1 the minutes of the sections on the intro: about 25 for the diagnostic, about 70 for the exam")
    func ac03011Plan() {
        #expect(ExamSection.allCases.map { ExamPlan.minutes(.diagnostic, $0) }.reduce(0, +) == 25)
        #expect(ExamSection.allCases.map { ExamPlan.minutes(.mockExam, $0) } == [20, 18, 23, 8])
        #expect(ExamSection.allCases.map(\.label) == ["Reading", "Listening", "Writing", "Speaking"])
    }

    @Test("AC-12.03.2 AC-12.03.3 the report: pending sections without a band, CEFR and 0–120 from the band")
    func ac12032Report() throws {
        let id = UUID()
        var result = ExamResult(
            sessionId: id,
            kind: .mockExam,
            status: .awaitingEvaluation,
            provisional: true,
            sections: [
                SectionResult(
                    section: .listening,
                    status: .scored,
                    band: 4.5,
                    rawScore: 28,
                    maxScore: 35,
                    level: .lower,
                ),
                SectionResult(section: .reading, status: .scored, band: 5, cefr: "C1", rawScore: 31, maxScore: 35),
                SectionResult(section: .writing, status: .pending),
                SectionResult(section: .speaking, status: .skipped),
            ],
        )
        var report = ExamReport(result)
        #expect(report.rows.map(\.section) == ExamSection.allCases, "exam order whatever the service sends")
        #expect(report.rows.map(\.state) == [.scored, .scored, .pending, .skipped])
        #expect(report.rows[1].cefr == "B2", "CEFR from the band when the service leaves it out")
        #expect(report.rows[0].raw == "31/35 correct")
        #expect(report.rows[1].level == .lower)
        #expect(report.rows[2].bandText == "—")
        #expect(report.pending && report.overall == nil && report.comparable == nil)
        result.provisional = false
        result.status = .completed
        result.overall = 4.5
        result.sections[2] = SectionResult(section: .writing, status: .scored, band: 4, rawScore: 12, maxScore: 15)
        let before = ExamResult(
            sessionId: UUID(),
            kind: .diagnostic,
            status: .completed,
            provisional: false,
            sections: [],
            overall: 3.5,
        )
        report = ExamReport(result, previous: before)
        #expect(!report.pending)
        #expect(report.cefr == "B2")
        #expect(report.comparable == 84)
        #expect(report.rows[2].raw == "12/15 points", "Writing shows rubric points, not answers")
        #expect(try ExamReport.formatDelta(#require(report.delta)) == "+1.0")
        #expect(ExamReport.formatDelta(-0.5) == "−0.5")
        #expect(ExamReport.formatDelta(0) == "±0.0")
    }

    @Test("AC-12.03.2 a mock exam compares with the last mock exam, else with the diagnostic")
    func ac12032Previous() {
        let day = { (offset: Double) in testNow.addingTimeInterval(offset * 86400) }
        let result = { (kind: ExamKind, days: Double, overall: Double?) in
            ExamResult(
                sessionId: UUID(),
                kind: kind,
                status: .completed,
                provisional: false,
                sections: [],
                overall: overall,
                completedAt: day(days),
            )
        }
        let current = result(.mockExam, 10, 4.5)
        let diagnostic = result(.diagnostic, 0, 3.5)
        let unfinished = result(.mockExam, 5, nil)
        #expect(ExamReport.previous(of: current, in: [current, unfinished, diagnostic]) == diagnostic)
        let earlier = result(.mockExam, 5, 4)
        #expect(ExamReport.previous(of: current, in: [current, earlier, diagnostic]) == earlier)
        let later = result(.mockExam, 12, 5)
        #expect(ExamReport.previous(of: current, in: [later, diagnostic]) == diagnostic)
        #expect(ExamReport.previous(of: diagnostic, in: [current]) == nil)
    }

    @Test("docs/05 §3 problems keep their code and string members for the repositories")
    func problemCode() throws {
        let body = #"{"title":"Busy","status":409,"code":"EXAM_SESSION_ACTIVE","sessionId":"s-1","traceId":"t"}"#
        let problem = try ProblemMiddleware.problem(
            status: 409,
            object: #require(JSONSerialization.jsonObject(with: Data(body.utf8)) as? [String: Any]),
        )
        #expect(problem.code == "exam-session-active")
        #expect(problem.extensions["sessionId"] == "s-1")
        #expect(APIError.from(problem) == .server(status: 409, title: "Busy", traceId: "t"))
        let typed = ProblemMiddleware.problem(
            status: 409,
            object: ["type": "https://toefly.app/problems/exam-module-locked"],
        )
        #expect(typed.code == "exam-module-locked")
        #expect(ProblemError.of(problem) == problem)
        #expect(ProblemError.of(URLError(.timedOut)) == nil)
    }

    @Test("AC-03.01.5 the runner memory keeps steps, offsets, submissions and creation keys between launches")
    func ac03015Memory() {
        let disk = Box<[String: Data]>([:])
        let make = { ExamRunnerMemory(load: { disk.value[$0] }, store: { disk.value[$0] = $1 }) }
        let (session, module, set) = (UUID(), UUID(), UUID())
        let first = make()
        first.setStep(3, moduleId: module, sessionId: session)
        first.setOffset(10, moduleId: module, sessionId: session)
        let submission = UUID()
        first.setSubmission(submission, itemSetId: set, moduleId: module, sessionId: session)
        let key = first.creationKey(itemSetId: set, moduleId: module, sessionId: session) { "k-1" }
        let second = make()
        #expect(second.step(moduleId: module, sessionId: session) == 3)
        #expect(second.offset(moduleId: module, sessionId: session) == 10)
        #expect(second.submission(itemSetId: set, moduleId: module, sessionId: session) == submission)
        #expect(second.creationKey(itemSetId: set, moduleId: module, sessionId: session) { "k-2" } == key)
        second.clear(sessionId: session)
        #expect(make().step(moduleId: module, sessionId: session) == nil)
        #expect(make().offset(moduleId: UUID(), sessionId: session) == 0)
    }
}

@Suite("Diagnostic and mock exam runner")
@MainActor
struct ExamRunnerTests {
    @Test("AC-03.01.1 AC-03.01.3 AC-06.02.3 the diagnostic runs Reading, Listening, Writing and Speaking in order")
    func ac03011DiagnosticInOrder() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        var module = try exam.module
        #expect(module.title == "Diagnostic · Reading")
        #expect(module.questionText == "1–10 of 12", "the cloze paragraph is one screen")
        #expect(module.secondsLeft == 420)
        #expect(module.currentPlayer?.layout == .cloze)
        #expect(module.currentPlayer?.isExam == true)
        let cloze = try #require(module.currentPlayer)
        cloze.setGap(cloze.items[0], text: "ou")
        await cloze.save()
        let saved = try #require(await exam.fixture.exams.currentModule(sessionId: exam.runner.sessionId))
        #expect(saved.attempts[0].attempt.items[0].answer == .text(cloze.gapText(cloze.items[0])))
        module.next()
        #expect(module.questionText == "11 of 12")
        #expect(module.currentPlayer?.layout == .dailyLife)
        #expect(module.currentPlayer?.index == 0)
        module.next()
        #expect(module.currentPlayer?.index == 1)
        #expect(module.isLastStep)
        module.next()
        #expect(module.questionText == "12 of 12", "Next only, and no further than the last screen")
        try await exam.finishModule()
        #expect(exam.runner.transition == ExamRunnerViewModel.Transition(
            from: .reading,
            next: .listening,
            minutes: 6,
            countdown: 60,
        ))
        module = try exam.module
        #expect(module.title == "Diagnostic · Listening")
        exam.runner.continueToNextSection()
        #expect(exam.runner.transition == nil)
        try await exam.finishModule()
        #expect(try exam.module.module.section == .writing)
        try await exam.finishModule()
        #expect(try exam.module.module.section == .speaking)
        try await exam.finishModule()
        #expect(exam.finished?.0 == exam.runner.sessionId)
        #expect(exam.finished?.1 == .diagnostic)
        #expect(exam.runner.module == nil)
        #expect(try await exam.fixture.exams.activeSession() == nil)
    }

    @Test("AC-12.02.2 the second module of a section follows without a screen, numbering runs on")
    func ac12022SecondModule() async throws {
        let exam = try await ExamHarness.start(.mockExam)
        let router = try exam.module
        #expect(router.title == "Mock exam · Reading")
        #expect(router.questionText == "Questions 1–10", "no total in adaptive sections")
        try await exam.finishModule()
        #expect(exam.runner.transition == nil)
        let second = try exam.module
        #expect(second.module.stage == .adaptive)
        #expect(second.offset == 10)
        #expect(second.questionText == "Question 11")
        second.next()
        #expect(second.questionText == "Question 12")
        try await exam.finishModule()
        #expect(exam.runner.transition?.next == .listening)
        #expect(exam.runner.transition?.minutes == 9)
    }

    @Test("AC-06.02.2 at 0:00 the module goes in by itself and the next one starts")
    func ac06022HandInAtDeadline() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        exam.clock.advance(419)
        await exam.runner.tick()
        #expect(try exam.module.module.section == .reading)
        #expect(try exam.module.secondsLeft == 1)
        exam.clock.advance(1)
        await exam.runner.tick()
        #expect(try exam.module.module.section == .listening)
        #expect(try exam.module.secondsLeft == 360)
    }

    @Test("AC-06.02.6 the 5-minute notice shows for a few seconds")
    func ac06026Notice() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        exam.clock.advance(120)
        await exam.runner.tick()
        #expect(try exam.module.warningText == "5 minutes left")
        exam.clock.advance(9)
        await exam.runner.tick()
        #expect(try exam.module.warning == nil)
        exam.clock.advance(232)
        await exam.runner.tick()
        #expect(try exam.module.warningText == "1 minute left")
        #expect(try exam.module.clockText == "0:59")
    }

    @Test("AC-12.02.4 AC-03.01.5 after the app was closed the exam goes on from the current item with the time left")
    func ac12024Resume() async throws {
        let exam = try await ExamHarness.start(scenario: .examInProgress)
        let module = try exam.module
        #expect(exam.runner.kind == .mockExam)
        #expect(module.module.section == .listening)
        #expect(module.secondsLeft == 360, "nine minutes, three of them gone while the app was closed")
        #expect(module.index == 1, "the first item was answered before")
        #expect(module.questionText == "Question 2")
        #expect(module.players[0].answer(for: module.players[0].items[0]) == .choice(["A"]))

        let memory = ExamRunnerMemory.volatile()
        memory.setStep(2, moduleId: module.module.id, sessionId: module.module.sessionId)
        let remembered = try await ExamHarness.start(scenario: .examInProgress, memory: memory)
        #expect(try remembered.module.index == 2, "the screen of the last launch wins")
    }

    @Test("AC-06.02.1 the 15-second sync follows the server: a module it handed in is left for the next one")
    func ac06021Sync() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        // The device slept: the server handed Reading in at its deadline.
        exam.clock.advance(425)
        await exam.runner.sync()
        #expect(try exam.module.module.section == .listening)
    }

    @Test("AC-06.02.4 the timer keeps running in the background and a notice says so on the return")
    func ac06024Away() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        await exam.runner.setForeground(false)
        exam.clock.advance(30)
        await exam.runner.setForeground(true)
        #expect(exam.runner.showsAway)
        await exam.runner.tick()
        #expect(try exam.module.secondsLeft == 390)
        exam.clock.advance(7)
        await exam.runner.tick()
        #expect(!exam.runner.showsAway)
        await exam.runner.setForeground(false)
        exam.clock.advance(1)
        await exam.runner.setForeground(true)
        #expect(!exam.runner.showsAway, "a glance away is not announced")
    }

    @Test("AC-06.02.2 an answer to a module the server already handed in is dropped and the runner moves on")
    func ac06022GoneModule() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        let player = try #require(try exam.module.currentPlayer)
        exam.clock.advance(421)
        player.setGap(player.items[1], text: "a")
        await player.save()
        #expect(await eventually { exam.runner.module?.module.section == .listening })
    }

    @Test("AC-06.02.2 several answers refused by a closed module make the runner read the session once")
    func ac06022GoneOnce() async throws {
        let clock = TestClock()
        let fixture = LearningFixture(now: clock.closure)
        let exams = FlakyExams(inner: fixture.exams)
        let session = try await exams.start(kind: .diagnostic, weekTaskId: nil).sessionId
        let runner = ExamRunnerViewModel(
            sessionId: session,
            kind: .diagnostic,
            repository: exams,
            services: fixture.services(exams: exams),
            profiles: fixture.profiles,
            memory: ExamRunnerMemory.volatile(),
            now: clock.closure,
        )
        await runner.load()
        let module = try #require(runner.module)
        #expect(exams.moduleReads == 1)
        clock.advance(421)
        // Three buffered answers come back refused one after the other.
        for _ in 0 ..< 3 {
            module.reportGone()
        }
        #expect(await eventually { runner.module?.module.section == .listening })
        try await Task.sleep(for: .milliseconds(100))
        #expect(exams.moduleReads == 2, "one reload for three refused answers")
    }

    @Test("AC-06.03.1 answers kept on the device for a module the server closed are dropped")
    func ac06031GoneAnswersDropped() async throws {
        let clock = TestClock()
        let fixture = LearningFixture(now: clock.closure)
        let exams = FlakyExams(inner: fixture.exams)
        let store = InMemoryPendingAnswerStore()
        let session = try await exams.start(kind: .diagnostic, weekTaskId: nil).sessionId
        let runner = ExamRunnerViewModel(
            sessionId: session,
            kind: .diagnostic,
            repository: exams,
            services: fixture.services(exams: exams),
            profiles: fixture.profiles,
            memory: ExamRunnerMemory.volatile(),
            answers: store,
            now: clock.closure,
        )
        await runner.load()
        let module = try #require(runner.module)
        let player = try #require(module.currentPlayer)
        let attemptId = try #require(player.attempt?.id)
        exams.failAnswers = true
        player.setGap(player.items[0], text: "a")
        await player.save()
        #expect(!store.load(attemptId: attemptId).isEmpty, "offline: the answer waits on the device")
        clock.advance(421)
        module.reportGone()
        #expect(store.load(attemptId: attemptId).isEmpty)
    }

    @Test("AC-06.03.1 the answers of an exam module wait on the clock of the services before they are saved")
    func ac06031ExamDebounce() async throws {
        let clock = TestClock()
        let fixture = LearningFixture(now: clock.closure)
        let waits = Box<[Duration]>([])
        let session = try await fixture.exams.start(kind: .diagnostic, weekTaskId: nil).sessionId
        let runner = ExamRunnerViewModel(
            sessionId: session,
            kind: .diagnostic,
            repository: fixture.exams,
            services: fixture.services(sleep: { duration in await MainActor.run { waits.value.append(duration) } }),
            profiles: fixture.profiles,
            memory: ExamRunnerMemory.volatile(),
            now: clock.closure,
        )
        await runner.load()
        let player = try #require(runner.module?.currentPlayer)
        player.setGap(player.items[0], text: "ou")
        #expect(await eventually { waits.value == [TaskPlayerViewModel.debounce] })
        #expect(await eventually { player.saveState == .saved })
        let saved = try #require(await fixture.exams.currentModule(sessionId: session))
        #expect(saved.attempts[0].attempt.items[0].answer == .text(player.gapText(player.items[0])))
    }

    @Test("AC-12.02.5 Exit: the session is abandoned and a new start builds a new form")
    func ac12025Exit() async throws {
        let exam = try await ExamHarness.start(.mockExam)
        #expect(exam.runner.exitTitle == "Exit exam")
        #expect(exam.runner.exitQuestion == "Exit the exam?")
        await exam.runner.exit()
        #expect(exam.closed == .mockExam)
        #expect(try await exam.fixture.exams.session(id: exam.runner.sessionId).status == .abandoned)
        let again = try await exam.fixture.exams.start(kind: .mockExam, weekTaskId: nil)
        guard case .started = again else {
            Issue.record("a new session starts")
            return
        }
        #expect(again.sessionId != exam.runner.sessionId)
    }

    @Test("AC-03.01.6 a session the server ended closes the runner: an abandoned one leads back to the intro")
    func ac03016Ended() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        try await exam.fixture.exams.abandon(sessionId: exam.runner.sessionId)
        await exam.runner.sync()
        #expect(exam.closed == .diagnostic)
        #expect(exam.finished == nil)
    }

    @Test("AC-06.03.2 a hand-in without network is kept and sent again by itself")
    func ac06032OfflineHandIn() async throws {
        let clock = TestClock()
        let fixture = LearningFixture(now: clock.closure)
        let exams = FlakyExams(inner: fixture.exams)
        let session = try await exams.start(kind: .diagnostic, weekTaskId: nil).sessionId
        let runner = ExamRunnerViewModel(
            sessionId: session,
            kind: .diagnostic,
            repository: exams,
            services: fixture.services(exams: exams),
            profiles: fixture.profiles,
            memory: ExamRunnerMemory.volatile(),
            now: clock.closure,
        )
        await runner.load()
        let module = try #require(runner.module)
        exams.offline = true
        await module.finish()
        #expect(module.phase == .offline)
        exams.offline = false
        for _ in 0 ..< ExamModuleViewModel.retrySeconds {
            clock.advance(1)
            await runner.tick()
        }
        #expect(runner.module?.module.section == .listening)
        #expect(exams.handIns == 2, "the same key twice")
    }
}

/// Fails module hand-ins as if offline while `offline` is set.
final class FlakyExams: MockExamRepository, @unchecked Sendable {
    let inner: any MockExamRepository
    private let lock = NSLock()
    private var _offline = false
    private var _handIns = 0
    private var keys: Set<String> = []
    private var _moduleReads = 0
    private var _failAnswers = false

    var failAnswers: Bool {
        get { lock.withLock { _failAnswers } }
        set { lock.withLock { _failAnswers = newValue } }
    }

    var moduleReads: Int {
        lock.withLock { _moduleReads }
    }

    init(inner: any MockExamRepository) {
        self.inner = inner
    }

    var offline: Bool {
        get { lock.withLock { _offline } }
        set { lock.withLock { _offline = newValue } }
    }

    var handIns: Int {
        lock.withLock { _handIns }
    }

    func start(kind: ExamKind, weekTaskId: UUID?) async throws(APIError) -> ExamStart {
        try await inner.start(kind: kind, weekTaskId: weekTaskId)
    }

    func activeSession() async throws(APIError) -> ExamSession? {
        try await inner.activeSession()
    }

    func session(id: UUID) async throws(APIError) -> ExamSession {
        try await inner.session(id: id)
    }

    func currentModule(sessionId: UUID) async throws(APIError) -> ExamModule? {
        lock.withLock { _moduleReads += 1 }
        return try await inner.currentModule(sessionId: sessionId)
    }

    func recordAnswer(_ answer: Answer, itemId: UUID, moduleId: UUID, sessionId: UUID) async throws(APIError)
        -> ExamProblem? {
        if failAnswers {
            throw .offline
        }
        return try await inner.recordAnswer(answer, itemId: itemId, moduleId: moduleId, sessionId: sessionId)
    }

    func submitModule(
        sessionId: UUID,
        moduleId: UUID,
        idempotencyKey: String,
        submissionIds: [UUID],
        speakingSkipped: Bool,
    ) async throws(APIError) -> ExamHandIn {
        lock.withLock {
            _handIns += 1
            keys.insert(idempotencyKey)
        }
        if offline {
            throw .offline
        }
        return try await inner.submitModule(
            sessionId: sessionId,
            moduleId: moduleId,
            idempotencyKey: idempotencyKey,
            submissionIds: submissionIds,
            speakingSkipped: speakingSkipped,
        )
    }

    func abandon(sessionId: UUID) async throws(APIError) {
        try await inner.abandon(sessionId: sessionId)
    }

    func result(sessionId: UUID) async throws(APIError) -> ExamResult? {
        try await inner.result(sessionId: sessionId)
    }

    func results(kind: ExamKind?) async throws(APIError) -> [ExamResult] {
        try await inner.results(kind: kind)
    }
}
