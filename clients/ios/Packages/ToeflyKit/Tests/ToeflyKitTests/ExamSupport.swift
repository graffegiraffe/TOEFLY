import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

/// The runner of one exam over the fixture backend.
@MainActor
struct ExamHarness {
    let fixture: LearningFixture
    let clock: TestClock
    let memory: ExamRunnerMemory
    let runner: ExamRunnerViewModel
    private let finishedBox = Box<(UUID, ExamKind)?>(nil)
    private let closedBox = Box<ExamKind?>(nil)

    /// Starts a session of `kind` (or takes the one running in the scenario) and loads its runner.
    static func start(
        _ kind: ExamKind = .diagnostic,
        scenario: FixtureScenario = .withPlan,
        microphone: StubMicrophone = StubMicrophone(),
        memory: ExamRunnerMemory = .volatile(),
    ) async throws -> ExamHarness {
        let clock = TestClock()
        let fixture = LearningFixture(scenario, now: clock.closure)
        let sessionId: UUID = if scenario == .examInProgress {
            try #require(UUID(uuidString: FixtureExam.runningId))
        } else {
            try await fixture.exams.start(kind: kind, weekTaskId: nil).sessionId
        }
        let harness = ExamHarness(
            fixture: fixture,
            clock: clock,
            memory: memory,
            sessionId: sessionId,
            kind: kind,
            microphone: microphone,
        )
        await harness.runner.load()
        return harness
    }

    private init(
        fixture: LearningFixture,
        clock: TestClock,
        memory: ExamRunnerMemory,
        sessionId: UUID,
        kind: ExamKind,
        microphone: StubMicrophone,
    ) {
        self.fixture = fixture
        self.clock = clock
        self.memory = memory
        runner = ExamRunnerViewModel(
            sessionId: sessionId,
            kind: kind,
            repository: fixture.exams,
            services: fixture.services(microphone: microphone, memory: memory),
            profiles: fixture.profiles,
            memory: memory,
            now: clock.closure,
        )
        let finished = finishedBox
        let closed = closedBox
        runner.onFinished = { finished.value = ($0, $1) }
        runner.onClosed = { closed.value = $0 }
    }

    var finished: (UUID, ExamKind)? {
        finishedBox.value
    }

    var closed: ExamKind? {
        closedBox.value
    }

    var module: ExamModuleViewModel {
        get throws {
            try #require(runner.module)
        }
    }

    /// Hands the current module in and returns the next one.
    @discardableResult
    func finishModule(speakingSkipped: Bool = false) async throws -> ExamModuleViewModel? {
        try await module.finish(speakingSkipped: speakingSkipped)
        return runner.module
    }
}

final class Box<Value>: @unchecked Sendable {
    var value: Value

    init(_ value: Value) {
        self.value = value
    }
}

/// Waits for state that a callback changes on a task of its own.
@MainActor
func eventually(_ condition: () -> Bool) async -> Bool {
    for _ in 0 ..< 400 {
        if condition() {
            return true
        }
        try? await Task.sleep(for: .milliseconds(5))
    }
    return condition()
}
