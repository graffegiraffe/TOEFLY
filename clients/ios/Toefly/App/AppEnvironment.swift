import Foundation
import ToeflyCore
import ToeflyFeatures
import UserNotifications

/// Composition root. The live app talks to Keycloak and api-gateway; `-fixtures <scenario>` (UI tests, demos without
/// the stack) swaps the transport and the identity provider for in-memory fakes, keeping the generated clients.
@MainActor
enum AppEnvironment {
    static func makeAppModel(
        arguments: [String] = ProcessInfo.processInfo.arguments,
        info: [String: Any] = Bundle.main.infoDictionary ?? [:],
    ) -> AppModel {
        var configuration = AppConfiguration(infoDictionary: info)
        if arguments.contains("-appleSignInEnabled") {
            configuration.appleSignInEnabled = true
        }
        if let scenario = value(after: "-fixtures", in: arguments).flatMap(FixtureScenario.init(rawValue:)) {
            return fixtureModel(scenario: scenario, configuration: configuration, arguments: arguments)
        }
        let tokens = TokenEndpoint(configuration: configuration.oidc, loader: URLSessionDataLoader())
        let session = SessionManager(
            configuration: configuration.oidc,
            web: WebAuthenticationSessionAuthenticator(),
            tokens: tokens,
            store: KeychainRefreshTokenStore(),
        )
        let clients = APIClients(
            configuration: configuration,
            transport: APIClients.urlSessionTransport(),
            tokens: session,
        )
        let profiles = LiveProfileRepository(client: clients.profile)
        return AppModel(
            configuration: configuration,
            session: session,
            profiles: profiles,
            planning: LivePlanningRepository(client: clients.planning),
            practice: LivePracticeRepository(client: clients.practice),
            pendingAnswers: FilePendingAnswerStore(),
            notifications: SystemNotificationPermission(),
            learning: learning(
                clients,
                uploader: URLSessionDataLoader(),
                store: DefaultsSpeakingResponseStore(),
                examMemory: ExamRunnerMemory(),
            ) {
                speakingDevices(arguments: arguments)
            },
            tutor: tutor(clients),
            billing: billing(clients, arguments: arguments),
            account: profiles,
            values: DefaultsValueStore(),
            notificationServices: notificationServices(clients),
        )
    }

    /// The feed, push and the local reminders (phase 12e).
    private static func notificationServices(_ clients: APIClients) -> NotificationServices {
        NotificationServices(
            repository: LiveNotificationRepository(client: clients.notification),
            push: SystemPush(),
            local: SystemLocalNotifications(),
        )
    }

    /// The tutor workspace and My tutor (phase 12e).
    private static func tutor(_ clients: APIClients) -> TutorServices {
        TutorServices(
            classroom: LiveClassroomRepository(client: clients.classroom),
            planning: LivePlanningRepository(client: clients.planning),
            submissions: LiveAssessmentRepository(client: clients.assessment),
        )
    }

    /// StoreKit 2; `-stubStore` swaps it for an App Store that buys without StoreKit (UI tests that run without the
    /// StoreKit test session, phase 12e).
    private static func billing(_ clients: APIClients, arguments: [String]) -> BillingServices {
        let store: any AppStorePurchasing = arguments.contains("-stubStore") ? StubAppStore() : AppStoreService()
        return BillingServices(billing: LiveBillingRepository(client: clients.billing), store: store)
    }

    /// Writing, Speaking, the tutor chat and weekly reviews (phase 12c); the exams and the vocabulary (phase 12d).
    private static func learning(
        _ clients: APIClients,
        uploader: any HTTPDataLoading,
        store: any SpeakingResponseStore,
        examMemory: any ExamRunnerStore,
        devices: @escaping @MainActor () -> SpeakingDevices,
    ) -> LearningServices {
        LearningServices(
            assessment: LiveAssessmentRepository(client: clients.assessment),
            speech: LiveSpeechRepository(client: clients.speech, uploader: uploader),
            content: LiveContentRepository(client: clients.content),
            tutor: LiveTutorRepository(client: clients.tutor),
            speakingStore: store,
            speakingDevices: devices,
            exams: LiveMockExamRepository(client: clients.mockexam),
            examMemory: examMemory,
            vocabulary: LiveVocabularyRepository(client: clients.vocabulary),
        )
    }

