import Foundation
import Observation
import ToeflyCore

/// The exam runner (docs/07-ux-ui.md §5.4, §5.12): reads the current module of the session, keeps the server clock
/// (re-read every 15 s and on the return from the background, AC-06.02.1, AC-06.02.4), moves between the modules of
/// a section without a screen and shows `SectionTransition` between sections, resumes after the app was closed
/// (AC-03.01.5, AC-12.02.4) and ends on the result.
@MainActor
@Observable
public final class ExamRunnerViewModel {
    public enum Stage {
        case loading
        case failed(APIError)
        case module(ExamModuleViewModel)
        /// Handed in: the result opens.
        case finished
        /// Abandoned, or the 24-hour rule ended it.
        case closed
    }

    /// "Reading complete · Next: Listening · about 18 min" with the visible 60-second countdown (docs/07 §5.12).
    public struct Transition: Equatable, Sendable {
        public static let seconds = 60

        public var from: ExamSection
        public var next: ExamSection
        public var minutes: Int
        public var countdown: Int
    }

    public static let awaySeconds: TimeInterval = 2
    public static let awayNoticeSeconds: TimeInterval = 6

    public let sessionId: UUID
    public private(set) var kind: ExamKind
    public private(set) var stage: Stage = .loading
    public private(set) var transition: Transition?
    /// "The timer kept running while you were away." (AC-06.02.4).
    public private(set) var showsAway = false
    public var isConfirmingExit = false
    public var onFinished: ((UUID, ExamKind) -> Void)?
    public var onClosed: ((ExamKind) -> Void)?

    private let repository: any MockExamRepository
    private let services: LearningServices
    private let profiles: any ProfileRepository
    private let memory: any ExamRunnerStore
    private let answers: any PendingAnswerStore
    private let now: @Sendable () -> Date
    private let makeKey: @Sendable () -> String
    private var clock = ExamClock()
    private var deadline: Date?
    private var secondsToSync = ExamClock.syncSeconds
    private var backgroundAt: Date?
    private var awayUntil: Date?
    private var syncing = false

    public init(
        sessionId: UUID,
        kind: ExamKind,
        repository: any MockExamRepository,
        services: LearningServices,
        profiles: any ProfileRepository,
        memory: any ExamRunnerStore,
        answers: any PendingAnswerStore = InMemoryPendingAnswerStore(),
        now: @escaping @Sendable () -> Date = Date.init,
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.sessionId = sessionId
        self.kind = kind
        self.repository = repository
        self.services = services
        self.profiles = profiles
        self.memory = memory
        self.answers = answers
        self.now = now
        self.makeKey = makeKey
    }

    public var module: ExamModuleViewModel? {
        if case let .module(model) = stage {
            return model
        }
        return nil
    }

    /// "Exit" of the diagnostic, "Exit exam" of the mock exam (docs/07 §5.4, §5.12).
    public var exitTitle: String {
        kind == .diagnostic ? "Exit" : "Exit exam"
    }

    public var exitQuestion: String {
        kind == .diagnostic ? "Exit the diagnostic?" : "Exit the exam?"
    }

    // MARK: Loading and resuming

    public func load() async {
        stage = .loading
        transition = nil
        do {
            let session = try await repository.session(id: sessionId)
            kind = session.kind
            guard session.status == .inProgress else {
                close(session.status)
                return
            }
            let received = now()
            guard let module = try await repository.currentModule(sessionId: sessionId) else {
                try await close(repository.session(id: sessionId).status)
                return
            }
            clock.measure(serverTime: module.serverTime, receivedAt: received)
            await show(module)
        } catch {
            stage = .failed(error)
        }
    }

    private func close(_ status: ExamSessionStatus) {
        memory.clear(sessionId: sessionId)
        transition = nil
        if status == .abandoned {
            stage = .closed
            onClosed?(kind)
        } else {
            stage = .finished
            onFinished?(sessionId, kind)
        }
    }

