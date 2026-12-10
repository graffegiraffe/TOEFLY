import AssessmentAPI
import ClassroomAPI
import Foundation
import OpenAPIRuntime
import PlanningAPI

public struct LiveClassroomRepository: ClassroomRepository {
    private typealias Schemas = ClassroomAPI.Components.Schemas

    private let client: ClassroomAPI.Client
    private let makeKey: @Sendable () -> String

    public init(
        client: ClassroomAPI.Client,
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.client = client
        self.makeKey = makeKey
    }

    public func workspace() async throws(APIError) -> TutorWorkspace {
        try await call {
            guard case let .ok(ok) = try await client.getTutorProfile() else { throw APIError.unexpected }
            let profile = try ok.body.json
            return TutorWorkspace(
                displayName: profile.displayName,
                state: WorkspaceState(rawValue: profile.workspace.state.rawValue) ?? .none,
                seatLimit: profile.workspace.seatLimit,
                seatsUsed: profile.workspace.seatsUsed,
            )
        }
    }

    public func students() async throws(APIError) -> StudentRoster {
        try await call {
            guard case let .ok(ok) = try await client.listStudents() else { throw APIError.unexpected }
            let list = try ok.body.json
            return StudentRoster(
                students: list.items.compactMap { row in
                    guard let id = UUID(uuidString: row.studentId),
                          let enrollmentId = UUID(uuidString: row.enrollmentId) else { return nil }
                    return TutorStudent(
                        id: id,
                        enrollmentId: enrollmentId,
                        displayName: row.displayName,
                        email: row.email,
                        enrolledAt: row.enrolledAt,
                    )
                },
                seatLimit: list.seatLimit,
                seatsUsed: list.seatsUsed,
            )
        }
    }

    public func student(id: UUID) async throws(APIError) -> TutorStudent {
        try await call {
            guard case let .ok(ok) = try await client.getStudent(path: .init(studentId: id.lowercased))
            else { throw APIError.unexpected }
            let detail = try ok.body.json
            guard let enrollmentId = UUID(uuidString: detail.enrollmentId) else { throw APIError.unexpected }
            return TutorStudent(
                id: id,
                enrollmentId: enrollmentId,
                displayName: detail.displayName,
                email: detail.email,
                enrolledAt: detail.enrolledAt,
                scopes: detail.scopes.compactMap { DataScope(rawValue: $0.rawValue) },
            )
        }
    }

    public func invitations() async throws(APIError) -> [Invitation] {
        try await call {
            guard case let .ok(ok) = try await client.listInvitations() else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap(ClassroomMapping.invitation)
        }
    }

    public func createInvitation() async throws(APIError) -> Invitation {
        try await call {
            let output = try await client.createInvitation(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init()),
            )
            guard case let .created(created) = output,
                  let invitation = try ClassroomMapping.invitation(created.body.json) else { throw APIError.unexpected }
            return invitation
        }
    }

    public func revokeInvitation(id: UUID) async throws(APIError) {
        try await call {
            let output = try await client.revokeInvitation(path: .init(invitationId: id.lowercased))
            guard case .noContent = output else { throw APIError.unexpected }
        }
    }

    public func enrollments() async throws(APIError) -> [Enrollment] {
        try await call {
            guard case let .ok(ok) = try await client.listMyEnrollments() else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap(ClassroomMapping.enrollment)
        }
    }

    public func previewInvitation(code: String) async throws(APIError) -> InvitationPreview {
        try await call {
            guard case let .ok(ok) = try await client.previewInvitation(path: .init(code: code))
            else { throw APIError.unexpected }
            let preview = try ok.body.json
            return InvitationPreview(
                tutorName: preview.tutorName,
                tutorBio: preview.tutorBio,
                valid: preview.valid,
                scopes: preview.scopes.compactMap { DataScope(rawValue: $0.rawValue) },
                hiddenFromTutor: preview.hiddenFromTutor.compactMap { HiddenFromTutor(rawValue: $0.rawValue) },
            )
        }
    }

    public func acceptInvitation(code: String, replaceCurrentTutor: Bool) async throws(APIError) -> JoinOutcome {
        do {
            let output = try await client.acceptInvitation(
                path: .init(code: code),
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(replaceCurrentTutor: replaceCurrentTutor)),
            )
            guard case let .created(created) = output,
                  let enrollment = try ClassroomMapping.enrollment(created.body.json) else { throw APIError.unexpected }
            return .joined(enrollment)
        } catch {
            if let problem = ProblemError.of(error),
               let refusal = JoinRefusal.of(code: problem.code, status: problem.status) {
                return .refused(refusal)
            }
            throw APIError.from(error)
        }
    }

    public func endEnrollment(id: UUID) async throws(APIError) {
        try await call {
            let output = try await client.endEnrollment(path: .init(enrollmentId: id.lowercased))
            guard case .noContent = output else { throw APIError.unexpected }
        }
    }

    public func threads(on target: CommentTarget) async throws(APIError) -> [CommentThread] {
        try await call {
            guard let type = Schemas.CommentTargetType(rawValue: target.type.rawValue)
            else { throw APIError.unexpected }
            let output = try await client.listCommentThreads(query: .init(
                targetType: type,
                targetId: target.id.lowercased,
                studentId: target.studentId?.lowercased,
            ))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap(ClassroomMapping.thread)
        }
    }

    public func startThread(on target: CommentTarget, body: String) async throws(APIError) -> CommentThread {
        try await call {
            guard let type = Schemas.CommentTargetType(rawValue: target.type.rawValue)
            else { throw APIError.unexpected }
            let output = try await client.createCommentThread(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(
                    targetType: type,
                    targetId: target.id.lowercased,
                    studentId: target.studentId?.lowercased,
                    body: body,
                )),
            )
            guard case let .created(created) = output,
                  let thread = try ClassroomMapping.thread(created.body.json) else { throw APIError.unexpected }
            return thread
        }
    }

    public func reply(threadId: UUID, body: String) async throws(APIError) -> Comment {
        try await call {
            let output = try await client.addComment(
                path: .init(threadId: threadId.lowercased),
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(body: body)),
            )
            guard case let .created(created) = output,
                  let comment = try ClassroomMapping.comment(created.body.json) else { throw APIError.unexpected }
            return comment
        }
    }

    public func setResolved(threadId: UUID, resolved: Bool) async throws(APIError) -> CommentThread {
        try await call {
            let output = try await client.patchCommentThread(
                path: .init(threadId: threadId.lowercased),
                body: .json(.init(resolved: resolved)),
            )
            guard case let .ok(ok) = output,
                  let thread = try ClassroomMapping.thread(ok.body.json) else { throw APIError.unexpected }
            return thread
        }
    }
}

