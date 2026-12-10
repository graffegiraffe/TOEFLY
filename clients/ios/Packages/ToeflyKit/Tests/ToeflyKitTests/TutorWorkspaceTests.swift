import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

/// The repositories of the tutor workspace over one fixture backend, through the generated clients.
struct TutorFixture {
    let learning: LearningFixture
    let classroom: LiveClassroomRepository

    init(_ scenario: FixtureScenario = .tutor) {
        learning = LearningFixture(scenario, now: { testNow })
        let clients = APIClients(
            configuration: .local,
            transport: FixtureTransport(backend: learning.backend),
            tokens: StaticTokens(),
        )
        classroom = LiveClassroomRepository(client: clients.classroom)
    }

    var services: TutorServices {
        TutorServices(classroom: classroom, planning: learning.planning, submissions: learning.assessment)
    }
}

let mariaId = UUID(uuidString: FixtureClassroom.mariaId) ?? UUID()
let ivanId = UUID(uuidString: FixtureClassroom.ivanId) ?? UUID()
let draftWeekId = UUID(uuidString: FixtureBackend.draftWeekId) ?? UUID()

@MainActor
@Suite("Tutor workspace: dashboard, student card, week approval, invitations")
struct TutorWorkspaceTests {
    @Test("AC-22.05.1 AC-22.05.2 the dashboard shows seats, the current weeks and the draft with its countdown")
    func ac22051Dashboard() async throws {
        let model = TutorDashboardViewModel(services: TutorFixture().services, now: { testNow })
        await model.load()
        #expect(model.loadState == .loaded)
        #expect(model.title == "Students (2 of 10 seats)")
        #expect(model.attention == "Needs attention: 1 week to approve")
        let maria = try #require(model.rows.first { $0.student.id == mariaId })
        #expect(maria.current?.weekNo == 3)
        let draft = try #require(maria.draft)
        #expect(draft.weekNo == 4)
        #expect(model.countdown(draft, at: testNow) == "Auto-publishes in 31:12:40")
        #expect(model.countdown(draft, at: testNow.addingTimeInterval(3600)) == "Auto-publishes in 30:12:40")
        let ivan = try #require(model.rows.first { $0.student.id == ivanId })
        #expect(ivan.current.map(TutorWeeks.status) == "In progress · 22%")
        #expect(ivan.draft == nil)
    }

    @Test("AC-22.05.1 a student whose weeks cannot be read keeps a row; the others stay on the dashboard")
    func ac22051UnreadableWeeks() async throws {
        let fixture = TutorFixture()
        var services = fixture.services
        services.planning = RefusingWeeks(base: fixture.learning.planning, refused: ivanId)
        let model = TutorDashboardViewModel(services: services, now: { testNow })
        await model.load()
        #expect(model.loadState == .loaded)
        let ivan = try #require(model.rows.first { $0.student.id == ivanId })
        #expect(ivan.current == nil)
        #expect(model.rows.first { $0.student.id == mariaId }?.current?.weekNo == 3)
    }

    @Test("AC-22.05.3 the filter Awaiting approval keeps the students with a draft")
    func ac22053Filter() async {
        let model = TutorDashboardViewModel(services: TutorFixture().services, now: { testNow })
        await model.load()
        #expect(model.visibleRows.count == 2)
        model.filter = .awaiting
        #expect(model.visibleRows.map(\.student.displayName) == ["Maria Petrova"])
        #expect(TutorDashboardViewModel.Filter.allCases.map(\.title) == ["All", "Awaiting approval"])
    }

    @Test("AC-22.05.5 without students the dashboard is empty; a failure shows the error")
    func ac22055EmptyAndFailure() async {
        let empty = TutorDashboardViewModel(services: StaticClassroom.services(students: []))
        await empty.load()
        #expect(empty.isEmpty)
        #expect(empty.attention == nil)
        let failing = TutorDashboardViewModel(services: StaticClassroom.services(failure: .offline))
        await failing.load()
        #expect(failing.loadState == .failed(.offline))
        #expect(!failing.isEmpty)
    }

