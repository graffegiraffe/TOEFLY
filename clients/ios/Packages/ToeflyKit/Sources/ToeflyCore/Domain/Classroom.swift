import Foundation

/// A category of the learner's data the tutor sees (AC-22.03.1, classroom `DataScope`).
public enum DataScope: String, Sendable, Equatable, CaseIterable {
    case weeks = "WEEKS", tasks = "TASKS", submissions = "SUBMISSIONS", recordings = "RECORDINGS"
    case scores = "SCORES", time = "TIME", reviews = "REVIEWS"

    public var label: String {
        switch self {
        case .weeks: "Your weeks and plan"
        case .tasks: "Tasks and answers"
        case .submissions: "Writing and Speaking work"
        case .recordings: "Voice recordings"
        case .scores: "Scores and forecasts"
        case .time: "Study time"
        case .reviews: "Weekly reviews"
        }
    }
}

/// What the tutor never sees (AC-22.03.1, AC-26.01.2).
public enum HiddenFromTutor: String, Sendable, Equatable {
    case tutorChat = "TUTOR_CHAT", payments = "PAYMENTS"

    public var label: String {
        switch self {
        case .tutorChat: "Your chat with Toefly Tutor"
        case .payments: "Your payment details"
        }
    }
}

public enum WorkspaceState: String, Sendable, Equatable {
    case none = "NONE", active = "ACTIVE", suspended = "SUSPENDED"
}

/// The tutor's workspace: name for students and seats (classroom `TutorProfile`).
public struct TutorWorkspace: Sendable, Equatable {
    public var displayName: String
    public var state: WorkspaceState
    public var seatLimit: Int
    public var seatsUsed: Int

    public init(displayName: String, state: WorkspaceState, seatLimit: Int, seatsUsed: Int) {
        self.displayName = displayName
        self.state = state
        self.seatLimit = seatLimit
        self.seatsUsed = seatsUsed
    }

    /// "8 of 10 seats used" (docs/07-ux-ui.md §5.26).
    public var seatsText: String {
        "\(seatsUsed) of \(seatLimit) seats used"
    }
}

public enum InvitationStatus: String, Sendable, Equatable {
    case pending = "PENDING", accepted = "ACCEPTED", expired = "EXPIRED", revoked = "REVOKED"

    public var label: String {
        rawValue.prefix(1) + rawValue.dropFirst().lowercased()
    }
}

/// An invitation of the tutor: an 8-character code and a link (AC-22.02.1).
public struct Invitation: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var code: String
    public var url: URL?
    public var status: InvitationStatus
    public var maxUses: Int
    public var usesCount: Int
    public var expiresAt: Date
    public var createdAt: Date

    public init(
        id: UUID,
        code: String,
        url: URL?,
        status: InvitationStatus,
        maxUses: Int,
        usesCount: Int,
        expiresAt: Date,
        createdAt: Date,
    ) {
        self.id = id
        self.code = code
        self.url = url
        self.status = status
        self.maxUses = maxUses
        self.usesCount = usesCount
        self.expiresAt = expiresAt
        self.createdAt = createdAt
    }

    /// "K7F29QXA" → "K7F2-9QXA" (docs/07-ux-ui.md §5.26).
    public var formattedCode: String {
        InviteCode.formatted(code)
    }
}

/// The codes students type and the links they paste (AC-22.02.1).
public enum InviteCode {
    /// Letters and digits without the ambiguous 0, O, 1 and I.
    private static let alphabet = Set("ABCDEFGHJKLMNPQRSTUVWXYZ23456789")

    public static func formatted(_ code: String) -> String {
        code.count == 8 ? "\(code.prefix(4))-\(code.suffix(4))" : code
    }

    /// What the learner typed, as the API expects it: a code without spaces or the dash, or the token of a
    /// `/join/<token>` link; nil for anything else.
    public static func normalized(_ input: String) -> String? {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        if let range = trimmed.range(of: "/join/") {
            let token = trimmed[range.upperBound...].prefix { $0 != "/" && $0 != "?" && $0 != "#" }
            return isToken(String(token)) ? String(token) : nil
        }
        if isToken(trimmed) {
            return trimmed
        }
        let code = trimmed.uppercased().filter { $0 != "-" && !$0.isWhitespace }
        return code.count == 8 && code.allSatisfy(alphabet.contains) ? code : nil
    }

    /// 32 random bytes in URL-safe Base64 without padding.
    private static func isToken(_ text: String) -> Bool {
        text.count == 43 && text.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") }
    }
}