enum ClassroomMapping {
    typealias Schemas = ClassroomAPI.Components.Schemas

    static func invitation(_ dto: Schemas.Invitation) -> Invitation? {
        guard let id = UUID(uuidString: dto.invitationId),
              let status = InvitationStatus(rawValue: dto.status.rawValue) else { return nil }
        return Invitation(
            id: id,
            code: dto.code,
            url: URL(string: dto.url),
            status: status,
            maxUses: dto.maxUses,
            usesCount: dto.usesCount,
            expiresAt: dto.expiresAt,
            createdAt: dto.createdAt,
        )
    }

    static func enrollment(_ dto: Schemas.Enrollment) -> Enrollment? {
        guard let id = UUID(uuidString: dto.enrollmentId), let tutorId = UUID(uuidString: dto.tutorId),
              let status = EnrollmentStatus(rawValue: dto.status.rawValue) else { return nil }
        return Enrollment(
            id: id,
            tutorId: tutorId,
            tutorName: dto.tutorName,
            status: status,
            scopes: dto.scopes.compactMap { DataScope(rawValue: $0.rawValue) },
            startedAt: dto.startedAt,
        )
    }

    static func comment(_ dto: Schemas.Comment) -> Comment? {
        guard let id = UUID(uuidString: dto.commentId), let authorId = UUID(uuidString: dto.authorId),
              let role = AuthorRole(rawValue: dto.authorRole.rawValue) else { return nil }
        return Comment(
            id: id,
            authorId: authorId,
            authorRole: role,
            authorName: dto.authorName,
            body: dto.body,
            createdAt: dto.createdAt,
        )
    }

    static func thread(_ dto: Schemas.CommentThread) -> CommentThread? {
        guard let id = UUID(uuidString: dto.threadId), let targetId = UUID(uuidString: dto.targetId),
              let studentId = UUID(uuidString: dto.studentId),
              let type = CommentTargetType(rawValue: dto.targetType.rawValue) else { return nil }
        return CommentThread(
            id: id,
            targetType: type,
            targetId: targetId,
            studentId: studentId,
            anchor: dto.anchor.map { CommentAnchor(start: $0.start, end: $0.end, quote: $0.quote) },
            resolved: dto.resolved,
            createdAt: dto.createdAt,
            comments: dto.comments.compactMap(comment),
        )
    }
}

extension LivePlanningRepository: TutorPlanningRepository {
    public func studentWeeks(studentId: UUID) async throws(APIError) -> [WeekSummary] {
        try await call {
            let output = try await client.listStudentWeeks(path: .init(studentId: studentId.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            let zone = timeZone()
            return try ok.body.json.items.compactMap { PlanningMapping.summary($0, timeZone: zone) }
                .sorted { $0.weekNo < $1.weekNo }
        }
    }

    public func pendingApprovals() async throws(APIError) -> [PendingApproval] {
        try await call {
            let output = try await client.listPendingApprovals(query: .init(sort: .approvalDeadline, limit: 100))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap { dto in
                guard let weekId = UUID(uuidString: dto.weekId), let studentId = UUID(uuidString: dto.studentId)
                else { return nil }
                return PendingApproval(
                    weekId: weekId,
                    weekNo: dto.weekNo,
                    studentId: studentId,
                    studentName: dto.studentName,
                    approvalDeadline: dto.approvalDeadline,
                    taskCount: dto.taskCount,
                    rationale: dto.rationale,
                )
            }.sorted { $0.approvalDeadline < $1.approvalDeadline }
        }
    }

    public func approve(weekId: UUID, note: String?) async throws(APIError) -> Week {
        try await call {
            let trimmed = note?.trimmingCharacters(in: .whitespacesAndNewlines)
            let output = try await client.approveWeek(
                path: .init(weekId: weekId.lowercased),
                headers: .init(idempotencyKey: UUID().uuidString.lowercased()),
                body: .json(.init(note: trimmed?.isEmpty == false ? trimmed : nil)),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try PlanningMapping.week(ok.body.json, timeZone: timeZone())
        }
    }
}

extension LiveAssessmentRepository: TutorSubmissionsRepository {
    public func submissions(studentId: UUID) async throws(APIError) -> [StudentSubmission] {
        try await call {
            let output = try await client.listSubmissions(query: .init(studentId: studentId.lowercased, limit: 50))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap { row in
                guard let id = UUID(uuidString: row.id), let type = TaskType(rawValue: row.taskType.rawValue)
                else { return nil }
                return StudentSubmission(
                    id: id,
                    taskType: type,
                    status: SubmissionStatus(rawValue: row.status.rawValue) ?? .draft,
                    versionNo: row.currentVersionNo,
                    score: row.latestScore,
                    createdAt: row.createdAt,
                )
            }
        }
    }
}