    @Test("AC-22.06.1 the student card shows the weeks, newest first, with the draft and the Writing work")
    func ac22061StudentCard() async throws {
        let model = TutorStudentViewModel(studentId: mariaId, services: TutorFixture().services, now: { testNow })
        await model.load()
        #expect(model.title == "Maria Petrova")
        #expect(model.since == "Student since Nov 3")
        #expect(model.weeks.map(\.weekNo) == [4, 3, 2, 1])
        let week4 = try #require(model.weeks.first)
        #expect(TutorWeeks.status(week4) == "Draft · awaiting your approval")
        #expect(model.draft(of: week4)?.taskCount == 14)
        #expect(model.submissions.count == 1)
        #expect(model.submissions.first?.taskType == .writeEmail)
        #expect(model.submissions.first?.score == 3.5)
        #expect(TutorStudentViewModel.Tab.allCases.map(\.title) == ["Weeks", "Submissions"])
    }

    @Test("AC-22.07.1 Remove student frees the seat and goes back to the dashboard")
    func ac22071Remove() async {
        let fixture = TutorFixture()
        let model = TutorStudentViewModel(studentId: ivanId, services: fixture.services)
        await model.load()
        var removed = false
        model.onRemoved = { removed = true }
        await model.remove()
        #expect(removed)
        let dashboard = TutorDashboardViewModel(services: fixture.services, now: { testNow })
        await dashboard.load()
        #expect(dashboard.title == "Students (1 of 10 seats)")
    }

    @Test("AC-22.06.5 a student of another tutor is refused")
    func ac22065Foreign() async {
        let model = TutorStudentViewModel(studentId: UUID(), services: TutorFixture().services)
        await model.load()
        guard case let .failed(error) = model.loadState else {
            Issue.record("the card loaded")
            return
        }
        #expect(error == .server(status: 403, title: "Request failed", traceId: "fixture-trace"))
    }

    @Test("AC-23.02.2 the draft shows its reason and countdown and is approved with a note")
    func ac23022Approve() async throws {
        let fixture = TutorFixture()
        let model = TutorWeekViewModel(
            weekId: draftWeekId,
            studentName: "Maria Petrova",
            services: fixture.services,
            calendar: testCalendar,
            now: { testNow },
        )
        await model.load()
        #expect(model.title == "Week 4 draft")
        #expect(model.isDraft)
        #expect(model.week?.rationale?.hasPrefix("More Speaking") == true)
        #expect(model.countdown(at: testNow) == "31:12:40")
        #expect(!model.days.isEmpty)
        #expect(model.days.allSatisfy { day in day.tasks.allSatisfy { $0.dayIndex == day.dayIndex } })
        #expect(model.days.first?.minutes == model.days.first?.tasks.reduce(0) { $0 + $1.estimatedMinutes })
        model.note = String(repeating: "a", count: 1001)
        #expect(model.noteTooLong)
        await model.approve()
        #expect(!model.approved, "a note over 1000 characters is not sent")
        model.note = "Great week — keep the interviews short."
        var told = false
        model.onApproved = { told = true }
        await model.approve()
        #expect(model.approved && told)
        #expect(model.week?.status == .published)
        #expect(model.countdown(at: testNow) == nil)
        #expect(model.title == "Week 4")
        let pending = try await fixture.learning.planning.pendingApprovals()
        #expect(pending.isEmpty)
    }

    @Test("AC-23.01.5 a week that is not a draft is only read")
    func ac23015ReadOnly() async {
        let model = TutorWeekViewModel(
            weekId: weekThree,
            studentName: "Maria Petrova",
            services: TutorFixture().services,
        )
        await model.load()
        #expect(model.title == "Week 3")
        #expect(!model.isDraft)
        await model.approve()
        #expect(!model.approved)
    }

    @Test("AC-22.02.1 AC-22.02.2 AC-22.02.3 an invitation is made, shared and revoked")
    func ac22021Invitations() async throws {
        let model = InvitationsViewModel(classroom: TutorFixture().classroom)
        await model.load()
        #expect(model.workspace?.seatsText == "2 of 10 seats used")
        #expect(model.canInvite)
        #expect(model.seatsNote == nil)
        #expect(model.invitations.map(\.formattedCode) == ["B4WN-7KTZ"])
        await model.invite()
        let created = try #require(model.created)
        #expect(created.formattedCode == "M3NP-8QRS")
        #expect(model.invitations.first?.id == created.id)
        #expect(model.shareText(created).hasPrefix("Join me on TOEFLY with the code M3NP-8QRS: https://"))
        await model.revoke(created)
        #expect(model.invitations.first?.status == .revoked)
        #expect(model.created == nil)
        #expect(InvitationStatus.revoked.label == "Revoked")
    }