    private func show(_ module: ExamModule) async {
        deadline = module.deadlineAt
        let model = ExamModuleViewModel(
            module: module,
            kind: kind,
            repository: repository,
            services: services,
            profiles: profiles,
            memory: memory,
            answers: answers,
            secondsLeft: clock.secondsLeft(until: module.deadlineAt, now: now()),
            now: now,
            makeKey: makeKey,
        )
        model.onHandIn = { [weak self] result, questions in
            await self?.handedIn(result, questions: questions, from: module)
        }
        model.onGone = { [weak self] in Task { await self?.load() } }
        await model.start()
        stage = .module(model)
    }

    private func handedIn(_ result: ExamHandIn, questions: Int, from module: ExamModule) async {
        guard case let .transition(transition) = result else {
            await load()
            return
        }
        guard let next = transition.nextModule else {
            close(transition.session.status)
            return
        }
        clock.measure(serverTime: next.serverTime, receivedAt: now())
        if next.section == module.section {
            // The numbering runs on from the router module into the second one (docs/07 §5.12).
            let offset = memory.offset(moduleId: module.id, sessionId: sessionId) + questions
            memory.setOffset(offset, moduleId: next.id, sessionId: sessionId)
        } else {
            let left = clock.secondsLeft(until: next.deadlineAt, now: now())
            self.transition = Transition(
                from: module.section,
                next: next.section,
                minutes: max(1, Int((Double(next.timeLimitSeconds) / 60).rounded())),
                countdown: min(Transition.seconds, left),
            )
        }
        await show(next)
    }

    /// "Continue" on the transition screen, or the end of its countdown.
    public func continueToNextSection() {
        transition = nil
    }

    // MARK: Time

    /// Called every second by the screen: the countdowns, the hand-in at 0:00 and the 15-second sync.
    public func tick() async {
        if let until = awayUntil, now() >= until {
            showsAway = false
            awayUntil = nil
        }
        guard let model = module, let deadline else { return }
        if var transition {
            transition.countdown -= 1
            self.transition = transition.countdown <= 0 ? nil : transition
        }
        await model.tick(secondsLeft: clock.secondsLeft(until: deadline, now: now()))
        secondsToSync -= 1
        if secondsToSync <= 0 {
            await sync()
        }
    }

    /// Re-reads the module: a new deadline or clock reading wins over the device; another module means the server
    /// moved on (the scheduler handed the module in), and no module means the session ended.
    public func sync() async {
        guard !syncing, let current = module?.module else { return }
        syncing = true
        secondsToSync = ExamClock.syncSeconds
        defer { syncing = false }
        let received = now()
        do {
            guard let fresh = try await repository.currentModule(sessionId: sessionId) else {
                await load()
                return
            }
            clock.measure(serverTime: fresh.serverTime, receivedAt: received)
            if fresh.id != current.id {
                await load()
            } else {
                deadline = fresh.deadlineAt
            }
        } catch {
            // Offline: the device clock keeps counting from the last reading.
        }
    }

    /// AC-06.02.4: no pause in the background; on the return the clock is read again and a notice says so.
    public func setForeground(_ foreground: Bool) async {
        await module?.setForeground(foreground)
        if !foreground {
            backgroundAt = backgroundAt ?? now()
            return
        }
        guard let left = backgroundAt else { return }
        backgroundAt = nil
        if now().timeIntervalSince(left) > Self.awaySeconds {
            showsAway = true
            awayUntil = now().addingTimeInterval(Self.awayNoticeSeconds)
            await sync()
        }
    }

    // MARK: Exit

    /// "Exit" with "Your progress will be lost" (AC-12.02.5): the session is abandoned and the week task stays.
    public func exit() async {
        isConfirmingExit = false
        // A failed call changes nothing for the learner: the 24-hour rule abandons the session on the server.
        try? await repository.abandon(sessionId: sessionId)
        memory.clear(sessionId: sessionId)
        stage = .closed
        onClosed?(kind)
    }
}
