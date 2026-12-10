import Foundation
import Observation
import ToeflyCore

/// Sign-in, restore and sign-out of the session; `SessionManager` in the app.
public protocol SessionControlling: Sendable {
    func signIn(with method: SignInMethod) async throws(AuthError)
    /// A fresh sign-in for account deletion (AC-31.04.1).
    func reauthenticate() async throws(AuthError)
    func restore() async -> Bool
    func signOut() async
    func onSessionExpired(_ handler: @escaping @Sendable () async -> Void) async
}

extension SessionManager: SessionControlling {}

/// The five tabs of the student (AC-05.03.2) with their SF Symbols (docs/07-ux-ui.md §2.9, §4.3).
public enum AppTab: String, CaseIterable, Sendable, Hashable {
    case home, today, weeks, library, progress

    public var title: String {
        switch self {
        case .home: "Home"
        case .today: "Today"
        case .weeks: "Weeks"
        case .library: "Library"
        case .progress: "Progress"
        }
    }

    public var symbol: String {
        switch self {
        case .home: "house"
        case .today: "sun.max"
        case .weeks: "calendar"
        case .library: "books.vertical"
        case .progress: "chart.bar"
        }
    }
}

/// A screen pushed on the stack of the Today or Weeks tab (docs/07-ux-ui.md §4.3).
public enum AppRoute: Hashable, Sendable {
    case week(UUID)
    case section(weekId: UUID, section: WeekSection)
    case task(WeekTask)
    case review(attemptId: UUID)
    /// The week report of Toefly Tutor (docs/07-ux-ui.md §5.11).
    case weeklyReview(weekId: UUID, weekNo: Int)
    /// Library → Mock exams: the unfinished session, the start and the results (phase 12d).
    case mockExams
    /// The diagnostic or mock exam intro; the runner then covers the tabs.
    case examIntro(kind: ExamKind, weekTaskId: UUID?)
    case examResult(sessionId: UUID)
    /// Library → Vocabulary: the dictionary, its words, the Collins units and the review (phase 12d).
    case vocabulary
    case word(UUID)
    case wordSet(UUID)
    case vocabularyReview(weekTaskId: UUID?)
    /// The review of a Writing submission and its comments, from a notification (phase 12e).
    case submission(UUID)
}

public enum AppPhase: Equatable, Sendable {
    case launching
    case signedOut
    case onboarding
    case main
    /// A tutor account: the workspace instead of the student's tabs (docs/07-ux-ui.md §4.3, phase 12e).
    case tutor
}

/// Root state of the app: which flow is on screen and the models of its screens.
@MainActor
@Observable
public final class AppModel {
    public private(set) var phase: AppPhase = .launching
    public private(set) var profile: UserProfile?
    public private(set) var onboarding: OnboardingViewModel?
    public private(set) var home: HomeViewModel?
    public private(set) var today: TodayViewModel?
    public private(set) var weeks: WeeksViewModel?
    public var homePath: [AppRoute] = []
    /// The tutor workspace (phase 12e): the dashboard and the screens pushed from it.
    public private(set) var tutorDashboard: TutorDashboardViewModel?
    public var tutorPath: [TutorRoute] = []
    public var todayPath: [AppRoute] = []
    public var weeksPath: [AppRoute] = []
    public var libraryPath: [AppRoute] = []
    /// The diagnostic or mock exam runner over the tabs (`fullScreenCover`, docs/07-ux-ui.md §4.3).
    public var examRunner: ExamRunnerViewModel?
    /// The tab the exam was started from: its result opens there.
    private var examTab: AppTab = .library
    /// The context chip the tutor chat opens with: the screen on top of the stack (AC-17.01.2).
    public var screenContext: ChatContext?
    public let signIn: SignInViewModel
    public let configuration: AppConfiguration

    public var selectedTab: AppTab = .home
    public var isTutorPresented = false
    public var isProfilePresented = false
    /// The task player covers the tab bar and the tutor button (it has its own "Ask Toefly Tutor").
    public var isPlayerOpen = false
    /// Neutral notice on the welcome screen after the session could not be renewed (AC-01.05.5).
    public private(set) var notice: String?
    /// Tab to reopen after the person signs in again (AC-01.05.5).
    private var tabToRestore: AppTab?

