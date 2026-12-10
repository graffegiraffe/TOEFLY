import Foundation

/// Writing and Speaking submissions (assessment-service, docs/05-api-contracts.md §6.5).
public protocol AssessmentRepository: Sendable {
    /// The submission of a week task, if one was started (newest first).
    func submission(weekTaskId: UUID) async throws(APIError) -> SubmissionSummary?
    func createSubmission(itemSetId: UUID, weekTaskId: UUID?, interviewSessionId: UUID?) async throws(APIError)
        -> Submission
    /// A Writing or Speaking task of an exam module (`examSessionId`, mode `EXAM`), handed in with the module
    /// (docs/05-api-contracts.md §6.9); the same key returns the same submission.
    func createExamSubmission(itemSetId: UUID, examSessionId: UUID, idempotencyKey: String) async throws(APIError)
        -> Submission
    func submission(id: UUID) async throws(APIError) -> Submission
    /// Autosaves the draft text with `If-Match: "version"`; returns the new aggregate version.
    func saveDraft(submissionId: UUID, text: String, elapsedSeconds: Int, version: Int) async throws(APIError) -> Int
    /// Binds a speech-service recording to a Speaking item with `If-Match`; returns the new aggregate version.
    func attachRecording(submissionId: UUID, itemId: UUID, recordingId: UUID, version: Int) async throws(APIError)
        -> Int
    /// Hands the current version in for the AI check; the same key returns the same answer (AC-09.02.4).
    func submit(submissionId: UUID, idempotencyKey: String) async throws(APIError) -> Submission
    /// Starts Attempt 2 or 3 with the text of the previous version (AC-11.05.1).
    func createVersion(submissionId: UUID, idempotencyKey: String) async throws(APIError)
    /// Waits on the check stream `GET /submissions/{id}/events` (AC-11.03.1) until the check ends there
    /// (`evaluation.completed`, `evaluation.deferred` or a status outside the check) or the stream closes.
    func nextEvaluationEvent(submissionId: UUID) async throws(APIError)
}

/// Recordings, transcripts and pronunciation of speech-service (docs/05-api-contracts.md §6.6, ADR-0035).
public protocol SpeechRepository: Sendable {
    /// create → presigned PUT → upload-completion; returns the recording id (AC-10.04.1).
    func upload(_ audio: RecordedAudio) async throws(APIError) -> UUID
    func recording(id: UUID) async throws(APIError) -> RecordingInfo
    /// nil while the result is not there (404).
    func pronunciation(recordingId: UUID) async throws(APIError) -> Pronunciation?
    func transcript(recordingId: UUID) async throws(APIError) -> Transcript?
}

/// Item sets of content-service for display, without keys (docs/05-api-contracts.md §6.2).
public protocol ContentRepository: Sendable {
    func openItemSet(id: UUID) async throws(APIError) -> OpenItemSet
}

/// Toefly Tutor: chat threads with streamed answers, weekly reviews and the AI interviewer
/// (tutor-agent-service, docs/05-api-contracts.md §6.8).
public protocol TutorRepository: Sendable {
    func threads() async throws(APIError) -> [TutorThread]
    func createThread(context: ChatContext?) async throws(APIError) -> TutorThread
    func messages(threadId: UUID) async throws(APIError) -> [TutorMessage]
    /// Switches the explanation language of a thread (06 §4.1, AC-17.06.1).
    func setLanguage(_ language: ExplanationLanguage, threadId: UUID) async throws(APIError) -> TutorThread
    /// Sends a message; the answer streams as SSE (AC-17.01.1). Refusals before the model runs throw.
    func send(_ text: String, context: ChatContext?, threadId: UUID) async throws(APIError)
        -> AsyncThrowingStream<ChatStreamItem, any Error>
    /// Resumes a dropped answer after `Last-Event-ID` (AC-17.01.4).
    func resume(threadId: UUID, messageId: UUID, lastEventId: String?) async throws(APIError)
        -> AsyncThrowingStream<ChatStreamItem, any Error>
    /// Stop: the partial text stays as `INTERRUPTED`.
    func stop(threadId: UUID, messageId: UUID) async
    /// The review of a week, or the latest one without a week; nil when it is not generated yet.
    func weeklyReview(weekId: UUID?) async throws(APIError) -> WeeklyReview?
    func startInterview(itemSetId: UUID, weekTaskId: UUID?) async throws(APIError) -> InterviewSession
}
