import Foundation
import Observation
import ToeflyCore

/// Invitations (docs/07-ux-ui.md §5.26, US-22.02): seats, "Invite student", the code to copy or share and the list
/// with "Revoke".
@MainActor
@Observable
public final class InvitationsViewModel {
    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var workspace: TutorWorkspace?
    public private(set) var invitations: [Invitation] = []
    /// The invitation just made: its code and link are shown at the top.
    public private(set) var created: Invitation?
    public private(set) var working = false
    public private(set) var error: APIError?
    public var revoking: Invitation?

    private let classroom: any ClassroomRepository

    public init(classroom: any ClassroomRepository) {
        self.classroom = classroom
    }

    public var canInvite: Bool {
        guard let workspace else { return false }
        return workspace.state == .active && workspace.seatsUsed < workspace.seatLimit
    }

    /// AC-22.04.1 on the tutor's side: no free seat, no new invitation.
    public var seatsNote: String? {
        guard let workspace, workspace.seatsUsed >= workspace.seatLimit else { return nil }
        return "All \(workspace.seatLimit) seats are taken. Remove a student or change your plan on the web."
    }

    /// "Join me on TOEFLY with the code K7F2-9QXA: <link>" for the share sheet (AC-22.02.3).
    public func shareText(_ invitation: Invitation) -> String {
        let link = invitation.url.map { ": \($0.absoluteString)" } ?? ""
        return "Join me on TOEFLY with the code \(invitation.formattedCode)\(link)"
    }