    @Test("AC-22.04.1 with every seat taken there is no new invitation")
    func ac22041Full() async {
        let model = InvitationsViewModel(classroom: StaticClassroom(seatsUsed: 10))
        await model.load()
        #expect(!model.canInvite)
        #expect(model.seatsNote?.hasPrefix("All 10 seats are taken") == true)
    }

    @Test("AC-25.01.1 AC-25.01.4 threads on a submission: replies, a new thread, Resolve and Reopen")
    func ac25011Comments() async throws {
        let target = try CommentTarget(
            type: .submissionVersion,
            id: #require(UUID(uuidString: FixtureOpenTasks.seededWritingId)),
            studentId: mariaId,
        )
        let model = CommentThreadsViewModel(target: target, classroom: TutorFixture().classroom, now: { testNow })
        await model.load()
        let thread = try #require(model.threads.first)
        #expect(thread.anchor?.quote == "Dear Professor Miller")
        #expect(thread.comments.map(\.authorRole) == [.tutor, .student])
        #expect(!model.canSend("   "))
        #expect(!model.canSend(String(repeating: "a", count: 2001)))
        model.replies[thread.id] = "Yes — and keep it to one line."
        await model.reply(to: thread.id)
        #expect(model.threads.first?.comments.count == 3)
        #expect(model.replies[thread.id] == nil)
        model.newThread = "The closing is good."
        await model.startThread()
        #expect(model.threads.count == 2)
        #expect(model.newThread.isEmpty)
        await model.toggleResolved(thread.id)
        #expect(model.ordered.last?.id == thread.id, "a resolved thread folds to the end")
        #expect(model.ordered.last?.resolved == true)
        await model.toggleResolved(thread.id)
        #expect(model.threads.first { $0.id == thread.id }?.resolved == false)
    }

    @Test("AC-22.06.2 the tutor reads the Writing review of the student with its threads")
    func ac22062Submission() async throws {
        let fixture = TutorFixture()
        let model = try TutorSubmissionViewModel(
            submissionId: #require(UUID(uuidString: FixtureOpenTasks.seededWritingId)),
            studentId: mariaId,
            assessment: fixture.learning.assessment,
            content: fixture.learning.content,
            classroom: fixture.classroom,
        )
        await model.load()
        guard case let .review(review) = model.stage else {
            Issue.record("no review")
            return
        }
        #expect(review.submission.taskType == .writeEmail)
        #expect(model.comments.threads.count == 1)
        await model.load()
        #expect(model.comments.threads.count == 1, "a second load reads the threads again")
    }
}

@MainActor
@Suite("My tutor: join with a code, leave")
struct MyTutorTests {
    @Test("AC-22.03.1 AC-22.03.2 a code shows the tutor card and the consent, Join connects")
    func ac22031Join() async {
        let model = MyTutorViewModel(classroom: TutorFixture(.withPlan).classroom)
        await model.load()
        #expect(model.stage == .enterCode)
        model.code = "k7f2-9qxa"
        await model.lookUp()
        guard case let .consent(preview) = model.stage else {
            Issue.record("no consent")
            return
        }
        #expect(preview.tutorName == "Anna Kowalska")
        #expect(preview.scopes.contains(.recordings))
        #expect(preview.hiddenFromTutor == [.tutorChat, .payments])
        await model.join()
        guard case let .enrolled(enrollment) = model.stage else {
            Issue.record("not enrolled")
            return
        }
        #expect(enrollment.tutorName == "Anna Kowalska")
        #expect(model.since(enrollment).hasPrefix("Joined on "))
    }

    @Test("AC-22.03.4 a wrong, expired or unknown code is explained")
    func ac22034Refusals() async {
        let model = MyTutorViewModel(classroom: TutorFixture(.withPlan).classroom)
        await model.load()
        model.code = "0000"
        await model.lookUp()
        #expect(model.message == "Enter the 8-character code or the link from your tutor.")
        model.code = FixtureClassroom.expiredCode
        await model.lookUp()
        #expect(model.message == JoinRefusal.expired.message)
        model.code = "ZZZZ2222"
        await model.lookUp()
        #expect(model.message == JoinRefusal.notFound.message)
        #expect(model.stage == .enterCode)
    }

