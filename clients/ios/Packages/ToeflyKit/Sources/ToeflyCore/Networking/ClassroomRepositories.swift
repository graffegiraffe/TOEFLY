import Foundation

/// The tutor workspace, invitations, enrollments and comment threads (classroom-service,
/// docs/05-api-contracts.md §6.11).
public protocol ClassroomRepository: Sendable {
    // The tutor (EP-22).
    func workspace() async throws(APIError) -> TutorWorkspace
    func students() async throws(APIError) -> StudentRoster
    /// `403 not-your-student` for a learner of another tutor (AC-22.06.5).
    func student(id: UUID) async throws(APIError) -> TutorStudent
    func invitations() async throws(APIError) -> [Invitation]
    /// A code and a link for as many students as there are free seats (AC-22.02.1).
    func createInvitation() async throws(APIError) -> Invitation
    /// The code and the link stop working at once (AC-22.02.2).
    func revokeInvitation(id: UUID) async throws(APIError)

    // The learner (EP-22, EP-26).
    func enrollments() async throws(APIError) -> [Enrollment]
    func previewInvitation(code: String) async throws(APIError) -> InvitationPreview
    /// "Join"; a refusal the screen explains comes back as `.refused` (AC-22.03.3–22.03.7).
    func acceptInvitation(code: String, replaceCurrentTutor: Bool) async throws(APIError) -> JoinOutcome
    /// "Leave tutor" for the learner, "Remove student" for the tutor (AC-26.02.1, AC-22.07.1).
    func endEnrollment(id: UUID) async throws(APIError)

    // Comment threads (US-25.01).
    func threads(on target: CommentTarget) async throws(APIError) -> [CommentThread]
    func startThread(on target: CommentTarget, body: String) async throws(APIError) -> CommentThread
    func reply(threadId: UUID, body: String) async throws(APIError) -> Comment
    /// "Resolve" and "Reopen" (AC-25.01.4).
    func setResolved(threadId: UUID, resolved: Bool) async throws(APIError) -> CommentThread
}

/// The weeks of the tutor's students and the drafts waiting for approval (planning-service,
/// docs/05-api-contracts.md §6.7).
public protocol TutorPlanningRepository: Sendable {
    func studentWeeks(studentId: UUID) async throws(APIError) -> [WeekSummary]
    /// The drafts of every student, the earliest deadline first (AC-23.02.1).
    func pendingApprovals() async throws(APIError) -> [PendingApproval]
    /// A week of a student; drafts included (AC-23.01.1).
    func week(id: UUID) async throws(APIError) -> Week
    /// "Approve week" with an optional note to the student (AC-23.02.2).
    func approve(weekId: UUID, note: String?) async throws(APIError) -> Week
}

/// The Writing and Speaking work of a student for the tutor (assessment-service `listSubmissions?studentId`).
public protocol TutorSubmissionsRepository: Sendable {
    func submissions(studentId: UUID) async throws(APIError) -> [StudentSubmission]
}

/// A row of "Submissions" on the student card (docs/07-ux-ui.md §5.22).
public struct StudentSubmission: Sendable, Equatable, Identifiable, Hashable {
    public var id: UUID
    public var taskType: TaskType
    public var status: SubmissionStatus
    public var versionNo: Int
    public var score: Double?
    public var createdAt: Date

    public init(
        id: UUID,
        taskType: TaskType,
        status: SubmissionStatus,
        versionNo: Int,
        score: Double?,
        createdAt: Date,
    ) {
        self.id = id
        self.taskType = taskType
        self.status = status
        self.versionNo = versionNo
        self.score = score
        self.createdAt = createdAt
    }
}
