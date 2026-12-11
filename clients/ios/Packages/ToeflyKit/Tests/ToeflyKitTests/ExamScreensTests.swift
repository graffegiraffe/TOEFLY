import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

@Suite("Diagnostic and mock exam screens")
@MainActor
struct ExamScreensTests {
    private func intro(
        _ kind: ExamKind,
        fixture: LearningFixture = LearningFixture(),
        exams: (any MockExamRepository)? = nil,
        microphone: StubMicrophone = StubMicrophone(),
        prompts: StubPromptPlayer = StubPromptPlayer(sleep: noSleep),
    ) -> (ExamIntroViewModel, Box<UUID?>) {
        let started = Box<UUID?>(nil)
        let model = ExamIntroViewModel(kind: kind, repository: exams ?? fixture.exams) {
            SpeakingDevices(
                recorder: StubAudioRecorder(sleep: noSleep),
                prompts: prompts,
                microphone: microphone,
                timeScale: 0.01,
            )
        }
        model.onStart = { id, _ in started.value = id }
        return (model, started)
    }

    @Test("docs/07 §5.4 the diagnostic intro: four sections with their time, no checkbox, then the runner")
    func diagnosticIntro() async throws {
        let fixture = LearningFixture()
        let (model, started) = intro(.diagnostic, fixture: fixture)
        await model.load()
        #expect(model.title == "Let's find your starting level")
        #expect(model.sections.map(\.minutes) == [7, 6, 9, 3])
        #expect(model.rules.isEmpty)
        #expect(model.canStart)
        #expect(model.startTitle == "Start diagnostic")
        await model.start()
        let session = try #require(try await fixture.exams.activeSession())
        #expect(started.value == session.id)
        #expect(session.kind == .diagnostic)
    }

    @Test("AC-12.02.1 the mock exam intro: rules, the readiness checkbox and a session already running")
    func ac12021MockIntro() async {
        let fixture = LearningFixture(.examInProgress)
        let (model, started) = intro(.mockExam, fixture: fixture)
        #expect(model.rules.contains("You can't go back to previous questions"))
        #expect(model.text == "About 1 h 25 min · Reading, Listening, Writing, Speaking")
        #expect(!model.canStart, "\"I'm in a quiet place and have 90 minutes\" comes first")
        model.isReady = true
        await model.load()
        #expect(model.active?.id == UUID(uuidString: FixtureExam.runningId))
        #expect(!model.canStart, "one session at a time (INV-EXM-05)")
        model.resume()
        #expect(started.value == UUID(uuidString: FixtureExam.runningId))
    }

    @Test("INV-EXM-05 a start that meets a running session of the other kind opens the runner as that kind")
    func invExm05ResumedKind() async {
        let fixture = LearningFixture(.examInProgress)
        let opened = Box<(UUID, ExamKind)?>(nil)
        let model = ExamIntroViewModel(kind: .diagnostic, repository: fixture.exams) {
            SpeakingDevices(
                recorder: StubAudioRecorder(sleep: noSleep),
                prompts: StubPromptPlayer(sleep: noSleep),
                microphone: StubMicrophone(),
            )
        }
        model.onStart = { opened.value = ($0, $1) }
        await model.start()
        #expect(opened.value?.0 == UUID(uuidString: FixtureExam.runningId))
        #expect(opened.value?.1 == .mockExam)
    }

    @Test("INV-EXM-05 a second start returns the session that runs")
    func invExm05Resumed() async throws {
        let fixture = LearningFixture(.examInProgress)
        let start = try await fixture.exams.start(kind: .diagnostic, weekTaskId: nil)
        #expect(try start == .resumed(sessionId: #require(UUID(uuidString: FixtureExam.runningId))))
    }

    @Test("AC-12.01.3 without the right a start says the exam is Pro; an empty bank asks to try later")
    func ac12013Refusals() async {
        for (error, text) in [
            (
                APIError.server(status: 403, title: "Entitlement required", traceId: nil),
                "Full mock exams are available with Pro.",
            ),
            (
                .server(status: 422, title: "Pool exhausted", traceId: nil),
                "There are not enough new tasks for a full form right now. Try again later.",
            ),
            (.offline, APIError.offline.message),
            (.server(status: 500, title: nil, traceId: nil), "Couldn't start. Try again."),
        ] {
            let (model, started) = intro(.mockExam, exams: RefusingExams(error: error))
            model.isReady = true
            await model.start()
            #expect(model.problem == text)
            #expect(model.needsPro == (error.status == 403), "only the missing right offers the paywall (12e)")
            #expect(started.value == nil)
            #expect(!model.isStarting)
        }
    }