    /// The microphone and the prompts; `-stubSpeech` swaps them for silent stubs (the simulator of UI tests has no
    /// microphone), `-speechTimeScale 0.05` shortens the recording windows of UI tests.
    private static func speakingDevices(arguments: [String]) -> SpeakingDevices {
        let scale = value(after: "-speechTimeScale", in: arguments).flatMap(Double.init) ?? 1
        if arguments.contains("-stubSpeech") {
            return SpeakingDevices(
                recorder: StubAudioRecorder(),
                prompts: StubPromptPlayer(),
                microphone: StubMicrophone(),
                timeScale: scale,
            )
        }
        return SpeakingDevices(
            recorder: SystemAudioRecorder(),
            prompts: SystemPromptPlayer(),
            microphone: SystemMicrophone(),
            timeScale: scale,
        )
    }

    private static func fixtureModel(
        scenario: FixtureScenario,
        configuration: AppConfiguration,
        arguments: [String],
    ) -> AppModel {
        let outcome = value(after: "-authOutcome", in: arguments)
            .flatMap(FixtureWebAuthenticator.Outcome.init(rawValue:)) ?? .success
        // `-expireSession` lets the first refresh succeed (restore) and rejects the second (AC-01.05.5).
        let tokens = FixtureTokenService(
            failRefresh: false,
            failingRefreshes: arguments.contains("-expireSession") ? [2] : [],
            accessLifetime: arguments.contains("-expireSession") ? 0 : 900,
        )
        let store = InMemoryRefreshTokenStore(token: arguments.contains("-signedIn") ? "fixture-refresh" : nil)
        let session = SessionManager(
            configuration: configuration.oidc,
            web: FixtureWebAuthenticator(outcome: outcome),
            tokens: tokens,
            store: store,
        )
        let backend = FixtureBackend(scenario: scenario)
        let clients = APIClients(
            configuration: configuration,
            transport: FixtureTransport(backend: backend),
            tokens: session,
        )
        let speakingStore = InMemorySpeakingResponseStore(seed: FixtureBackend.seededSpeakingResponses)
        let profiles = LiveProfileRepository(client: clients.profile)
        // `-systemNotifications` lets the push UI test ask iOS for permission; other tests never see the alert.
        let permission: any NotificationPermissionRequesting = arguments.contains("-systemNotifications")
            ? SystemNotificationPermission() : NoNotificationPermission()
        return AppModel(
            configuration: configuration,
            session: session,
            profiles: profiles,
            planning: LivePlanningRepository(client: clients.planning),
            practice: LivePracticeRepository(client: clients.practice),
            notifications: permission,
            learning: learning(
                clients,
                uploader: FixtureUploader(),
                store: speakingStore,
                examMemory: ExamRunnerMemory.volatile(),
            ) {
                speakingDevices(arguments: arguments)
            },
            tutor: tutor(clients),
            billing: billing(clients, arguments: arguments),
            account: profiles,
            notificationServices: notificationServices(clients),
        )
    }

    private static func value(after flag: String, in arguments: [String]) -> String? {
        guard let index = arguments.firstIndex(of: flag), arguments.indices.contains(index + 1) else { return nil }
        return arguments[index + 1]
    }
}

/// Asks iOS for alert and badge permission once the reminder time is set (docs/07-ux-ui.md §5.3).
struct SystemNotificationPermission: NotificationPermissionRequesting {
    func requestAuthorization() async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .badge, .sound])
    }
}