    public func load() async {
        if loadState != .loaded {
            loadState = .loading
        }
        do {
            workspace = try await classroom.workspace()
            invitations = try await classroom.invitations()
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    public func invite() async {
        guard !working else { return }
        working = true
        error = nil
        defer { working = false }
        do {
            let invitation = try await classroom.createInvitation()
            created = invitation
            invitations.insert(invitation, at: 0)
        } catch {
            self.error = error
        }
    }

    /// "Revoke" after the confirmation (AC-22.02.2).
    public func revoke(_ invitation: Invitation) async {
        guard !working else { return }
        working = true
        error = nil
        defer { working = false }
        do {
            try await classroom.revokeInvitation(id: invitation.id)
            if let index = invitations.firstIndex(where: { $0.id == invitation.id }) {
                invitations[index].status = .revoked
            }
            if created?.id == invitation.id {
                created = nil
            }
        } catch {
            self.error = error
        }
    }
}

/// Comment threads on a submission, for the tutor and the student (docs/07-ux-ui.md §3.22, US-25.01): the quote,
/// the replies, "Resolve" / "Reopen" and a new thread on the whole work.
@MainActor
@Observable
public final class CommentThreadsViewModel {
    public static let maxLength = 2000

    public let target: CommentTarget
    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var threads: [CommentThread] = []
    public var newThread = ""
    public var replies: [UUID: String] = [:]
    /// A learner starts threads only with a tutor; without one the threads of a former tutor are only read
    /// (AC-25.01.5, AC-26.02.3).
    public var canStart = true
    public private(set) var sending = false
    public private(set) var error: APIError?

    private let classroom: any ClassroomRepository
    public let now: @Sendable () -> Date

    public init(
        target: CommentTarget,
        classroom: any ClassroomRepository,
        now: @escaping @Sendable () -> Date = Date.init,
    ) {
        self.target = target
        self.classroom = classroom
        self.now = now
    }

    /// Open threads first, each in the order it was started.
    public var ordered: [CommentThread] {
        threads.filter { !$0.resolved }.sorted { $0.createdAt < $1.createdAt }
            + threads.filter(\.resolved).sorted { $0.createdAt < $1.createdAt }
    }

    public func canSend(_ text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return !trimmed.isEmpty && trimmed.count <= Self.maxLength && !sending
    }

    public func load() async {
        if loadState != .loaded {
            loadState = .loading
        }
        do {
            threads = try await classroom.threads(on: target)
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    /// The panel is shown when a thread can be started or one exists.
    public var isVisible: Bool {
        canStart || !threads.isEmpty
    }

    public func startThread() async {
        let text = newThread.trimmingCharacters(in: .whitespacesAndNewlines)
        guard canStart, canSend(text) else { return }
        await send { () async throws(APIError) in
            let thread = try await self.classroom.startThread(on: self.target, body: text)
            self.threads.append(thread)
            self.newThread = ""
        }
    }

    public func reply(to threadId: UUID) async {
        let text = (replies[threadId] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard canSend(text), let index = threads.firstIndex(where: { $0.id == threadId }) else { return }
        await send { () async throws(APIError) in
            let comment = try await self.classroom.reply(threadId: threadId, body: text)
            if self.threads.indices.contains(index), self.threads[index].id == threadId {
                self.threads[index].comments.append(comment)
            }
            self.replies[threadId] = nil
        }
    }

    /// "Resolve" folds the thread, "Reopen" opens it again (AC-25.01.4).
    public func toggleResolved(_ threadId: UUID) async {
        guard let thread = threads.first(where: { $0.id == threadId }) else { return }
        await send { () async throws(APIError) in
            let updated = try await self.classroom.setResolved(threadId: threadId, resolved: !thread.resolved)
            if let index = self.threads.firstIndex(where: { $0.id == threadId }) {
                self.threads[index] = updated
            }
        }
    }

    private func send(_ action: @MainActor () async throws(APIError) -> Void) async {
        guard !sending else { return }
        sending = true
        error = nil
        defer { sending = false }
        do {
            try await action()
        } catch {
            self.error = error
        }
    }
}

/// A Writing submission for the tutor (docs/07-ux-ui.md §5.26), or for the learner from a notification: the review of
/// phase 12c without the actions of the editor, and the comment threads on the work (the tutor names the student).
@MainActor
@Observable
public final class TutorSubmissionViewModel {
    public enum Stage {
        case loading
        case failed(APIError)
        case review(WritingReviewViewModel)
    }

    public let submissionId: UUID
    public let comments: CommentThreadsViewModel
    public private(set) var stage: Stage = .loading
    /// For a learner: whether a new thread can be started (a tutor is there, AC-25.01.5); nil for the tutor.
    public var canStartThreads: (@MainActor () async -> Bool)?

    private let assessment: any AssessmentRepository
    private let content: any ContentRepository

    public init(
        submissionId: UUID,
        studentId: UUID?,
        assessment: any AssessmentRepository,
        content: any ContentRepository,
        classroom: any ClassroomRepository,
        now: @escaping @Sendable () -> Date = Date.init,
    ) {
        self.submissionId = submissionId
        self.assessment = assessment
        self.content = content
        comments = CommentThreadsViewModel(
            target: CommentTarget(type: .submissionVersion, id: submissionId, studentId: studentId),
            classroom: classroom,
            now: now,
        )
    }

    public func load() async {
        if case .review = stage {
            await comments.load()
            return
        }
        stage = .loading
        do {
            let submission = try await assessment.submission(id: submissionId)
            // The task text helps but is not needed: without it the review shows the work alone.
            let itemSet = try? await content.openItemSet(id: submission.itemSetId)
            let review = WritingReviewViewModel(submission: submission, itemSet: itemSet, repository: assessment)
            stage = .review(review)
        } catch {
            stage = .failed(error)
        }
        if let canStartThreads {
            comments.canStart = await canStartThreads()
        }
        await comments.load()
    }
}

/// Settings → My tutor of a learner (US-26.01, US-22.03): the tutor, the date and what they see with "Leave tutor";
/// without a tutor the code, the tutor card with the consent and "Join".
@MainActor
@Observable
public final class MyTutorViewModel {
    public enum Stage: Equatable {
        case loading
        case failed(APIError)
        case enrolled(Enrollment)
        case enterCode
        /// The tutor card and what they will see (AC-22.03.1).
        case consent(InvitationPreview)
    }

    public var code = ""
    public var isConfirmingLeave = false
    /// "You can have one tutor at a time. Leave <name> and join <new name>?" (AC-22.03.3).
    public var isConfirmingReplace = false
    public private(set) var stage: Stage = .loading
    public private(set) var working = false
    public private(set) var message: String?
    /// The tutor the learner has now; kept while the consent of another one is on screen.
    public private(set) var current: Enrollment?

    private let classroom: any ClassroomRepository
    private var normalizedCode: String?

    public init(classroom: any ClassroomRepository) {
        self.classroom = classroom
    }

    /// "Joined on Nov 3".
    public func since(_ enrollment: Enrollment) -> String {
        "Joined on \(enrollment.startedAt.formatted(.dateTime.month(.abbreviated).day().year().locale(.enUS)))"
    }

    public var replaceQuestion: String {
        guard case let .consent(preview) = stage else { return "" }
        return "You can have one tutor at a time. Leave \(current?.tutorName ?? "your tutor") and join "
            + "\(preview.tutorName)?"
    }

    public func load() async {
        do {
            current = try await classroom.enrollments().first { $0.status == .active }
            stage = current.map(Stage.enrolled) ?? .enterCode
        } catch {
            stage = .failed(error)
        }
    }

    /// "Continue": the code or link becomes the tutor card (AC-22.03.1); a wrong one is explained.
    public func lookUp() async {
        message = nil
        guard let normalized = InviteCode.normalized(code) else {
            message = "Enter the 8-character code or the link from your tutor."
            return
        }
        working = true
        defer { working = false }
        do {
            let preview = try await classroom.previewInvitation(code: normalized)
            guard preview.valid else {
                message = JoinRefusal.expired.message
                return
            }
            normalizedCode = normalized
            stage = .consent(preview)
        } catch .server(status: 404, _, _) {
            message = JoinRefusal.notFound.message
        } catch {
            message = error.message
        }
    }

    /// "Join"; with another tutor the learner confirms leaving them first (AC-22.03.3).
    public func join(replacingCurrent: Bool = false) async {
        guard let normalizedCode, !working else { return }
        if current != nil, !replacingCurrent {
            isConfirmingReplace = true
            return
        }
        working = true
        message = nil
        defer { working = false }
        do {
            switch try await classroom.acceptInvitation(code: normalizedCode, replaceCurrentTutor: replacingCurrent) {
            case let .joined(enrollment):
                current = enrollment
                code = ""
                self.normalizedCode = nil
                stage = .enrolled(enrollment)
            case .refused(.alreadyEnrolled):
                isConfirmingReplace = true
            case let .refused(refusal):
                message = refusal.message
            }
        } catch {
            message = error.message
        }
    }

    public func cancelJoin() {
        normalizedCode = nil
        message = nil
        stage = current.map(Stage.enrolled) ?? .enterCode
    }

    /// Shows the code field while the learner still has a tutor (joining another one replaces them).
    public func changeTutor() {
        message = nil
        stage = .enterCode
    }

    /// "Leave tutor" after the confirmation; the learner keeps everything (AC-26.02.1, AC-26.02.3).
    public func leave() async {
        guard let current, !working else { return }
        working = true
        defer { working = false }
        do {
            try await classroom.endEnrollment(id: current.id)
            self.current = nil
            stage = .enterCode
            message = "You left \(current.tutorName). Your progress is saved."
        } catch {
            message = error.message
        }
    }
}
