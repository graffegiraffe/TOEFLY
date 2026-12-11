import Foundation
import Observation
import ToeflyCore

/// The diagnostic intro (docs/07-ux-ui.md §5.4) and the mock exam intro (§5.12, AC-12.02.1): the sections with their
/// time, the rules, what is needed, a sound and microphone check, then the session starts and the runner opens.
@MainActor
@Observable
public final class ExamIntroViewModel {
    public enum MicCheck: Equatable { case idle, recording, ok, denied, failed }

    public static let micSeconds = 3.0

    public let kind: ExamKind
    /// The `MOCK_EXAM` week task the exam closes; none for the diagnostic and the exams off the schedule.
    public let weekTaskId: UUID?
    /// "You have an unfinished mock exam · Continue".
    public private(set) var active: ExamSession?
    /// "I'm in a quiet place and have 90 minutes"; the diagnostic does not ask.
    public var isReady: Bool
    public private(set) var isStarting = false
    public private(set) var problem: String?
    /// The start was refused for want of `MOCK_EXAM`: the intro offers the paywall (phase 12e, AC-27.01.2).
    public private(set) var needsPro = false
    public private(set) var mic: MicCheck = .idle
    public private(set) var soundPlayed = false
    public var onStart: ((UUID, ExamKind) -> Void)?

    private let repository: any MockExamRepository
    private let makeDevices: @MainActor () -> SpeakingDevices
    private var devices: SpeakingDevices?

    public init(
        kind: ExamKind,
        weekTaskId: UUID? = nil,
        repository: any MockExamRepository,
        devices: @escaping @MainActor () -> SpeakingDevices,
    ) {
        self.kind = kind
        self.weekTaskId = weekTaskId
        self.repository = repository
        makeDevices = devices
        isReady = kind == .diagnostic
    }

    public var title: String {
        kind == .diagnostic ? "Let's find your starting level" : "Mock exam"
    }

    public var text: String {
        kind == .diagnostic
            ? "About 25 minutes. Reading, Listening, Writing and Speaking, like the real test but shorter."
            : "About 1 h 25 min · Reading, Listening, Writing, Speaking"
    }

    public var startTitle: String {
        kind == .diagnostic ? "Start diagnostic" : "Start exam"
    }

    public var sections: [(section: ExamSection, minutes: Int)] {
        ExamSection.allCases.map { ($0, ExamPlan.minutes(kind, $0)) }
    }

    public var rules: [String] {
        kind == .mockExam ? ExamPlan.rules : []
    }

    public var canStart: Bool {
        isReady && !isStarting && active == nil
    }

    public var micText: String? {
        switch mic {
        case .idle: nil
        case .recording: "Recording 3 s…"
        case .ok: "Microphone works. You heard your recording."
        case .denied: kind == .diagnostic
            ? "Microphone access is off. You can skip Speaking when you get there."
            : "Microphone access is off. Allow it in Settings to take Speaking."
        case .failed: "No microphone found."
        }
    }

    public func load() async {
        active = try? await repository.activeSession()
    }

    public func start() async {
        guard canStart else { return }
        isStarting = true
        problem = nil
        needsPro = false
        do {
            let started = try await repository.start(kind: kind, weekTaskId: weekTaskId)
            // The session that already runs may be of the other kind (INV-EXM-05): the runner opens as that one.
            var startedKind = kind
            if case let .resumed(sessionId) = started, let running = try? await repository.session(id: sessionId) {
                startedKind = running.kind
            }
            isStarting = false
            onStart?(started.sessionId, startedKind)
        } catch {
            isStarting = false
            needsPro = error.status == 403
            problem = switch error {
            case .server(status: 403, _, _): "Full mock exams are available with Pro."
            case .server(status: 422, _, _):
                "There are not enough new tasks for a full form right now. Try again later."
            case .offline: error.message
            default: "Couldn't start. Try again."
            }
        }
    }

    /// "Continue" on the unfinished session.
    public func resume() {
        if let active {
            onStart?(active.id, active.kind)
        }
    }

    private var speech: SpeakingDevices {
        if let devices {
            return devices
        }
        let made = makeDevices()
        devices = made
        return made
    }

    /// "Play a test sound": the tone before a Speaking recording.
    public func testSound() async {
        await speech.prompts.beep()
        soundPlayed = true
    }

    /// "Test microphone": three seconds, then the recording plays back (docs/07 §5.4).
    public func testMicrophone() async {
        let devices = speech
        guard await devices.microphone.request() else {
            mic = .denied
            return
        }
        mic = .recording
        do {
            let audio = try await devices.recorder.record(seconds: Self.micSeconds * devices.timeScale) { _ in }
            let file = FileManager.default.temporaryDirectory.appendingPathComponent("toefly-mic-check.wav")
            try audio.wav.write(to: file)
            mic = .ok
            await devices.prompts.play(file)
        } catch {
            mic = .failed
        }
    }
}

