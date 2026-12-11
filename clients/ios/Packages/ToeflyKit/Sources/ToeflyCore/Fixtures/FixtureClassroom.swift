import Foundation

/// classroom-service of the in-memory backend (phase 12e): the workspace of the tutor Anna Kowalska with two
/// students, her invitations, the learner's enrollment and the comment threads on a Writing submission.
struct FixtureClassroom {
    struct Student {
        var id: String
        var enrollmentId: String
        var name: String
        var email: String
    }

    struct Invite {
        var id: String
        var code: String
        var status = "PENDING"
        var usesCount = 0
        var createdAt: String
    }

    static let tutorId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a2e10"
    static let tutorName = "Anna Kowalska"
    /// Maria is the learner of the student scenarios; Ivan is the second student of Anna.
    static let mariaId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a2e01"
    static let ivanId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a2e03"
    /// A code that works and one that expired (both in the alphabet of AC-22.02.1).
    static let validCode = "K7F29QXA"
    static let expiredCode = "EXPRD234"

    private(set) var students: [Student]
    private(set) var invites: [Invite]
    /// The learner's own enrollment (the student scenarios start without a tutor).
    private(set) var enrollment: [String: Any]?
    private var threads: [[String: Any]]
    private var counter = 300
    private let now: @Sendable () -> Date

    init(now: @escaping @Sendable () -> Date) {
        self.now = now
        students = [
            Student(
                id: Self.mariaId,
                enrollmentId: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6001",
                name: "Maria Petrova",
                email: "maria.petrova@example.com",
            ),
            Student(
                id: Self.ivanId,
                enrollmentId: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6002",
                name: "Ivan Sokolov",
                email: "ivan.sokolov@example.com",
            ),
        ]
        invites = [Invite(
            id: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6101",
            code: "B4WN7KTZ",
            createdAt: "2026-11-17T09:00:00Z",
        )]
        threads = [[
            "threadId": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6201",
            "targetType": "SUBMISSION_VERSION",
            "targetId": FixtureOpenTasks.seededWritingId,
            "studentId": Self.mariaId,
            "tutorId": Self.tutorId,
            "anchor": ["start": 0, "end": 21, "quote": "Dear Professor Miller"],
            "resolved": false,
            "createdAt": "2026-11-18T10:00:00Z",
            "comments": [
                Self.comment("6301", role: "TUTOR", text: "Good start. Say why you write in the first line."),
                Self.comment("6302", role: "STUDENT", text: "Thank you, I will add it in Attempt 2."),
            ],
        ]]
    }

    private static func comment(_ suffix: String, role: String, text: String) -> [String: Any] {
        [
            "commentId": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a\(suffix)",
            "authorId": role == "TUTOR" ? tutorId : mariaId,
            "authorRole": role,
            "authorName": role == "TUTOR" ? tutorName : "Maria Petrova",
            "body": text,
            "createdAt": role == "TUTOR" ? "2026-11-18T10:00:00Z" : "2026-11-18T12:30:00Z",
        ]
    }

