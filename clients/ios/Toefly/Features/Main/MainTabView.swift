import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Five tabs of the student with the system iOS 26 `TabView` (glass from the system) and the floating AI Tutor
/// button over the tab bar on the right (AC-05.03.2, docs/07-ux-ui.md §4.3).
struct MainTabView: View {
    @Bindable var app: AppModel

    var body: some View {
        TabView(selection: $app.selectedTab) {
            ForEach(AppTab.allCases, id: \.self) { tab in
                Tab(tab.title, systemImage: tab.symbol, value: tab) {
                    stack(for: tab)
                }
                .accessibilityIdentifier("tab-\(tab.rawValue)")
            }
        }
        .overlay(alignment: .bottomTrailing) {
            // The player has its own "Ask Toefly Tutor" in the toolbar and needs the bottom edge for its footer.
            // Under the exam runner it would stay in the tree of a covered screen (AC-03.01.7).
            if !app.isPlayerOpen, app.examRunner == nil {
                TutorFab { app.isTutorPresented = true }
                    .padding(.trailing, Space.s4)
                    .padding(.bottom, 72)
            }
        }
        // The full chat opens as a large sheet (docs/07-ux-ui.md §5.17); a paywall it asked for follows it. Every
        // sheet hands over to the one a link or the chat asked for once it is gone (`sheetDismissed`).
        .sheet(
            isPresented: $app.isTutorPresented,
            onDismiss: { app.sheetDismissed() },
            content: { TutorHost(app: app).presentationDetents([.large]) },
        )
        .sheet(
            isPresented: $app.isProfilePresented,
            onDismiss: { app.sheetDismissed() },
            content: { NavigationStack { ProfileView(app: app) } },
        )
        // The paywall of a missing right with the App Store purchase (docs/07-ux-ui.md §3.21, phase 12e).
        .sheet(
            item: $app.paywall,
            onDismiss: { app.sheetDismissed() },
            content: { PaywallHost(app: app, request: $0) },
        )
        // The notifications center from the bell of Today (docs/07-ux-ui.md §4.3, phase 12e).
        .sheet(
            isPresented: $app.isNotificationsPresented,
            onDismiss: { app.sheetDismissed() },
            content: { NotificationsHost(app: app) },
        )
        .environment(\.openPaywall, openPaywall)
        // The diagnostic and mock exam runner covers the tabs and Toefly Tutor (docs/07-ux-ui.md §4.3, AC-03.01.7).
        .fullScreenCover(isPresented: examPresented) {
            if let runner = app.examRunner {
                ExamRunnerView(runner: runner)
            }
        }
    }

    private var examPresented: Binding<Bool> {
        let app = app
        return Binding<Bool>(
            get: { app.examRunner != nil },
            set: { presented in
                if !presented {
                    app.examRunner = nil
                }
            },
        )
    }

    @ToolbarContentBuilder private var bell: some ToolbarContent {
        if app.notificationServices != nil {
            ToolbarItem(placement: .topBarTrailing) {
                NotificationBell(app: app)
            }
        }
    }

    /// The paywall from a locked week, an exam or the chat (phase 12e); nil without the billing services.
    private var openPaywall: (@MainActor (Entitlement) -> Void)? {
        guard app.billing != nil else { return nil }
        let app = app
        return { app.openPaywall($0) }
    }

    /// The diagnostic intro from Home (phase 12d); nil while the exam services are missing.
    private var openDiagnostic: (() -> Void)? {
        guard app.learning?.exams != nil else { return nil }
        let app = app
        return { app.openDiagnostic() }
    }

