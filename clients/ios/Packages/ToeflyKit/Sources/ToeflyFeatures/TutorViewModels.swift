import Foundation
import Observation
import ToeflyCore

/// What the tutor workspace needs (phase 12e): classroom-service, the tutor's planning operations and the Writing
/// work of the students.
public struct TutorServices: Sendable {
    public var classroom: any ClassroomRepository
    public var planning: any TutorPlanningRepository
    public var submissions: any TutorSubmissionsRepository

    public init(
        classroom: any ClassroomRepository,
        planning: any TutorPlanningRepository,
        submissions: any TutorSubmissionsRepository,
    ) {
        self.classroom = classroom
        self.planning = planning
        self.submissions = submissions
    }
}

/// A screen of the tutor's stack (docs/07-ux-ui.md §4.3, phase 12e).
public enum TutorRoute: Hashable, Sendable {
    case student(UUID)
    case week(weekId: UUID, studentId: UUID, studentName: String)
    case submission(submissionId: UUID, studentId: UUID)
    case invitations
}

public enum TutorLoadState: Equatable, Sendable {
    case loading, loaded
    case failed(APIError)
}

/// The week a tutor talks about: the running one, else the last published, else the last completed, else the first.
public enum TutorWeeks {
    public static func current(_ weeks: [WeekSummary]) -> WeekSummary? {
        let sorted = weeks.sorted { $0.weekNo < $1.weekNo }
        return sorted.first { $0.status == .inProgress }
            ?? sorted.last { $0.status == .published }
            ?? sorted.last { $0.status == .completed }
            ?? sorted.first
    }

    /// "Draft · awaiting your approval", "In progress · 64%", "Completed".
    public static func status(_ week: WeekSummary) -> String {
        switch week.status {
        case .awaitingTutorApproval: "Draft · awaiting your approval"
        case .draft: "Draft"
        case .published: "Published"
        case .inProgress: "In progress · \(Int((week.progressPercent ?? 0).rounded()))%"
        case .completed: "Completed"
        }
    }
}

/// Students dashboard (docs/07-ux-ui.md §5.21, US-22.05): seats, the drafts to approve with their countdown, the
/// current week of every student and the filters All / Awaiting approval.
@MainActor
@Observable
public final class TutorDashboardViewModel {
    public enum Filter: String, CaseIterable, Sendable {
        case all, awaiting

        public var title: String {
            self == .all ? "All" : "Awaiting approval"
        }
    }

    public struct Row: Identifiable, Equatable, Sendable {
        public var id: UUID {
            student.id
        }

        public var student: TutorStudent
        public var current: WeekSummary?
        /// The draft with the earliest deadline (AC-22.05.2 "Draft awaiting approval").
        public var draft: PendingApproval?
    }

    public var filter: Filter = .all
    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var rows: [Row] = []
    public private(set) var seatLimit = 0
    public private(set) var seatsUsed = 0

    private let services: TutorServices
    public let now: @Sendable () -> Date

    public init(services: TutorServices, now: @escaping @Sendable () -> Date = Date.init) {
        self.services = services
        self.now = now
    }

    /// "Students (2 of 10 seats)".
    public var title: String {
        "Students (\(seatsUsed) of \(seatLimit) seats)"
    }

    /// "Needs attention: 1 week to approve" (docs/07-ux-ui.md §5.21); nil when nothing waits.
    public var attention: String? {
        let drafts = rows.filter { $0.draft != nil }.count
        guard drafts > 0 else { return nil }
        return "Needs attention: \(drafts) week\(drafts == 1 ? "" : "s") to approve"
    }

    public var visibleRows: [Row] {
        filter == .awaiting ? rows.filter { $0.draft != nil } : rows
    }

    /// AC-22.05.5: no students yet.
    public var isEmpty: Bool {
        loadState == .loaded && rows.isEmpty
    }

