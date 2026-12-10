import Foundation

/// The diagnostic and the mock exam (mockexam-service, docs/05-api-contracts.md §6.9).
public protocol MockExamRepository: Sendable {
    /// Starts a session; the one already running is returned as `.resumed` (INV-EXM-05). `403` without the
    /// `MOCK_EXAM` right and `422 exam-pool-exhausted` throw.
    func start(kind: ExamKind, weekTaskId: UUID?) async throws(APIError) -> ExamStart
    /// The session in progress, if any.
    func activeSession() async throws(APIError) -> ExamSession?
    func session(id: UUID) async throws(APIError) -> ExamSession
    /// The current module with the saved answers and the server deadline; nil once the session has none
    /// (handed in or abandoned, `409`).
    func currentModule(sessionId: UUID) async throws(APIError) -> ExamModule?
    /// Saves the answer of a closed item; the problem when the module is gone (the answer is then dropped).
    func recordAnswer(_ answer: Answer, itemId: UUID, moduleId: UUID, sessionId: UUID) async throws(APIError)
        -> ExamProblem?
    /// Hands the module in with its Writing and Speaking submissions; the same key returns the same transition, a
    /// module that is no longer current comes back as `.gone`.
    func submitModule(
        sessionId: UUID,
        moduleId: UUID,
        idempotencyKey: String,
        submissionIds: [UUID],
        speakingSkipped: Bool,
    ) async throws(APIError) -> ExamHandIn
    /// "Exit exam" (AC-12.02.5).
    func abandon(sessionId: UUID) async throws(APIError)
    /// nil while the session is not handed in (`409 exam-result-not-ready`).
    func result(sessionId: UUID) async throws(APIError) -> ExamResult?
    /// The history of results, newest first.
    func results(kind: ExamKind?) async throws(APIError) -> [ExamResult]
}

/// The answer to a module hand-in.
public enum ExamHandIn: Sendable, Equatable {
    case transition(ExamTransition)
    /// The module is no longer the current one on the server (time ran out, already handed in, session closed).
    case gone(ExamProblem)
}