    @Test("docs/07 §5.4 the sound and microphone check: the beep, three seconds played back, a denied microphone")
    func micCheck() async {
        let prompts = StubPromptPlayer(sleep: noSleep)
        let (model, _) = intro(.diagnostic, prompts: prompts)
        await model.testSound()
        #expect(model.soundPlayed)
        await model.testMicrophone()
        #expect(model.mic == .ok)
        #expect(model.micText == "Microphone works. You heard your recording.")
        let (denied, _) = intro(.diagnostic, microphone: StubMicrophone(permission: .denied))
        await denied.testMicrophone()
        #expect(denied.mic == .denied)
        #expect(denied.micText?.contains("skip Speaking") == true)
        let (deniedExam, _) = intro(.mockExam, microphone: StubMicrophone(permission: .denied))
        await deniedExam.testMicrophone()
        #expect(deniedExam.micText?.contains("Settings") == true)
    }

    @Test("docs/07 §5.12 Mock exams in Library: the diagnostic of the plan in the results")
    func examList() async throws {
        let fixture = LearningFixture()
        let model = ExamListViewModel(repository: fixture.exams)
        await model.load()
        #expect(model.loadState == .loaded)
        #expect(model.active == nil)
        let diagnostic = try #require(model.results.first)
        #expect(ExamListViewModel.summary(diagnostic) == "3.5 · B1")
        #expect(ExamListViewModel.title(diagnostic, timeZone: minsk) == "Diagnostic · Nov 2")
        let pending = ExamResult(
            sessionId: UUID(),
            kind: .mockExam,
            status: .awaitingEvaluation,
            provisional: true,
            sections: [],
        )
        #expect(ExamListViewModel.summary(pending) == "Pending")
        let failing = ExamListViewModel(repository: RefusingExams(error: .offline))
        await failing.load()
        #expect(failing.loadState == .failed(.offline))
    }