    let session: any SessionControlling
    private let profiles: any ProfileRepository
    let planning: any PlanningRepository
    private let practice: any PracticeRepository
    private let pendingAnswers: any PendingAnswerStore
    private var weekModels: [UUID: WeekViewModel] = [:]
    private var reviews: [UUID: AttemptReview] = [:]
    let notificationPermission: any NotificationPermissionRequesting
    let now: @Sendable () -> Date
    /// Writing, Speaking, the tutor chat and weekly reviews (phase 12c); without them those tasks open later.
    public let learning: LearningServices?
    /// The tutor workspace (phase 12e); without it a tutor sees the student's tabs.
    public let tutor: TutorServices?
    /// Plans, the App Store and billing (phase 12e).
    public let billing: BillingServices?
    /// The paywall of a missing right (docs/07-ux-ui.md §3.21).
    public var paywall: PaywallRequest?
    var pendingPaywall: PaywallRequest?
    /// Settings: profile, goal, consents, export, deletion and sessions (phase 12e).
    public let account: (any AccountRepository)?
    /// Small values kept on the device: the theme, the last export.
    public let values: any ValueStore
    /// Settings → Appearance; `-appearance` of the UI tests wins over it.
    public var appearance: AppearanceChoice
    /// The feed, push and local reminders (phase 12e).
    public let notificationServices: NotificationServices?
    /// The number on the bell (AC-19.08.1).
    public internal(set) var unreadCount = 0
    public var isNotificationsPresented = false
    /// A link that came before the screens were ready (a push that launched the app).
    var pendingLink: DeepLink?
    /// A sheet a link asked for while another sheet was on screen: it opens once that one is gone (one at a time).
    var pendingSheet: LinkSheet?
    var pushSync: PushTokenSync?
    var transactions: TransactionObserver?

    public init(
        configuration: AppConfiguration,
        session: any SessionControlling,
        profiles: any ProfileRepository,
        planning: any PlanningRepository,
        practice: any PracticeRepository,
        pendingAnswers: any PendingAnswerStore = InMemoryPendingAnswerStore(),
        notifications: any NotificationPermissionRequesting = NoNotificationPermission(),
        learning: LearningServices? = nil,
        tutor: TutorServices? = nil,
        billing: BillingServices? = nil,
        account: (any AccountRepository)? = nil,
        values: any ValueStore = InMemoryValueStore(),
        notificationServices: NotificationServices? = nil,
        now: @escaping @Sendable () -> Date = Date.init,
    ) {
        self.configuration = configuration
        self.session = session
        self.profiles = profiles
        self.planning = planning
        self.practice = practice
        self.pendingAnswers = pendingAnswers
        notificationPermission = notifications
        self.learning = learning
        self.tutor = tutor
        self.billing = billing
        self.account = account
        self.values = values
        appearance = AppearanceSettingsViewModel.stored(values)
        self.notificationServices = notificationServices
        self.now = now
        signIn = SignInViewModel(session: session, appleSignInEnabled: configuration.appleSignInEnabled)
        signIn.onSignedIn = { [weak self] in await self?.routeSignedInUser() }
    }

    /// Restores the stored session at launch.
    public func start() async {
        await session.onSessionExpired { [weak self] in await self?.sessionExpired() }
        if await session.restore() {
            await routeSignedInUser()
        } else {
            phase = .signedOut
        }
    }

    /// After sign-in: students who have not finished the onboarding go there, everyone else to the tabs
    /// (AC-02.04.2, AC-02.04.3).
    public func routeSignedInUser() async {
        do {
            let profile = try await profiles.me()
            self.profile = profile
            notice = nil
            observeTransactions()
            if profile.roles.contains(.tutor), let tutor {
                showTutor(tutor)
            } else if profile.needsOnboarding {
                let model = OnboardingViewModel(profiles: profiles, notifications: notificationPermission, now: now)
                model.onCompleted = { [weak self] in await self?.onboardingCompleted() }
                onboarding = model
                phase = .onboarding
                await model.load()
            } else {
                showMain()
                await resumeExam()
            }
        } catch .sessionExpired {
            sessionExpired()
        } catch {
            notice = error.message
            phase = .signedOut
        }
    }