    private mutating func newId(_ prefix: String) -> String {
        defer { counter += 1 }
        return String(format: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a\(prefix)%03d", counter)
    }

    private var stamp: String {
        Timestamp.string(from: now())
    }

    // MARK: The tutor

    func tutorProfile() -> (Int, Any?) {
        (200, [
            "tutorId": Self.tutorId,
            "displayName": Self.tutorName,
            "bio": "Former TOEFL examiner. Speaking and Writing.",
            "configured": true,
            "version": 2,
            "workspace": ["state": "ACTIVE", "seatLimit": 10, "seatsUsed": students.count, "planTierCode": "TUTOR"],
        ])
    }

    func listStudents() -> (Int, Any?) {
        (200, [
            "items": students.map { student in
                [
                    "studentId": student.id, "enrollmentId": student.enrollmentId, "displayName": student.name,
                    "email": student.email, "enrolledAt": "2026-11-03T08:00:00Z",
                ]
            },
            "seatLimit": 10,
            "seatsUsed": students.count,
        ])
    }

    func student(_ id: String) -> (Int, Any?) {
        guard let student = students.first(where: { $0.id == id }) else { return (403, nil) }
        return (200, [
            "studentId": student.id, "enrollmentId": student.enrollmentId, "displayName": student.name,
            "email": student.email, "enrolledAt": "2026-11-03T08:00:00Z",
            "scopes": ["WEEKS", "TASKS", "SUBMISSIONS", "RECORDINGS", "SCORES", "TIME", "REVIEWS"],
        ])
    }

    func listInvitations() -> (Int, Any?) {
        (200, ["items": invites.reversed().map(json)])
    }

    mutating func createInvitation() -> (Int, Any?) {
        let codes = ["M3NP8QRS", "T6VW2XYZ", "H9JK4LMN"]
        let invite = Invite(id: newId("6"), code: codes[max(0, invites.count - 1) % codes.count], createdAt: stamp)
        invites.append(invite)
        return (201, json(invite))
    }

    mutating func revokeInvitation(_ id: String) -> (Int, Any?) {
        guard let index = invites.firstIndex(where: { $0.id == id }) else { return (404, nil) }
        guard invites[index].status == "PENDING" else { return (409, nil) }
        invites[index].status = "REVOKED"
        return (204, nil)
    }

    private func json(_ invite: Invite) -> [String: Any] {
        [
            "invitationId": invite.id, "code": invite.code,
            "token": "tok_" + String(repeating: invite.code.lowercased(), count: 5).prefix(39),
            "url": "https://app.toefly.app/join/" + invite.code.lowercased(),
            "status": invite.status, "maxUses": 8, "usesCount": invite.usesCount,
            "expiresAt": "2026-12-31T09:00:00Z", "createdAt": invite.createdAt,
        ]
    }

    // MARK: The learner

    func listEnrollments() -> (Int, Any?) {
        (200, ["items": enrollment.map { [$0] } ?? []])
    }

    func preview(_ code: String) -> (Int, Any?) {
        guard code == Self.validCode || code == Self.expiredCode else { return (404, nil) }
        return (200, [
            "tutorName": Self.tutorName,
            "tutorBio": "Former TOEFL examiner. Speaking and Writing.",
            "valid": code == Self.validCode,
            "expiresAt": "2026-12-31T09:00:00Z",
            "scopes": ["WEEKS", "TASKS", "SUBMISSIONS", "RECORDINGS", "SCORES", "TIME", "REVIEWS"],
            "hiddenFromTutor": ["TUTOR_CHAT", "PAYMENTS"],
        ])
    }

    mutating func accept(_ code: String, body: [String: Any]) -> (Int, Any?) {
        switch code {
        case Self.validCode:
            if enrollment != nil, body["replaceCurrentTutor"] as? Bool != true {
                return (409, problem("ALREADY_ENROLLED", "You already have a tutor"))
            }
            let joined: [String: Any] = [
                "enrollmentId": newId("6"), "tutorId": Self.tutorId, "tutorName": Self.tutorName,
                "studentId": Self.mariaId, "status": "ACTIVE",
                "scopes": ["WEEKS", "TASKS", "SUBMISSIONS", "RECORDINGS", "SCORES", "TIME", "REVIEWS"],
                "startedAt": stamp,
            ]
            enrollment = joined
            return (201, joined)
        case Self.expiredCode: return (409, problem("INVITATION_EXPIRED", "This invitation has expired"))
        default: return (404, nil)
        }
    }

    /// The learner leaves the tutor, or the tutor removes a student (AC-26.02.1, AC-22.07.1).
    mutating func endEnrollment(_ id: String) -> (Int, Any?) {
        if enrollment?["enrollmentId"] as? String == id {
            enrollment = nil
            return (204, nil)
        }
        guard let index = students.firstIndex(where: { $0.enrollmentId == id }) else { return (404, nil) }
        students.remove(at: index)
        return (204, nil)
    }

    // MARK: Comment threads

    func listThreads(targetId: String?) -> (Int, Any?) {
        (200, ["items": threads.filter { $0["targetId"] as? String == targetId }])
    }

    mutating func startThread(_ body: [String: Any]) -> (Int, Any?) {
        guard let text = body["body"] as? String, !text.isEmpty else { return (422, nil) }
        let thread: [String: Any] = [
            "threadId": newId("6"),
            "targetType": body["targetType"] ?? "SUBMISSION_VERSION",
            "targetId": body["targetId"] ?? "",
            "studentId": body["studentId"] ?? Self.mariaId,
            "tutorId": Self.tutorId,
            "resolved": false,
            "createdAt": stamp,
            "comments": [newComment(text)],
        ]
        threads.append(thread)
        return (201, thread)
    }

    mutating func reply(_ threadId: String, body: [String: Any]) -> (Int, Any?) {
        guard let index = threads.firstIndex(where: { $0["threadId"] as? String == threadId }),
              let text = body["body"] as? String, !text.isEmpty else { return (404, nil) }
        let comment = newComment(text)
        var comments = threads[index]["comments"] as? [[String: Any]] ?? []
        comments.append(comment)
        threads[index]["comments"] = comments
        return (201, comment)
    }

    mutating func patchThread(_ threadId: String, body: [String: Any]) -> (Int, Any?) {
        guard let index = threads.firstIndex(where: { $0["threadId"] as? String == threadId }) else {
            return (404, nil)
        }
        threads[index]["resolved"] = body["resolved"] as? Bool ?? false
        return (200, threads[index])
    }

    /// Comments of the fixtures are written by the tutor: the threads are opened from the tutor's screens.
    private mutating func newComment(_ text: String) -> [String: Any] {
        [
            "commentId": newId("6"), "authorId": Self.tutorId, "authorRole": "TUTOR",
            "authorName": Self.tutorName, "body": text, "createdAt": stamp,
        ]
    }

    private func problem(_ code: String, _ title: String) -> [String: Any] {
        let slug = code.lowercased().replacingOccurrences(of: "_", with: "-")
        return ["type": "https://toefly.app/problems/\(slug)", "title": title, "status": 409, "code": code]
    }
}

extension FixtureOpenTasks {
    /// Maria's Email, checked and with a thread of her tutor (the tutor workspace of phase 12e).
    mutating func seedWriting() {
        guard let set = ItemSet.all.first(where: { $0.taskType == "WRITE_EMAIL" }) else { return }
        var version = Version(number: 1)
        version.text = "Dear Professor Miller,\n\nI am sorry that I miss the meeting yesterday. "
            + "My bus was late and I could not call you. Could we meet on Thursday at ten? "
            + "I will bring my notes.\n\nBest regards,\nMaria"
        version.status = "EVALUATED"
        version.activeSeconds = 380
        version.submittedAt = "2026-11-17T18:40:00Z"
        version.evaluation = writingEvaluation(version, previous: nil)
        submissions[Self.seededWritingId] = Submission(id: Self.seededWritingId, set: set, versions: [version])
    }
}