    @ViewBuilder private func stack(for tab: AppTab) -> some View {
        switch tab {
        case .today:
            NavigationStack(path: $app.todayPath) {
                if let today = app.today {
                    TodayView(model: today, route: app.route(for:))
                        .navigationDestination(for: AppRoute.self) { RouteView(app: app, route: $0, tab: .today) }
                        .toolbar { bell }
                }
            }
        case .weeks:
            NavigationStack(path: $app.weeksPath) {
                if let weeks = app.weeks {
                    WeeksView(model: weeks)
                        .navigationDestination(for: AppRoute.self) { RouteView(app: app, route: $0, tab: .weeks) }
                }
            }
        case .home:
            NavigationStack(path: $app.homePath) {
                screen(for: tab)
                    .navigationDestination(for: AppRoute.self) { RouteView(app: app, route: $0, tab: .home) }
            }
        case .library where app.learning?.exams != nil || app.learning?.vocabulary != nil:
            NavigationStack(path: $app.libraryPath) {
                LibraryView()
                    .navigationDestination(for: AppRoute.self) { RouteView(app: app, route: $0, tab: .library) }
            }
        default:
            NavigationStack {
                screen(for: tab)
            }
        }
    }

    @ViewBuilder private func screen(for tab: AppTab) -> some View {
        switch tab {
        case .home:
            if let home = app.home {
                HomeView(
                    model: home,
                    profileTapped: { app.isProfilePresented = true },
                    openToday: app.openToday,
                    openReview: app.openWeeklyReview,
                    openDiagnostic: openDiagnostic,
                )
            }
        case .today, .weeks, .library, .progress:
            ComingSoonView(tab: tab)
        }
    }
}

/// Tabs whose screens arrive in the next sub-phases (12b–12d).
struct ComingSoonView: View {
    let tab: AppTab

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            EmptyState(systemImage: tab.symbol, title: title, text: text)
        }
        .navigationTitle(tab.title)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("coming-soon-\(tab.rawValue)")
    }

    private var title: String {
        "\(tab.title) opens in the next update"
    }

    private var text: String {
        switch tab {
        case .today, .weeks: ""
        case .library: "Grammar, vocabulary and practice by task type."
        case .progress: "Your band forecast, time spent and progress by section."
        case .home: ""
        }
    }
}

/// The tutor chat with the context of the screen on top (phase 12c); the note without the chat services.
struct TutorHost: View {
    @State private var chat: TutorChatViewModel?
    let app: AppModel

    init(app: AppModel) {
        self.app = app
        _chat = State(initialValue: app.tutorChatModel())
    }

    var body: some View {
        if let chat {
            TutorChatView(model: chat)
        } else {
            TutorSheet(tab: app.selectedTab)
        }
    }
}

/// Context panel of Toefly Tutor when the chat services are not configured.
struct TutorSheet: View {
    let tab: AppTab
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: Space.s4) {
                HStack(spacing: Space.s2) {
                    Image(systemName: "sparkles").foregroundStyle(Color.toefly.accent).accessibilityHidden(true)
                    Text("Toefly Tutor").font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
                }
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isHeader)
                Text(
                    "The tutor chat opens in the next update. "
                        + "It will see that you are on \(tab.title) and answer about it.",
                )
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.inkMuted)
                Spacer()
            }
            .padding(Space.s5)
            .frame(maxWidth: .infinity, alignment: .leading)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", systemImage: "xmark") { dismiss() }
                        .accessibilityIdentifier("tutor-close")
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("tutor-sheet")
    }
}

/// A screen of the Today or Weeks stack (docs/07-ux-ui.md §4.3).
struct RouteView: View {
    let app: AppModel
    let route: AppRoute
    let tab: AppTab

    var body: some View {
        switch route {
        case let .week(id):
            WeekView(model: app.weekModel(id), route: app.route(for:))
        case let .section(weekId, section):
            SectionView(model: app.weekModel(weekId), section: section, route: app.route(for:))
        case let .task(task):
            TaskScreen(app: app, task: task, tab: tab)
        case let .review(attemptId):
            ReviewScreen(app: app, attemptId: attemptId)
        case let .weeklyReview(weekId, weekNo):
            WeeklyReviewScreen(app: app, weekId: weekId, weekNo: weekNo)
        case .mockExams, .examIntro, .examResult:
            ExamRouteView(app: app, route: route)
        case .vocabulary, .word, .wordSet, .vocabularyReview:
            VocabularyRouteView(app: app, route: route)
        case let .submission(id):
            SubmissionReviewScreen(app: app, submissionId: id)
        }
    }
}