/// The tutor card and the consent before "Join" (AC-22.03.1).
public struct InvitationPreview: Sendable, Equatable {
    public var tutorName: String
    public var tutorBio: String?
    public var valid: Bool
    public var scopes: [DataScope]
    public var hiddenFromTutor: [HiddenFromTutor]

    public init(
        tutorName: String,
        tutorBio: String?,
        valid: Bool,
        scopes: [DataScope],
        hiddenFromTutor: [HiddenFromTutor],
    ) {
        self.tutorName = tutorName
        self.tutorBio = tutorBio
        self.valid = valid
        self.scopes = scopes
        self.hiddenFromTutor = hiddenFromTutor
    }
}

public enum EnrollmentStatus: String, Sendable, Equatable {
    case active = "ACTIVE", ended = "ENDED"
}

/// The learner's link to a tutor (US-26.01).
public struct Enrollment: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var tutorId: UUID
    public var tutorName: String
    public var status: EnrollmentStatus
    public var scopes: [DataScope]
    public var startedAt: Date

    public init(
        id: UUID,
        tutorId: UUID,
        tutorName: String,
        status: EnrollmentStatus,
        scopes: [DataScope],
        startedAt: Date,
    ) {
        self.id = id
        self.tutorId = tutorId
        self.tutorName = tutorName
        self.status = status
        self.scopes = scopes
        self.startedAt = startedAt
    }
}

/// Why "Join" did not connect the learner (AC-22.02.4, AC-22.03.3–22.03.7, AC-22.04.1).
public enum JoinRefusal: Sendable, Equatable {
    case expired, noSeats, tutorAccount, tooManyAttempts, unavailable, notFound
    /// The learner has another tutor; joining again with `replaceCurrentTutor` leaves them (AC-22.03.3).
    case alreadyEnrolled

    public var message: String {
        switch self {
        case .expired: "This invitation is no longer valid. Ask your tutor for a new one."
        case .noSeats: "Your tutor has no free seats right now. We've let them know."
        case .tutorAccount: "Tutor accounts can't join as students."
        case .tooManyAttempts: "Too many wrong codes. Try again in 15 minutes."
        case .unavailable: "We can't connect you right now. Try again in a few minutes."
        case .notFound: "We couldn't find this invitation. Check the code and try again."
        case .alreadyEnrolled: "You can have one tutor at a time."
        }
    }

    /// The refusal behind a problem slug of classroom-service; nil for other failures.
    public static func of(code: String?, status: Int) -> JoinRefusal? {
        switch code {
        case "invitation-expired": .expired
        case "seat-limit-reached": .noSeats
        case "tutor-cannot-join": .tutorAccount
        case "code-attempts-exceeded": .tooManyAttempts
        case "already-enrolled": .alreadyEnrolled
        case "dependency-unavailable": .unavailable
        default: status == 404 ? .notFound : (status == 429 ? .tooManyAttempts : nil)
        }
    }
}

public enum JoinOutcome: Sendable, Equatable {
    case joined(Enrollment)
    case refused(JoinRefusal)
}

/// A student of the tutor (classroom `StudentSummary` and `StudentDetail`).
public struct TutorStudent: Sendable, Equatable, Identifiable, Hashable {
    public var id: UUID
    public var enrollmentId: UUID
    public var displayName: String
    public var email: String?
    public var enrolledAt: Date
    public var scopes: [DataScope]

    public init(
        id: UUID,
        enrollmentId: UUID,
        displayName: String,
        email: String?,
        enrolledAt: Date,
        scopes: [DataScope] = [],
    ) {
        self.id = id
        self.enrollmentId = enrollmentId
        self.displayName = displayName
        self.email = email
        self.enrolledAt = enrolledAt
        self.scopes = scopes
    }

    public var initials: String {
        let letters = displayName.split(separator: " ").prefix(2).compactMap(\.first)
        return letters.map { String($0).uppercased() }.joined()
    }
}

public struct StudentRoster: Sendable, Equatable {
    public var students: [TutorStudent]
    public var seatLimit: Int
    public var seatsUsed: Int

    public init(students: [TutorStudent], seatLimit: Int, seatsUsed: Int) {
        self.students = students
        self.seatLimit = seatLimit
        self.seatsUsed = seatsUsed
    }
}

/// A draft week waiting for the tutor (planning `PendingApproval`, AC-23.02.1).
public struct PendingApproval: Sendable, Equatable, Identifiable, Hashable {
    public var id: UUID {
        weekId
    }

    public var weekId: UUID
    public var weekNo: Int
    public var studentId: UUID
    public var studentName: String?
    public var approvalDeadline: Date
    public var taskCount: Int
    public var rationale: String?