/// Mock exams in Library (docs/07-ux-ui.md §5.12): the unfinished session, "Start a mock exam" and the results of the
/// mock exams and the diagnostic, newest first.
@MainActor
@Observable
public final class ExamListViewModel {
    public enum LoadState: Equatable {
        case loading, loaded
        case failed(APIError)
    }

    public private(set) var loadState: LoadState = .loading
    public private(set) var active: ExamSession?
    public private(set) var results: [ExamResult] = []

    private let repository: any MockExamRepository

    public init(repository: any MockExamRepository) {
        self.repository = repository
    }

    public func load() async {
        if loadState != .loaded {
            loadState = .loading
        }
        do {
            async let active = repository.activeSession()
            async let results = repository.results(kind: nil)
            (self.active, self.results) = try await (active, results)
            loadState = .loaded
        } catch {
            loadState = .failed(APIError.from(error))
        }
    }

    /// "4.5 · B2" or "Pending" of a row.
    public static func summary(_ result: ExamResult) -> String {
        guard let overall = result.overall else { return result.status == .abandoned ? "No result" : "Pending" }
        return "\(Band.format(overall)) · \(result.cefr ?? Band.cefr(of: overall))"
    }

    /// "Mock exam · Dec 10".
    public static func title(_ result: ExamResult, timeZone: TimeZone = .current) -> String {
        guard let date = result.completedAt ?? result.startedAt else { return result.kind.label }
        return "\(result.kind.label) · \(date.formatted(DateText.style(timeZone).month(.abbreviated).day()))"
    }
}

/// The score report (docs/07-ux-ui.md §5.4 Result, §5.12 Results; US-03.02, US-12.03): read again every 5 s while
/// Writing or Speaking is still being scored (AC-12.03.3).
@MainActor
@Observable
public final class ExamResultViewModel {
    public enum LoadState: Equatable {
        case loading, loaded
        /// The session ended before the finish: no result (AC-12.02.4).
        case abandoned
        case failed(APIError)
    }

    public static let pollSeconds = 5

    public let sessionId: UUID
    public private(set) var loadState: LoadState = .loading
    public private(set) var result: ExamResult?
    public private(set) var report: ExamReport?
    private var previous: ExamResult?

    private let repository: any MockExamRepository
    private let timeZone: TimeZone

    public init(
        sessionId: UUID,
        result: ExamResult? = nil,
        repository: any MockExamRepository,
        timeZone: TimeZone = .current,
    ) {
        self.sessionId = sessionId
        self.repository = repository
        self.timeZone = timeZone
        if let result {
            apply(result)
            loadState = .loaded
        }
    }

    public var kind: ExamKind {
        result?.kind ?? .mockExam
    }

    public var title: String {
        guard let result else { return "Result" }
        if result.kind == .diagnostic {
            return "Your starting level"
        }
        return ExamListViewModel.title(result, timeZone: timeZone)
    }

    public var estimateText: String {
        kind == .diagnostic ? "AI estimate · based on a short diagnostic" : "AI estimate"
    }

    /// Polling continues while a section is pending (AC-12.03.3).
    public var isPolling: Bool {
        report?.pending == true && loadState == .loaded
    }

    /// "Compared with your diagnostic: +1.0".
    public var comparisonText: String? {
        guard let delta = report?.delta, let previous else { return nil }
        let what = switch (kind, previous.kind) {
        case (.mockExam, .diagnostic): "your diagnostic"
        case (.diagnostic, _): "your last diagnostic"
        default: "your last mock exam"
        }
        return "Compared with \(what): \(ExamReport.formatDelta(delta))"
    }

    public func load() async {
        do {
            guard let result = try await repository.result(sessionId: sessionId) else {
                let session = try await repository.session(id: sessionId)
                loadState = session.status == .abandoned ? .abandoned : .failed(.server(
                    status: 409,
                    title: "The result is not ready yet.",
                    traceId: nil,
                ))
                return
            }
            if result.status == .abandoned {
                loadState = .abandoned
                return
            }
            if previous == nil, let history = try? await repository.results(kind: nil) {
                previous = ExamReport.previous(of: result, in: history)
            }
            apply(result)
            loadState = .loaded
        } catch {
            if result == nil {
                loadState = .failed(error)
            }
        }
    }

    private func apply(_ result: ExamResult) {
        self.result = result
        report = ExamReport(result, previous: previous)
    }
}