    public func onboardingCompleted() async {
        profile?.onboardingStatus = .completed
        onboarding = nil
        showMain()
    }

    private func showMain() {
        home = HomeViewModel(
            profile: profile,
            profiles: profiles,
            planning: planning,
            tutor: learning?.tutor,
            now: now,
        )
        today = TodayViewModel(planning: planning, vocabulary: learning?.vocabulary, now: now)
        weeks = WeeksViewModel(planning: planning)
        if let tabToRestore {
            selectedTab = tabToRestore
            self.tabToRestore = nil
        }
        phase = .main
        signedInForNotifications()
    }

    /// A tutor opens the workspace: the students dashboard is the root (docs/07-ux-ui.md §4.3).
    private func showTutor(_ services: TutorServices) {
        tutorDashboard = TutorDashboardViewModel(services: services, now: now)
        tutorPath = []
        phase = .tutor
        signedInForNotifications()
    }

    /// Settings → Profile renamed the user: the greeting and the avatar follow.
    func profileRenamed(_ renamed: UserProfile) {
        profile = renamed
        Task { await home?.load() }
    }

    /// Opens Today from the Home block (US-05.02).
    public func openToday() {
        selectedTab = .today
    }

    /// Sign out: revoke the refresh token, forget local tokens, return to the welcome screen (AC-01.05.3).
    public func signOut() async {
        await signOut(notice: nil)
    }

    /// Sign out with a line for the welcome screen (after "Sign out of all devices" or the deletion).
    public func signOut(notice: String?) async {
        isProfilePresented = false
        isTutorPresented = false
        // The push token goes before the session: removing it needs the access token (docs/10 §4.3).
        await pushSync?.unregister()
        await session.signOut()
        reset()
        selectedTab = .home
        self.notice = notice
        phase = .signedOut
    }

    /// The refresh token was rejected: back to sign-in, keeping the tab for the return (AC-01.05.5).
    public func sessionExpired() {
        guard phase != .signedOut else { return }
        tabToRestore = phase == .main ? selectedTab : nil
        isProfilePresented = false
        isTutorPresented = false
        reset()
        notice = "Your session has ended. Sign in again to continue."
        phase = .signedOut
    }

    private func reset() {
        transactions?.stop()
        transactions = nil
        paywall = nil
        pendingPaywall = nil
        profile = nil
        onboarding = nil
        home = nil
        today = nil
        weeks = nil
        homePath = []
        todayPath = []
        weeksPath = []
        libraryPath = []
        examRunner = nil
        screenContext = nil
        tutorDashboard = nil
        tutorPath = []
        pushSync = nil
        pendingSheet = nil
        unreadCount = 0
        isNotificationsPresented = false
        weekModels = [:]
        reviews = [:]
    }

    // MARK: Weeks, Today, player and review (phase 12b)

    /// One model per week, shared by the week page and its section pages.
    public func weekModel(_ weekId: UUID) -> WeekViewModel {
        if let model = weekModels[weekId] {
            return model
        }
        let model = WeekViewModel(weekId: weekId, planning: planning)
        weekModels[weekId] = model
        return model
    }

    public func playerModel(for task: WeekTask) -> TaskPlayerViewModel? {
        guard let itemSetId = task.itemSetId else { return nil }
        return TaskPlayerViewModel(
            title: task.title,
            itemSetId: itemSetId,
            weekTaskId: task.id,
            repository: practice,
            store: pendingAnswers,
            now: now,
        )
    }

    public func reviewModel(_ attemptId: UUID) -> ReviewViewModel {
        ReviewViewModel(attemptId: attemptId, review: reviews[attemptId], repository: practice)
    }