    public func load() async {
        if loadState != .loaded {
            loadState = .loading
        }
        do {
            let roster = try await services.classroom.students()
            let pending = try await services.planning.pendingApprovals()
            var weeks: [UUID: [WeekSummary]] = [:]
            // A student whose weeks cannot be read (no plan yet, or hidden from the tutor) still has a row.
            for student in roster.students {
                weeks[student.id] = await (try? services.planning.studentWeeks(studentId: student.id)) ?? []
            }
            rows = roster.students.map { student in
                Row(
                    student: student,
                    current: TutorWeeks.current(weeks[student.id] ?? []),
                    draft: pending.filter { $0.studentId == student.id }
                        .min { $0.approvalDeadline < $1.approvalDeadline },
                )
            }
            seatLimit = roster.seatLimit
            seatsUsed = roster.seatsUsed
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    public func countdown(_ draft: PendingApproval, at date: Date) -> String {
        "Auto-publishes in \(Countdown.text(until: draft.approvalDeadline, now: date))"
    }
}

/// Student card (docs/07-ux-ui.md §5.22, US-22.06): who the student is, their weeks with the drafts and their
/// Writing work; "Remove student" (AC-22.07.1).
@MainActor
@Observable
public final class TutorStudentViewModel {
    public enum Tab: String, CaseIterable, Sendable {
        case weeks, submissions

        public var title: String {
            self == .weeks ? "Weeks" : "Submissions"
        }
    }

    public let studentId: UUID
    public var tab: Tab = .weeks
    public var isConfirmingRemove = false
    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var student: TutorStudent?
    public private(set) var weeks: [WeekSummary] = []
    public private(set) var drafts: [PendingApproval] = []
    public private(set) var submissions: [StudentSubmission] = []
    public private(set) var removing = false
    public private(set) var error: APIError?
    /// The student is gone: the stack goes back to the dashboard.
    public var onRemoved: (() -> Void)?

    private let services: TutorServices
    public let now: @Sendable () -> Date

    public init(studentId: UUID, services: TutorServices, now: @escaping @Sendable () -> Date = Date.init) {
        self.studentId = studentId
        self.services = services
        self.now = now
    }

    public var title: String {
        student?.displayName ?? "Student"
    }

    /// "Student since Nov 3".
    public var since: String? {
        guard let student else { return nil }
        return "Student since \(student.enrolledAt.formatted(.dateTime.month(.abbreviated).day().locale(.enUS)))"
    }

    public func draft(of week: WeekSummary) -> PendingApproval? {
        drafts.first { $0.weekId == week.id }
    }

    public func load() async {
        if loadState != .loaded {
            loadState = .loading
        }
        do {
            student = try await services.classroom.student(id: studentId)
            weeks = try await services.planning.studentWeeks(studentId: studentId).sorted { $0.weekNo > $1.weekNo }
            drafts = try await services.planning.pendingApprovals().filter { $0.studentId == studentId }
            submissions = try await services.submissions.submissions(studentId: studentId)
                .filter(\.taskType.isWriting)
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    /// "Remove student" after the confirmation: the seat is free, the student keeps their data (AC-22.07.1).
    public func remove() async {
        guard let student, !removing else { return }
        removing = true
        defer { removing = false }
        do {
            try await services.classroom.endEnrollment(id: student.enrollmentId)
            onRemoved?()
        } catch {
            self.error = error
        }
    }
}

/// A week of a student for the tutor (docs/07-ux-ui.md §5.23 on iOS): the tasks by day, and for a draft the reason,
/// the countdown and "Approve week" with an optional note (AC-23.02.2). The week is not edited on iOS.
@MainActor
@Observable
public final class TutorWeekViewModel {
    public struct Day: Identifiable, Equatable, Sendable {
        public var id: Int {
            dayIndex
        }

        public var dayIndex: Int
        public var title: String
        public var minutes: Int
        public var tasks: [WeekTask]
    }

    public let weekId: UUID
    public let studentName: String
    public var note = ""
    public var isConfirmingApproval = false
    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var week: Week?
    public private(set) var deadline: Date?
    public private(set) var approving = false
    public private(set) var approved = false
    public private(set) var error: APIError?
    public var onApproved: (() -> Void)?

    private let services: TutorServices
    private let calendar: Calendar
    public let now: @Sendable () -> Date

    public init(
        weekId: UUID,
        studentName: String,
        services: TutorServices,
        calendar: Calendar = .current,
        now: @escaping @Sendable () -> Date = Date.init,
    ) {
        self.weekId = weekId
        self.studentName = studentName
        self.services = services
        self.calendar = calendar
        self.now = now
    }

    /// "Maria P. · Week 4 draft" (docs/07-ux-ui.md §5.23).
    public var title: String {
        guard let week else { return studentName }
        return "Week \(week.weekNo)" + (isDraft ? " draft" : "")
    }

    public var isDraft: Bool {
        week?.status == .awaitingTutorApproval
    }

    public var noteTooLong: Bool {
        note.count > 1000
    }

    public var days: [Day] {
        guard let week else { return [] }
        return (1 ... max(week.dayCount, 1)).compactMap { index in
            let tasks = week.tasks.filter { $0.dayIndex == index }.sorted { $0.ordinal < $1.ordinal }
            guard !tasks.isEmpty else { return nil }
            let date = week.date(ofDay: index, calendar: calendar)
            let title = "\(DateText.weekday(date, wide: true, timeZone: calendar.timeZone)) · day \(index)"
            return Day(
                dayIndex: index,
                title: title,
                minutes: tasks.reduce(0) { $0 + $1.estimatedMinutes },
                tasks: tasks,
            )
        }
    }

    public func countdown(at date: Date) -> String? {
        guard isDraft, let deadline else { return nil }
        return Countdown.text(until: deadline, now: date)
    }

    public func load() async {
        if loadState != .loaded {
            loadState = .loading
        }
        do {
            let week = try await services.planning.week(id: weekId)
            self.week = week
            if week.status == .awaitingTutorApproval {
                deadline = try await services.planning.pendingApprovals().first { $0.weekId == weekId }?
                    .approvalDeadline
            }
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    public func approve() async {
        guard isDraft, !approving, !noteTooLong else { return }
        approving = true
        error = nil
        defer { approving = false }
        do {
            week = try await services.planning.approve(weekId: weekId, note: note)
            approved = true
            deadline = nil
            onApproved?()
        } catch {
            self.error = error
        }
    }
}

extension Locale {
    static let enUS = Locale(identifier: "en_US")
}
