import Foundation
import Observation
import ToeflyCore

/// One module of the diagnostic or the mock exam (docs/07-ux-ui.md §5.12, US-06.02): the strict server timer with
/// the 5- and 1-minute notices, Next only, the answers saved through mockexam-service, Writing and Speaking in their
/// own players, and the hand-in when the learner finishes or the time runs out.
@MainActor
@Observable
public final class ExamModuleViewModel {
    public enum Phase: Equatable {
        case idle, finishing
        /// No connection: the answers stay on the device and the hand-in is retried by itself (AC-06.03.2).
        case offline
        case failed(APIError)
    }

    /// Writing and Speaking go in a few seconds before the deadline, so the module still takes them.
    public static let productionLeadSeconds = 3
    public static let warningSeconds: TimeInterval = 8
    static let retrySeconds = 5

    public let module: ExamModule
    public let kind: ExamKind
    public let steps: [ExamStep]
    public private(set) var index = 0
    public private(set) var players: [TaskPlayerViewModel] = []
    public private(set) var productions: [Int: ExamProductionViewModel] = [:]
    public private(set) var secondsLeft: Int
    /// The notice on screen: 300 or 60 seconds left.
    public private(set) var warning: Int?
    public private(set) var phase: Phase = .idle
    public var isConfirmingFinish = false
    /// The numbering of a second module runs on from its router module.
    public let offset: Int

    var onHandIn: ((ExamHandIn, Int) async -> Void)?
    var onGone: (() -> Void)?

    private let repository: any MockExamRepository
    private let services: LearningServices
    private let profiles: any ProfileRepository
    private let memory: any ExamRunnerStore
    private let answers: any PendingAnswerStore
    private let now: @Sendable () -> Date
    private let makeKey: @Sendable () -> String
    private let submitKey: String
    private var shownWarnings: Set<Int>
    private var warningUntil: Date?
    private var submissionIds: [UUID] = []
    private var finishing = false
    private var retryIn = ExamModuleViewModel.retrySeconds
    private var goneReported = false

    init(
        module: ExamModule,
        kind: ExamKind,
        repository: any MockExamRepository,
        services: LearningServices,
        profiles: any ProfileRepository,
        memory: any ExamRunnerStore,
        answers: any PendingAnswerStore,
        secondsLeft: Int,
        now: @escaping @Sendable () -> Date,
        makeKey: @escaping @Sendable () -> String,
    ) {
        self.module = module
        self.kind = kind
        self.repository = repository
        self.services = services
        self.profiles = profiles
        self.memory = memory
        self.answers = answers
        self.secondsLeft = secondsLeft
        self.now = now
        self.makeKey = makeKey
        submitKey = makeKey()
        steps = ExamStep.of(module)
        offset = memory.offset(moduleId: module.id, sessionId: module.sessionId)
        shownWarnings = ExamWarnings.silent(timeLimitSeconds: module.timeLimitSeconds)
        submissionIds = module.productions.compactMap {
            $0.submissionId ?? memory.submission(
                itemSetId: $0.itemSetId,
                moduleId: module.id,
                sessionId: module.sessionId,
            )
        }
    }

    /// Opens the players of the closed tasks and goes to the remembered screen, else the first open one.
    func start() async {
        let sessionId = module.sessionId
        let moduleId = module.id
        players = module.attempts.map { entry in
            TaskPlayerViewModel(
                title: entry.attempt.taskType?.label ?? module.section.label,
                itemSetId: entry.attempt.itemSetId,
                weekTaskId: nil,
                repository: ExamAttemptRepository(
                    attempt: entry.attempt,
                    moduleId: moduleId,
                    sessionId: sessionId,
                    exams: repository,
                    onGone: { [weak self] _ in Task { @MainActor in self?.reportGone() } },
                ),
                store: answers,
                now: now,
                // The debounce of the answers waits on the clock of the services (a real one in the app).
                sleep: services.sleep,
                makeKey: makeKey,
                exam: true,
            )
        }
        for player in players {
            await player.load()
        }
        let remembered = memory.step(moduleId: moduleId, sessionId: sessionId)
        index = min(remembered ?? ExamStep.firstOpen(steps, module: module), max(steps.count - 1, 0))
        show()
    }

    // MARK: Derived

    public var step: ExamStep? {
        steps.indices.contains(index) ? steps[index] : nil
    }

    public var isLastStep: Bool {
        index >= steps.count - 1
    }

    /// "Diagnostic · Reading".
    public var title: String {
        "\(kind.label) · \(module.section.label)"
    }

    /// "Question 12" (adaptive), "3 of 8" (linear).
    public var questionText: String {
        ExamStep.label(steps, index: index, offset: offset, linear: module.stage == .linear)
    }

    public var questionCount: Int {
        ExamStep.questionCount(steps)
    }