    @Test("AC-22.03.3 joining another tutor asks first, then replaces the current one")
    func ac22033Replace() async {
        let model = MyTutorViewModel(classroom: TutorFixture(.withPlan).classroom)
        await model.load()
        model.code = FixtureClassroom.validCode
        await model.lookUp()
        await model.join()
        model.changeTutor()
        model.code = FixtureClassroom.validCode
        await model.lookUp()
        #expect(model
            .replaceQuestion == "You can have one tutor at a time. Leave Anna Kowalska and join Anna Kowalska?")
        await model.join()
        #expect(model.isConfirmingReplace)
        await model.join(replacingCurrent: true)
        guard case .enrolled = model.stage else {
            Issue.record("not enrolled again")
            return
        }
        model.changeTutor()
        model.cancelJoin()
        guard case .enrolled = model.stage else {
            Issue.record("cancel left the tutor")
            return
        }
    }

    @Test("AC-26.02.1 Leave tutor ends the enrollment and keeps the progress")
    func ac26021Leave() async {
        let model = MyTutorViewModel(classroom: TutorFixture(.withPlan).classroom)
        await model.load()
        model.code = FixtureClassroom.validCode
        await model.lookUp()
        await model.join()
        await model.leave()
        #expect(model.stage == .enterCode)
        #expect(model.message == "You left Anna Kowalska. Your progress is saved.")
        #expect(model.current == nil)
    }
}

@Suite("Tutor text: codes, countdowns, times and refusals")
struct TutorTextTests {
    @Test("AC-22.02.1 codes are typed in any case with or without the dash; links give their token")
    func ac22021Codes() {
        #expect(InviteCode.normalized(" k7f2-9qxa ") == "K7F29QXA")
        #expect(InviteCode.normalized("K7F2 9QXA") == "K7F29QXA")
        #expect(InviteCode.normalized("O0I1ABCD") == nil, "0, O, 1 and I are not in the alphabet")
        #expect(InviteCode.normalized("K7F29QX") == nil)
        let token = String(repeating: "a", count: 40) + "_-Z"
        #expect(InviteCode.normalized("https://app.toefly.app/join/\(token)?utm=x") == token)
        #expect(InviteCode.normalized(token) == token)
        #expect(InviteCode.normalized("https://app.toefly.app/join/short") == nil)
        #expect(InviteCode.formatted("K7F29QXA") == "K7F2-9QXA")
        #expect(InviteCode.formatted("SHORT") == "SHORT")
    }

    @Test("docs/07 §5.23 the countdown passes 24 hours and turns urgent under six")
    func countdown() {
        let deadline = testNow.addingTimeInterval(31 * 3600 + 12 * 60 + 40)
        #expect(Countdown.text(until: deadline, now: testNow) == "31:12:40")
        #expect(Countdown.spoken(until: deadline, now: testNow) == "31 hours 12 minutes")
        #expect(Countdown.text(until: testNow, now: deadline) == "00:00:00")
        #expect(!Countdown.isUrgent(until: deadline, now: testNow))
        #expect(Countdown.isUrgent(until: testNow.addingTimeInterval(5 * 3600), now: testNow))
        #expect(Countdown.spoken(until: testNow.addingTimeInterval(3660), now: testNow) == "1 hour 1 minute")
    }

    @Test("docs/07 §3.22 comment times read as just now, minutes, hours, days, then the date")
    func relativeTimes() {
        #expect(RelativeTime.text(testNow, now: testNow) == "just now")
        #expect(RelativeTime.text(testNow.addingTimeInterval(-300), now: testNow) == "5 min ago")
        #expect(RelativeTime.text(testNow.addingTimeInterval(-7200), now: testNow) == "2 h ago")
        #expect(RelativeTime.text(testNow.addingTimeInterval(-86400), now: testNow) == "1 day ago")
        #expect(RelativeTime.text(testNow.addingTimeInterval(-3 * 86400), now: testNow) == "3 days ago")
        #expect(RelativeTime.text(testNow.addingTimeInterval(-10 * 86400), now: testNow) == "Nov 9")
    }