    /// The route a task opens in its tab (AC-05.01.4).
    public func route(for task: WeekTask) -> AppRoute {
        switch TaskDestination.of(task) {
        case let .review(attemptId):
            .review(attemptId: attemptId)
        case .exam where learning?.exams != nil:
            .examIntro(kind: .mockExam, weekTaskId: task.id)
        case .vocabularyReview where learning?.vocabulary != nil:
            .vocabularyReview(weekTaskId: task.id)
        case let .wordSet(id) where learning?.vocabulary != nil:
            .wordSet(id)
        default:
            .task(task)
        }
    }

    /// AC-06.01.6: after the submission the review takes the place of the player.
    public func showReview(_ review: AttemptReview, in tab: AppTab) {
        reviews[review.attemptId] = review
        let route = AppRoute.review(attemptId: review.attemptId)
        switch tab {
        case .weeks:
            if !weeksPath.isEmpty {
                weeksPath.removeLast()
            }
            weeksPath.append(route)
        default:
            if !todayPath.isEmpty {
                todayPath.removeLast()
            }
            todayPath.append(route)
        }
    }

    /// "Start" on Home: Today with its first open task (US-05.02).
    public func start(_ task: WeekTask) {
        selectedTab = .today
        todayPath = [route(for: task)]
    }

    // MARK: Writing, Speaking, the tutor chat and weekly reviews (phase 12c)

    /// The editor, the Speaking player or the review of a Writing or Speaking task.
    public func openTaskModel(for task: WeekTask) -> OpenTaskViewModel? {
        guard let learning, TaskDestination.of(task) == .openTask else { return nil }
        let model = OpenTaskViewModel(task: task, services: learning, profiles: profiles)
        model.onHandedIn = { [weak self] in
            guard let self else { return }
            Task {
                await self.today?.load()
                if let weekId = task.weekId {
                    await self.weekModels[weekId]?.load()
                }
            }
        }
        return model
    }

    /// The chat of Toefly Tutor with the context of the screen on top (AC-17.01.2).
    public func tutorChatModel() -> TutorChatViewModel? {
        learning.map { TutorChatViewModel(repository: $0.tutor, context: screenContext) }
    }

    public func weeklyReviewModel(weekId: UUID, weekNo: Int) -> WeeklyReviewViewModel? {
        guard let learning else { return nil }
        let ready = home?.latestReview.flatMap { $0.weekId == weekId ? $0 : nil }
        return WeeklyReviewViewModel(weekId: weekId, weekNo: weekNo, review: ready, repository: learning.tutor)
    }

    /// "Your Week N review is ready" on Home opens the review (AC-05.02.2).
    public func openWeeklyReview(_ review: WeeklyReview) {
        home?.markReviewSeen()
        homePath = [.weeklyReview(weekId: review.weekId, weekNo: review.weekNo)]
    }

    // MARK: The diagnostic and the mock exam (phase 12d)

    public func examIntroModel(kind: ExamKind, weekTaskId: UUID?) -> ExamIntroViewModel? {
        guard let learning, let exams = learning.exams else { return nil }
        let model = ExamIntroViewModel(
            kind: kind,
            weekTaskId: weekTaskId,
            repository: exams,
            devices: learning.speakingDevices,
        )
        model.onStart = { [weak self] sessionId, kind in self?.openExam(sessionId: sessionId, kind: kind) }
        return model
    }

    public func examListModel() -> ExamListViewModel? {
        learning?.exams.map { ExamListViewModel(repository: $0) }
    }

    public func examResultModel(_ sessionId: UUID) -> ExamResultViewModel? {
        learning?.exams.map { ExamResultViewModel(sessionId: sessionId, repository: $0) }
    }

    /// "Take your 25-minute diagnostic" on Home (AC-02.04.4).
    public func openDiagnostic() {
        homePath = [.examIntro(kind: .diagnostic, weekTaskId: nil)]
    }

    /// "Go to your plan" after the diagnostic: the weeks once the plan is built, Home while it is on its way.
    public func openPlan() async {
        homePath = []
        libraryPath = []
        let plan = try? await planning.currentPlan()
        selectedTab = plan == nil ? .home : .weeks
        await home?.load()
    }