    public init(
        weekId: UUID,
        weekNo: Int,
        studentId: UUID,
        studentName: String?,
        approvalDeadline: Date,
        taskCount: Int,
        rationale: String?,
    ) {
        self.weekId = weekId
        self.weekNo = weekNo
        self.studentId = studentId
        self.studentName = studentName
        self.approvalDeadline = approvalDeadline
        self.taskCount = taskCount
        self.rationale = rationale
    }
}

/// The 48-hour countdown to auto-publishing (docs/07-ux-ui.md §5.23).
public enum Countdown {
    /// Hours may pass 24: "31:12:40".
    public static func text(until deadline: Date, now: Date) -> String {
        let total = max(0, Int(deadline.timeIntervalSince(now)))
        return String(format: "%02d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60)
    }

    /// "31 hours 12 minutes" for VoiceOver.
    public static func spoken(until deadline: Date, now: Date) -> String {
        let total = max(0, Int(deadline.timeIntervalSince(now)))
        let hours = total / 3600
        let minutes = (total % 3600) / 60
        return "\(hours) hour\(hours == 1 ? "" : "s") \(minutes) minute\(minutes == 1 ? "" : "s")"
    }

    /// The timer turns to warning under 6 hours.
    public static func isUrgent(until deadline: Date, now: Date) -> Bool {
        deadline.timeIntervalSince(now) < 6 * 3600
    }
}

public enum CommentTargetType: String, Sendable, Equatable {
    case submissionVersion = "SUBMISSION_VERSION", week = "WEEK", weekTask = "WEEK_TASK", attempt = "ATTEMPT"
    case weeklyReview = "WEEKLY_REVIEW"
}

public enum AuthorRole: String, Sendable, Equatable {
    case student = "STUDENT", tutor = "TUTOR"

    public var label: String {
        self == .tutor ? "Tutor" : "Student"
    }
}

/// The passage of a Writing version a thread is about (AC-25.01.1).
public struct CommentAnchor: Sendable, Equatable {
    public var start: Int
    public var end: Int
    public var quote: String?

    public init(start: Int, end: Int, quote: String?) {
        self.start = start
        self.end = end
        self.quote = quote
    }
}

public struct Comment: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var authorId: UUID
    public var authorRole: AuthorRole
    public var authorName: String
    /// Plain text: never rendered as markup (T-F5-03).
    public var body: String
    public var createdAt: Date

    public init(id: UUID, authorId: UUID, authorRole: AuthorRole, authorName: String, body: String, createdAt: Date) {
        self.id = id
        self.authorId = authorId
        self.authorRole = authorRole
        self.authorName = authorName
        self.body = body
        self.createdAt = createdAt
    }
}

/// A comment thread on a submission, a week or a review (US-25.01, docs/07-ux-ui.md §3.22).
public struct CommentThread: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var targetType: CommentTargetType
    public var targetId: UUID
    public var studentId: UUID
    public var anchor: CommentAnchor?
    public var resolved: Bool
    public var createdAt: Date
    public var comments: [Comment]

    public init(
        id: UUID,
        targetType: CommentTargetType,
        targetId: UUID,
        studentId: UUID,
        anchor: CommentAnchor?,
        resolved: Bool,
        createdAt: Date,
        comments: [Comment],
    ) {
        self.id = id
        self.targetType = targetType
        self.targetId = targetId
        self.studentId = studentId
        self.anchor = anchor
        self.resolved = resolved
        self.createdAt = createdAt
        self.comments = comments
    }
}

/// Where a comment thread hangs (US-25.01).
public struct CommentTarget: Sendable, Equatable, Hashable {
    public var type: CommentTargetType
    public var id: UUID
    /// The learner; the tutor names them, the learner's own threads leave it out.
    public var studentId: UUID?

    public init(type: CommentTargetType, id: UUID, studentId: UUID?) {
        self.type = type
        self.id = id
        self.studentId = studentId
    }
}

/// Relative times of comments and notifications: "just now", "5 min ago", "2 h ago", "3 days ago", "Nov 18".
public enum RelativeTime {
    public static func text(_ date: Date, now: Date) -> String {
        let seconds = max(0, Int(now.timeIntervalSince(date)))
        switch seconds {
        case ..<60: return "just now"
        case ..<3600: return "\(seconds / 60) min ago"
        case ..<86400: return "\(seconds / 3600) h ago"
        case ..<(7 * 86400):
            let days = seconds / 86400
            return "\(days) day\(days == 1 ? "" : "s") ago"
        default:
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "en_US")
            formatter.setLocalizedDateFormatFromTemplate("MMM d")
            return formatter.string(from: date)
        }
    }
}