    @Test("AC-22.03.3 AC-22.03.7 AC-22.04.1 AC-22.02.4 problems of the join become the messages of the web")
    func refusals() {
        #expect(JoinRefusal.of(code: "invitation-expired", status: 409) == .expired)
        #expect(JoinRefusal.of(code: "seat-limit-reached", status: 409) == .noSeats)
        #expect(JoinRefusal.of(code: "tutor-cannot-join", status: 403) == .tutorAccount)
        #expect(JoinRefusal.of(code: "code-attempts-exceeded", status: 429) == .tooManyAttempts)
        #expect(JoinRefusal.of(code: nil, status: 429) == .tooManyAttempts)
        #expect(JoinRefusal.of(code: "already-enrolled", status: 409) == .alreadyEnrolled)
        #expect(JoinRefusal.of(code: "dependency-unavailable", status: 503) == .unavailable)
        #expect(JoinRefusal.of(code: nil, status: 404) == .notFound)
        #expect(JoinRefusal.of(code: "conflict", status: 409) == nil)
        #expect(JoinRefusal.tutorAccount.message == "Tutor accounts can't join as students.")
        #expect(DataScope.allCases.count == 7)
        #expect(DataScope.recordings.label == "Voice recordings")
        #expect(HiddenFromTutor.tutorChat.label == "Your chat with Toefly Tutor")
        #expect(AuthorRole.tutor.label == "Tutor")
    }
}

@MainActor
@Suite("A tutor signs in")
struct TutorAppTests {
    private func app(tutor: TutorServices?) -> AppModel {
        let fixture = TutorFixture()
        return AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.learning.profiles,
            planning: fixture.learning.planning,
            practice: fixtureRepositories(.tutor).practice,
            learning: fixture.learning.services(),
            tutor: tutor,
            now: { testNow },
        )
    }

    @Test("docs/07 §4.3 a tutor account opens the workspace instead of the student's tabs and onboarding")
    func tutorOpensTheWorkspace() async throws {
        let app = app(tutor: TutorFixture().services)
        await app.start()
        #expect(app.phase == .tutor)
        let dashboard = try #require(app.tutorDashboard)
        await dashboard.load()
        #expect(dashboard.rows.count == 2)
        #expect(app.tutorStudentModel(mariaId) != nil)
        #expect(app.tutorWeekModel(weekId: draftWeekId, studentName: "Maria") != nil)
        #expect(app.invitationsModel() != nil)
        #expect(app.tutorSubmissionModel(submissionId: UUID(), studentId: mariaId) != nil)
        app.tutorPath = [.student(mariaId)]
        await app.signOut()
        #expect(app.tutorDashboard == nil && app.tutorPath.isEmpty)
    }

    @Test("AC-22.07.1 removing a student returns to the dashboard")
    func removingReturns() async throws {
        let app = app(tutor: TutorFixture().services)
        await app.start()
        app.tutorPath = [.student(ivanId)]
        let card = try #require(app.tutorStudentModel(ivanId))
        await card.load()
        card.onRemoved?()
        #expect(app.tutorPath.isEmpty)
    }

    @Test("Without the tutor services a tutor sees the tabs, not the onboarding")
    func withoutServices() async {
        let app = app(tutor: nil)
        await app.start()
        #expect(app.phase == .main)
        #expect(app.tutorStudentModel(mariaId) == nil)
        #expect(app.invitationsModel() == nil)
    }
}

/// classroom-service and planning answering from memory: a roster, seats or one failure.
struct StaticClassroom: ClassroomRepository, TutorPlanningRepository, TutorSubmissionsRepository {
    var students: [TutorStudent] = []
    var seatsUsed = 0
    var failure: APIError?

    static func services(students: [TutorStudent] = [], failure: APIError? = nil) -> TutorServices {
        let repository = StaticClassroom(students: students, failure: failure)
        return TutorServices(classroom: repository, planning: repository, submissions: repository)
    }

    private func check() throws(APIError) {
        if let failure {
            throw failure
        }
    }

    func workspace() async throws(APIError) -> TutorWorkspace {
        try check()
        return TutorWorkspace(displayName: "Anna", state: .active, seatLimit: 10, seatsUsed: seatsUsed)
    }