/// The review of a closed task. The model lives in `@State`: a model made in `body` was replaced by a fresh, never
/// loaded one whenever the stack redrew, and the review stayed a skeleton.
private struct ReviewScreen: View {
    let app: AppModel
    let attemptId: UUID
    @State private var model: ReviewViewModel

    @State private var keyWords: KeyWordsViewModel?

    init(app: AppModel, attemptId: UUID) {
        self.app = app
        self.attemptId = attemptId
        _model = State(initialValue: app.reviewModel(attemptId))
    }

    /// The card of a tapped word of the text (phase 12d); nil without the vocabulary services.
    private var lookup: ((TappedWord) -> WordLookupViewModel?)? {
        guard app.learning?.vocabulary != nil else { return nil }
        let app = app
        let source = WordSource(itemSetId: model.attempt?.itemSetId, label: model.sourceTitle)
        return { word in app.wordLookupModel(term: word.term, context: word.sentence, source: source) }
    }

    var body: some View {
        ReviewView(model: model, askTutor: { app.isTutorPresented = true }, lookup: lookup, keyWords: keyWords)
            .onChange(of: model.keyWordsItemSetId, initial: true) { _, itemSetId in
                if keyWords == nil, let itemSetId {
                    keyWords = app.keyWordsModel(itemSetId: itemSetId, label: model.sourceTitle)
                }
            }
            .onAppear {
                app.screenContext = ChatContext(type: .attemptReview, ref: attemptId, label: "Your answers")
            }
    }
}

/// The weekly review, its model kept like the one of `ReviewScreen`.
private struct WeeklyReviewScreen: View {
    let app: AppModel
    let weekId: UUID
    let weekNo: Int
    @State private var model: WeeklyReviewViewModel?

    init(app: AppModel, weekId: UUID, weekNo: Int) {
        self.app = app
        self.weekId = weekId
        self.weekNo = weekNo
        _model = State(initialValue: app.weeklyReviewModel(weekId: weekId, weekNo: weekNo))
    }

    var body: some View {
        if let model {
            WeeklyReviewView(model: model) { app.isTutorPresented = true }
                .onAppear {
                    app.screenContext = ChatContext(type: .weeklyReview, ref: weekId, label: "Week \(weekNo) review")
                }
        }
    }
}

/// A task: the player of a closed item set, or a note that it opens in a later update (AC-05.01.4).
struct TaskScreen: View {
    let app: AppModel
    let task: WeekTask
    let tab: AppTab
    @State private var player: TaskPlayerViewModel?

    @State private var openTask: OpenTaskViewModel?

    init(app: AppModel, task: WeekTask, tab: AppTab) {
        self.app = app
        self.task = task
        self.tab = tab
        _player = State(initialValue: TaskDestination.of(task) == .player ? app.playerModel(for: task) : nil)
        _openTask = State(initialValue: app.openTaskModel(for: task))
    }

    var body: some View {
        if let openTask {
            OpenTaskScreen(app: app, model: openTask)
        } else if let player {
            TaskPlayerView(
                model: player,
                onSubmitted: { app.showReview($0, in: tab) },
                askTutor: { app.isTutorPresented = true },
            )
            .onAppear { app.isPlayerOpen = true }
            .onDisappear { app.isPlayerOpen = false }
        } else {
            ZStack {
                MeshBackground(variant: .app)
                EmptyState(systemImage: WeekSectionStyle.symbol(task.section), title: task.title, text: laterText)
            }
            .navigationTitle(task.section.label)
            .navigationBarTitleDisplayMode(.inline)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("task-later")
        }
    }

    private var laterText: String {
        if case let .later(text) = TaskDestination.of(task) {
            return text
        }
        return "This task opens in the next update of TOEFLY."
    }
}