    @Test("AC-03.02.2 AC-03.02.3 the diagnostic result: Writing and Speaking score later, then the overall band")
    func ac03022DiagnosticResult() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        for _ in 0 ..< 4 {
            try await exam.finishModule()
        }
        let result = ExamResultViewModel(
            sessionId: exam.runner.sessionId,
            repository: exam.fixture.exams,
            timeZone: minsk,
        )
        await result.load()
        #expect(result.title == "Your starting level")
        #expect(result.estimateText == "AI estimate · based on a short diagnostic")
        let report = try #require(result.report)
        #expect(report.pending)
        #expect(result.isPolling)
        #expect(report.rows.map(\.state) == [.scored, .scored, .pending, .pending])
        #expect(report.rows[0].bandText == "4.0")
        await result.load()
        let scored = try #require(result.report)
        #expect(!scored.pending && !result.isPolling)
        #expect(scored.overall == 3.5)
        #expect(scored.cefr == "B1")
        #expect(scored.comparable == 58)
        #expect(result.comparisonText == "Compared with your last diagnostic: ±0.0")
    }

    @Test("AC-12.03.2 the mock exam result: modules reached, raw scores and the change since the diagnostic")
    func ac12032MockResult() async throws {
        let exam = try await ExamHarness.start(.mockExam)
        for _ in 0 ..< 6 {
            try await exam.finishModule()
        }
        let result = ExamResultViewModel(sessionId: exam.runner.sessionId, repository: exam.fixture.exams)
        await result.load()
        await result.load()
        let report = try #require(result.report)
        #expect(report.overall == 4.5)
        #expect(report.rows[0].level == .upper)
        #expect(report.rows[1].level == .lower)
        #expect(report.rows[0].raw == "31/35 correct")
        #expect(report.rows[3].raw == "8/10 points")
        #expect(result.comparisonText == "Compared with your diagnostic: +1.0")
        #expect(result.title.hasPrefix("Mock exam · "))
    }

    @Test("AC-12.02.4 an abandoned session has no result")
    func abandonedResult() async throws {
        let exam = try await ExamHarness.start(.mockExam)
        await exam.runner.exit()
        let result = ExamResultViewModel(sessionId: exam.runner.sessionId, repository: exam.fixture.exams)
        await result.load()
        #expect(result.loadState == .abandoned)
        let running = try await ExamHarness.start(scenario: .examInProgress)
        let notReady = ExamResultViewModel(sessionId: running.runner.sessionId, repository: running.fixture.exams)
        await notReady.load()
        #expect(notReady.loadState == .failed(.server(
            status: 409,
            title: "The result is not ready yet.",
            traceId: nil,
        )))
    }

    @Test("docs/05 §6.9 the email of the Writing module is an EXAM submission handed in with the module")
    func writingProduction() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        try await exam.finishModule()
        try await exam.finishModule()
        let module = try exam.module
        #expect(module.module.section == .writing)
        while !module.isLastStep {
            module.next()
        }
        #expect(module.questionText == "4 of 4")
        let production = try #require(module.currentProduction)
        await production.load()
        guard case let .writing(editor) = production.stage else {
            Issue.record("the email editor opens")
            return
        }
        let id = try #require(production.submissionId)
        #expect(exam.memory.submission(
            itemSetId: production.production.itemSetId,
            moduleId: module.module.id,
            sessionId: exam.runner.sessionId,
        ) == id, "a relaunch reuses the submission")
        editor.text = emailText
        await editor.submit()
        #expect(await eventually { exam.runner.module?.module.section == .speaking })
        #expect(try await exam.fixture.assessment.submission(id: id).currentVersion?.status != .draft)
    }

    @Test("A Writing task is made when its step starts; drawing the step reads it without changing the module")
    func productionMadeWhenTheStepStarts() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        try await exam.finishModule()
        try await exam.finishModule()
        let module = try exam.module
        #expect(module.productions.isEmpty)
        #expect(module.currentProduction == nil)
        while !module.isLastStep {
            module.next()
        }
        let made = try #require(module.productions[0])
        #expect(module.currentProduction === made)
        #expect(module.productions.count == 1)
    }

    @Test("AC-06.02.2 at the deadline a Writing draft goes in as it was last saved")
    func writingDraftAtDeadline() async throws {
        let exam = try await ExamHarness.start(.diagnostic)
        try await exam.finishModule()
        try await exam.finishModule()
        let module = try exam.module
        while !module.isLastStep {
            module.next()
        }
        let production = try #require(module.currentProduction)
        await production.load()
        guard case let .writing(editor) = production.stage else {
            Issue.record("the email editor opens")
            return
        }
        editor.text = emailText
        exam.clock.advance(Double(module.secondsLeft - ExamModuleViewModel.productionLeadSeconds))
        await exam.runner.tick()
        #expect(try exam.module.module.section == .speaking)
        let id = try #require(production.submissionId)
        let submission = try await exam.fixture.assessment.submission(id: id)
        #expect(submission.currentVersion?.status != .draft)
        #expect(submission.currentVersion?.text == emailText)
    }

    @Test("AC-03.01.4 without a microphone the diagnostic offers Skip speaking and the section is skipped")
    func ac03014SkipSpeaking() async throws {
        let exam = try await ExamHarness.start(.diagnostic, microphone: StubMicrophone(permission: .denied))
        for _ in 0 ..< 3 {
            try await exam.finishModule()
        }
        let module = try exam.module
        #expect(module.module.section == .speaking)
        let production = try #require(module.currentProduction)
        await production.load()
        #expect(production.isSpeaking)
        #expect(module.canSkipSpeaking)
        if case let .speaking(player) = production.stage {
            #expect(player.steps.count == 2, "the diagnostic plays two of the seven sentences")
        } else {
            Issue.record("the Speaking player opens")
        }
        await module.finish(speakingSkipped: true)
        #expect(exam.finished?.1 == .diagnostic)
        let result = try #require(try await exam.fixture.exams.result(sessionId: exam.runner.sessionId))
        #expect(result.sections.first { $0.section == .speaking }?.status == .skipped)
    }

    @Test("docs/03 §9.1 a diagnostic set keeps only the items of its ordinals")
    func ordinals() async throws {
        let fixture = LearningFixture()
        let set = try await fixture.itemSet(.listenAndRepeat)
        #expect(ExamProductionViewModel.only([1, 2], of: set).speakingItems.map(\.ordinal) == [1, 2])
        #expect(ExamProductionViewModel.only([], of: set).speakingItems.count == 7)
        let interview = InterviewSession(
            id: UUID(),
            scenario: "s",
            scenarioAudioURL: nil,
            interviewerName: "Ann",
            questions: (1 ... 4).map { .init(ordinal: $0, audioURL: nil, responseSeconds: 45) },
        )
        #expect(interview.only([1, 3]).questions.map(\.ordinal) == [1, 3])
    }

    @Test("AC-12.02.4 at launch an exam in progress opens again; after it the result replaces the intro")
    func ac12024AppResume() async throws {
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
        let runner = try #require(app.examRunner)
        #expect(runner.sessionId == UUID(uuidString: FixtureExam.runningId))
        app.isTutorPresented = true
        await runner.exit()
        #expect(app.examRunner == nil)

        app.selectedTab = .library
        app.libraryPath = [.mockExams, .examIntro(kind: .mockExam, weekTaskId: nil)]
        let intro = try #require(app.examIntroModel(kind: .mockExam, weekTaskId: nil))
        intro.isReady = true
        await intro.start()
        let started = try #require(app.examRunner)
        #expect(!app.isTutorPresented, "the tutor is off during the exam (AC-03.01.7)")
        await started.load()
        for _ in 0 ..< 6 {
            await started.module?.finish()
        }
        #expect(app.examRunner == nil)
        #expect(app.libraryPath == [.mockExams, .examResult(sessionId: started.sessionId)])
        #expect(app.examResultModel(started.sessionId) != nil)
        #expect(app.examListModel() != nil)
    }

    @Test("AC-03.02.2 Go to your plan: the weeks once the plan exists, Home while it is being built")
    func ac03022GoToPlan() async {
        for (scenario, tab) in [(FixtureScenario.onboarded, AppTab.home), (.withPlan, .weeks)] {
            let fixture = LearningFixture(scenario)
            let app = AppModel(
                configuration: .local,
                session: FakeSession(restoreResult: true),
                profiles: fixture.profiles,
                planning: fixture.planning,
                practice: fixtureRepositories(scenario).practice,
                learning: fixture.services(),
            )
            await app.start()
            app.selectedTab = .library
            app.homePath = [.examResult(sessionId: UUID())]
            app.libraryPath = [.mockExams]
            await app.openPlan()
            #expect(app.selectedTab == tab)
            #expect(app.homePath.isEmpty && app.libraryPath.isEmpty)
        }
    }

    @Test("AC-12.01.1 a MOCK_EXAM task opens the intro with its week task; Home opens the diagnostic")
    func ac12011Routes() async {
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
        #expect(app.examRunner == nil)
        let task = WeekTask(
            id: UUID(),
            title: "Mock exam 1",
            section: .resources,
            kind: .mockExam,
            status: .pending,
            estimatedMinutes: 90,
        )
        #expect(app.route(for: task) == .examIntro(kind: .mockExam, weekTaskId: task.id))
        app.openDiagnostic()
        #expect(app.homePath == [.examIntro(kind: .diagnostic, weekTaskId: nil)])
        let bare = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixtureRepositories(.withPlan).practice,
        )
        #expect(bare.route(for: task) == .task(task), "without the exam services the task waits for later")
        #expect(bare.examIntroModel(kind: .diagnostic, weekTaskId: nil) == nil)
    }
}

/// Every call of mockexam-service fails with one error.
struct RefusingExams: MockExamRepository {
    let error: APIError

    func start(kind _: ExamKind, weekTaskId _: UUID?) async throws(APIError) -> ExamStart {
        throw error
    }

    func activeSession() async throws(APIError) -> ExamSession? {
        throw error
    }

    func session(id _: UUID) async throws(APIError) -> ExamSession {
        throw error
    }

    func currentModule(sessionId _: UUID) async throws(APIError) -> ExamModule? {
        throw error
    }

    func recordAnswer(_: Answer, itemId _: UUID, moduleId _: UUID, sessionId _: UUID) async throws(APIError)
        -> ExamProblem? {
        throw error
    }

    func submitModule(
        sessionId _: UUID,
        moduleId _: UUID,
        idempotencyKey _: String,
        submissionIds _: [UUID],
        speakingSkipped _: Bool,
    ) async throws(APIError) -> ExamHandIn {
        throw error
    }

    func abandon(sessionId _: UUID) async throws(APIError) {
        throw error
    }

    func result(sessionId _: UUID) async throws(APIError) -> ExamResult? {
        throw error
    }

    func results(kind _: ExamKind?) async throws(APIError) -> [ExamResult] {
        throw error
    }
}