    func students() async throws(APIError) -> StudentRoster {
        try check()
        return StudentRoster(students: students, seatLimit: 10, seatsUsed: students.count)
    }

    func student(id _: UUID) async throws(APIError) -> TutorStudent {
        throw .server(status: 403, title: nil, traceId: nil)
    }

    func invitations() async throws(APIError) -> [Invitation] {
        try check()
        return []
    }

    func createInvitation() async throws(APIError) -> Invitation {
        throw .server(status: 409, title: nil, traceId: nil)
    }

    func revokeInvitation(id _: UUID) async throws(APIError) {}

    func enrollments() async throws(APIError) -> [Enrollment] {
        []
    }

    func previewInvitation(code _: String) async throws(APIError) -> InvitationPreview {
        throw .offline
    }

    func acceptInvitation(code _: String, replaceCurrentTutor _: Bool) async throws(APIError) -> JoinOutcome {
        .refused(.unavailable)
    }

    func endEnrollment(id _: UUID) async throws(APIError) {}

    func threads(on _: CommentTarget) async throws(APIError) -> [CommentThread] {
        []
    }

    func startThread(on _: CommentTarget, body _: String) async throws(APIError) -> CommentThread {
        throw .offline
    }

    func reply(threadId _: UUID, body _: String) async throws(APIError) -> ToeflyCore.Comment {
        throw .offline
    }

    func setResolved(threadId _: UUID, resolved _: Bool) async throws(APIError) -> CommentThread {
        throw .offline
    }

    func studentWeeks(studentId _: UUID) async throws(APIError) -> [WeekSummary] {
        []
    }

    func pendingApprovals() async throws(APIError) -> [PendingApproval] {
        try check()
        return []
    }

    func week(id _: UUID) async throws(APIError) -> Week {
        throw .offline
    }

    func approve(weekId _: UUID, note _: String?) async throws(APIError) -> Week {
        throw .offline
    }

    func submissions(studentId _: UUID) async throws(APIError) -> [StudentSubmission] {
        []
    }
}

@MainActor
@Suite("The learner's comment threads")
struct StudentCommentsTests {
    @Test("AC-25.01.1 AC-25.01.5 a learner reads the threads of the work and starts one only with a tutor")
    func ac25011Student() async throws {
        let fixture = TutorFixture(.withPlan)
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.learning.profiles,
            planning: fixture.learning.planning,
            practice: fixtureRepositories(.withPlan).practice,
            learning: fixture.learning.services(),
            tutor: fixture.services,
        )
        let writing = try #require(UUID(uuidString: FixtureOpenTasks.seededWritingId))
        let alone = try #require(await app.studentCommentsModel(writing))
        #expect(!alone.canStart)
        #expect(alone.isVisible, "the threads of a former tutor stay readable")
        alone.newThread = "A question"
        await alone.startThread()
        #expect(alone.threads.count == 1, "no new thread without a tutor")
        let joined = MyTutorViewModel(classroom: fixture.classroom)
        await joined.load()
        joined.code = FixtureClassroom.validCode
        await joined.lookUp()
        await joined.join()
        let withTutor = try #require(await app.studentCommentsModel(writing))
        #expect(withTutor.canStart && withTutor.isVisible)
        let empty = try #require(await app.studentCommentsModel(UUID()))
        #expect(empty.threads.isEmpty && empty.isVisible)
    }
}

/// planning-service refuses the weeks of one student: no plan yet, or the plan is hidden from the tutor.
struct RefusingWeeks: TutorPlanningRepository {
    let base: any TutorPlanningRepository
    let refused: UUID

    func studentWeeks(studentId: UUID) async throws(APIError) -> [WeekSummary] {
        if studentId == refused {
            throw .server(status: 403, title: "Hidden from the tutor", traceId: nil)
        }
        return try await base.studentWeeks(studentId: studentId)
    }

    func pendingApprovals() async throws(APIError) -> [PendingApproval] {
        try await base.pendingApprovals()
    }

    func week(id: UUID) async throws(APIError) -> Week {
        try await base.week(id: id)
    }

    func approve(weekId: UUID, note: String?) async throws(APIError) -> Week {
        try await base.approve(weekId: weekId, note: note)
    }
}