    public var currentPlayer: TaskPlayerViewModel? {
        guard case let .items(attempt, _, _) = step, players.indices.contains(attempt) else { return nil }
        return players[attempt]
    }

    /// The Writing or Speaking task of the current step; made when the step starts, so drawing it changes nothing.
    public var currentProduction: ExamProductionViewModel? {
        guard case let .production(index) = step else { return nil }
        return productions[index]
    }

    /// "Skip speaking" of the diagnostic before the first recording (AC-03.01.4).
    public var canSkipSpeaking: Bool {
        kind == .diagnostic && module.section == .speaking && currentProduction?.isPreparingSpeaking == true
    }

    /// "12:41" of the module timer.
    public var clockText: String {
        String(format: "%d:%02d", secondsLeft / 60, secondsLeft % 60)
    }

    public var warningText: String? {
        warning.map(ExamWarnings.text)
    }

    // MARK: Navigation

    /// Next only: there is no way back in Exam (AC-06.02.3).
    public func next() {
        guard !isLastStep, !finishing else { return }
        index += 1
        memory.setStep(index, moduleId: module.id, sessionId: module.sessionId)
        show()
    }

    private func show() {
        switch step {
        case let .items(attempt, item, _) where players.indices.contains(attempt):
            players[attempt].go(to: item ?? 0)
        case let .production(index):
            makeProduction(index)
        default:
            break
        }
    }

    private func makeProduction(_ index: Int) {
        guard module.productions.indices.contains(index), productions[index] == nil else { return }
        let model = ExamProductionViewModel(
            production: module.productions[index],
            sessionId: module.sessionId,
            moduleId: module.id,
            services: services,
            profiles: profiles,
            memory: memory,
            makeKey: makeKey,
        )
        model.onCreated = { [weak self] id in self?.remember(id) }
        model.onDone = { [weak self] id in self?.productionDone(id) }
        productions[index] = model
    }

    private func remember(_ id: UUID) {
        if !submissionIds.contains(id) {
            submissionIds.append(id)
        }
    }

    private func productionDone(_ id: UUID) {
        remember(id)
        guard !finishing else { return }
        if isLastStep {
            Task { await finish() }
        } else {
            next()
        }
    }

    /// The server closed the module: the runner reads the session once, however many answers came back refused.
    /// The answers still on the device are dropped: the server handed the module in with what it took.
    func reportGone() {
        guard !goneReported else { return }
        goneReported = true
        for player in players {
            player.discardPending()
        }
        onGone?()
    }

    // MARK: Time

    /// Called about once a second by the runner with the seconds the server clock leaves.
    func tick(secondsLeft left: Int) async {
        secondsLeft = left
        if let due = ExamWarnings.due(left: left, shown: shownWarnings) {
            shownWarnings.formUnion(ExamWarnings.thresholds.filter { $0 >= due })
            warning = due
            warningUntil = now().addingTimeInterval(Self.warningSeconds)
        } else if let until = warningUntil, now() >= until {
            warning = nil
            warningUntil = nil
        }
        if phase == .offline, !finishing {
            retryIn -= 1
            if retryIn <= 0 {
                retryIn = Self.retrySeconds
                await finish()
            }
            return
        }
        // AC-06.02.2: the module goes in by itself at 0:00; Writing and Speaking a little earlier.
        let lead = module.productions.isEmpty ? 0 : Self.productionLeadSeconds
        if left <= lead, !finishing, phase == .idle {
            await finish()
        }
    }

    /// Leaving the foreground sends the answers kept on the device; the timer keeps running (AC-06.02.4).
    func setForeground(_ foreground: Bool) async {
        for player in players {
            await player.setForeground(foreground)
        }
    }

    // MARK: Hand-in

    /// "Finish this part": the confirmation says unanswered questions count as wrong.
    public func requestFinish() {
        isConfirmingFinish = true
    }

    /// Hands the module in: the answers first, then the Writing and Speaking drafts, then the module.
    public func finish(speakingSkipped: Bool = false) async {
        guard !finishing else { return }
        finishing = true
        isConfirmingFinish = false
        phase = .finishing
        for player in players {
            await player.save()
        }
        for (_, production) in productions.sorted(by: { $0.key < $1.key }) {
            if let id = production.submissionId {
                remember(id)
                _ = await production.handInDraft()
            }
        }
        do {
            let result = try await repository.submitModule(
                sessionId: module.sessionId,
                moduleId: module.id,
                idempotencyKey: submitKey,
                submissionIds: submissionIds,
                speakingSkipped: speakingSkipped,
            )
            // Handed in now or by the server before: what is left on the device goes nowhere.
            for player in players {
                player.discardPending()
            }
            if case .gone = result {
                finishing = false
                phase = .idle
            }
            await onHandIn?(result, questionCount)
        } catch .offline {
            finishing = false
            phase = .offline
            retryIn = Self.retrySeconds
        } catch {
            finishing = false
            phase = .failed(error)
        }
    }
}