    /// The runner covers the tabs and Toefly Tutor (AC-03.01.7, AC-06.02.5).
    public func openExam(sessionId: UUID, kind: ExamKind) {
        guard let learning, let exams = learning.exams, examRunner?.sessionId != sessionId else { return }
        examTab = selectedTab
        isTutorPresented = false
        let runner = ExamRunnerViewModel(
            sessionId: sessionId,
            kind: kind,
            repository: exams,
            services: learning,
            profiles: profiles,
            memory: learning.examMemory,
            answers: pendingAnswers,
            now: now,
        )
        runner.onFinished = { [weak self] sessionId, _ in self?.examEnded(result: sessionId) }
        runner.onClosed = { [weak self] _ in self?.examEnded(result: nil) }
        examRunner = runner
    }

    /// At launch an exam in progress opens again with its current module (AC-03.01.5, AC-12.02.4).
    public func resumeExam() async {
        guard examRunner == nil, let exams = learning?.exams,
              let active = try? await exams.activeSession() else { return }
        openExam(sessionId: active.id, kind: active.kind)
    }

    /// The runner closes; the result takes the place of the intro in the tab the exam was started from.
    private func examEnded(result sessionId: UUID?) {
        examRunner = nil
        var path = path(of: examTab)
        if case .examIntro = path.last {
            path.removeLast()
        }
        if let sessionId {
            path.append(.examResult(sessionId: sessionId))
        }
        setPath(path, of: examTab)
        Task {
            await home?.load()
            await today?.load()
            for model in weekModels.values {
                await model.load()
            }
        }
    }

    private func path(of tab: AppTab) -> [AppRoute] {
        switch tab {
        case .home: homePath
        case .today: todayPath
        case .weeks: weeksPath
        case .library, .progress: libraryPath
        }
    }

    private func setPath(_ path: [AppRoute], of tab: AppTab) {
        switch tab {
        case .home: homePath = path
        case .today: todayPath = path
        case .weeks: weeksPath = path
        case .library, .progress:
            libraryPath = path
            selectedTab = .library
        }
    }

    // MARK: Vocabulary (phase 12d)

    public func vocabularyListModel() -> VocabularyListViewModel? {
        learning?.vocabulary.map { VocabularyListViewModel(repository: $0) }
    }

    public func wordDetailModel(_ entryId: UUID) -> WordDetailViewModel? {
        learning?.vocabulary.map { WordDetailViewModel(entryId: entryId, repository: $0) }
    }

    public func wordSetModel(_ wordSetId: UUID) -> WordSetViewModel? {
        learning?.vocabulary.map { WordSetViewModel(wordSetId: wordSetId, repository: $0) }
    }

    /// The review closes the `VOCABULARY_REVIEW` task of the day; Today and the weeks read it again (AC-15.03.4).
    public func reviewSessionModel(weekTaskId: UUID?) -> ReviewSessionViewModel? {
        guard let vocabulary = learning?.vocabulary else { return nil }
        let model = ReviewSessionViewModel(weekTaskId: weekTaskId, repository: vocabulary, now: now)
        model.onCompleted = { [weak self] in
            guard let self else { return }
            Task {
                await self.today?.load()
                for week in self.weekModels.values {
                    await week.load()
                }
            }
        }
        return model
    }

    /// The card of a word tapped in a reading text (AC-15.01.1); never during an exam (AC-15.01.4).
    public func wordLookupModel(term: String, context: String?, source: WordSource) -> WordLookupViewModel? {
        guard examRunner == nil, let vocabulary = learning?.vocabulary else { return nil }
        return WordLookupViewModel(term: term, context: context, source: source, repository: vocabulary)
    }

    public func keyWordsModel(itemSetId: UUID, label: String?) -> KeyWordsViewModel? {
        learning?.vocabulary.map { KeyWordsViewModel(itemSetId: itemSetId, label: label, repository: $0) }
    }
}
