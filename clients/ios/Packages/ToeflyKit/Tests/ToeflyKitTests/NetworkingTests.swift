import Foundation
import HTTPTypes
import OpenAPIRuntime
import Testing
@testable import ToeflyCore

/// Records what reaches the transport and answers with the given statuses in order.
actor RecordingNext {
    private(set) var requests: [HTTPRequest] = []
    private var statuses: [Int]
    private let body: String?

    init(statuses: [Int], body: String? = nil) {
        self.statuses = statuses
        self.body = body
    }

    func handle(_ request: HTTPRequest) -> (HTTPResponse, HTTPBody?) {
        requests.append(request)
        let status = statuses.isEmpty ? 200 : statuses.removeFirst()
        return (HTTPResponse(status: .init(code: status)), body.map { HTTPBody($0) })
    }
}

actor RotatingTokens: AccessTokenProviding {
    private(set) var rejections: [String] = []
    func accessToken() async throws(AuthError) -> String {
        "old"
    }

    func refreshAfterRejection(of token: String) async throws(AuthError) -> String {
        rejections.append(token)
        return "new"
    }
}

@Suite("Middlewares")
struct MiddlewareTests {
    let base = URL(string: "http://localhost:8080")!

    @Test("AC-01.05.1 requests carry the bearer token of the session")
    func ac01051RequestsCarry() async throws {
        let next = RecordingNext(statuses: [200])
        _ = try await AuthMiddleware(tokens: StaticTokens()).intercept(
            HTTPRequest(method: .get, scheme: nil, authority: nil, path: "/api/v1/me"), body: nil, baseURL: base,
            operationID: "getMe",
        ) { request, _, _ in await next.handle(request) }
        #expect(await next.requests.first?.headerFields[.authorization] == "Bearer test-token")
    }

    @Test("AC-01.05.5 a 401 renews the token once and repeats the request")
    func ac01055A401() async throws {
        let next = RecordingNext(statuses: [401, 200])
        let tokens = RotatingTokens()
        let (response, _) = try await AuthMiddleware(tokens: tokens).intercept(
            HTTPRequest(method: .get, scheme: nil, authority: nil, path: "/api/v1/me"), body: nil, baseURL: base,
            operationID: "getMe",
        ) { request, _, _ in await next.handle(request) }
        #expect(response.status == .ok)
        #expect(await next.requests.map { $0.headerFields[.authorization] } == ["Bearer old", "Bearer new"])
        #expect(await tokens.rejections == ["old"])
    }

    @Test("A 401 to a request with a body is not repeated (the body stream is single-use)")
    func a401ToARequestWith() async throws {
        let next = RecordingNext(statuses: [401])
        let (response, _) = try await AuthMiddleware(tokens: RotatingTokens()).intercept(
            HTTPRequest(method: .put, scheme: nil, authority: nil, path: "/api/v1/me/onboarding"), body: HTTPBody("{}"),
            baseURL: base,
            operationID: "saveOnboarding",
        ) { request, _, _ in await next.handle(request) }
        #expect(response.status == .unauthorized)
        #expect(await next.requests.count == 1)
    }

    @Test("docs/05 §2.11 platform, version and language headers")
    func docs05211PlatformVersion() async throws {
        let next = RecordingNext(statuses: [200])
        _ = try await ClientInfoMiddleware(version: "0.1.0", language: "ru").intercept(
            HTTPRequest(method: .get, scheme: nil, authority: nil, path: "/today"), body: nil, baseURL: base,
            operationID: "getToday",
        ) { request, _, _ in await next.handle(request) }
        let fields = try #require(await next.requests.first?.headerFields)
        #expect(try fields[#require(HTTPField.Name("X-Client-Platform"))] == "ios")
        #expect(try fields[#require(HTTPField.Name("X-Client-Version"))] == "0.1.0")
        #expect(fields[.acceptLanguage] == "ru")
    }

    @Test("docs/05 §2.6 POST requests get an Idempotency-Key, others do not")
    func docs0526PostRequests() async throws {
        let next = RecordingNext(statuses: [200, 200])
        let middleware = IdempotencyMiddleware(makeKey: { "k1" })
        _ = try await middleware.intercept(
            HTTPRequest(method: .post, scheme: nil, authority: nil, path: "/x"),
            body: nil,
            baseURL: base,
            operationID: "x",
        ) { request, _, _ in await next.handle(request) }
        _ = try await middleware.intercept(
            HTTPRequest(method: .get, scheme: nil, authority: nil, path: "/x"),
            body: nil,
            baseURL: base,
            operationID: "x",
        ) { request, _, _ in await next.handle(request) }
        let name = try #require(HTTPField.Name("Idempotency-Key"))
        #expect(await next.requests.map { $0.headerFields[name] } == ["k1", nil])
    }

    @Test("docs/05 §2.7 §4.4 If-Match and Last-Event-ID leave without percent-encoding")
    func docs0527PlainHeaders() async throws {
        let next = RecordingNext(statuses: [200])
        var request = HTTPRequest(method: .put, scheme: nil, authority: nil, path: "/x")
        request.headerFields[.ifMatch] = "%227%22"
        request.headerFields[.lastEventID] = "0193f2b0%3A17"
        request.headerFields[.acceptLanguage] = "en%2Dus"
        _ = try await PlainHeaderMiddleware().intercept(
            request,
            body: nil,
            baseURL: base,
            operationID: "x",
        ) { request, _, _ in await next.handle(request) }
        let sent = try #require(await next.requests.first)
        #expect(sent.headerFields[.ifMatch] == "\"7\"")
        #expect(sent.headerFields[.lastEventID] == "0193f2b0:17")
        #expect(sent.headerFields[.acceptLanguage] == "en%2Dus", "other headers stay as they are")
    }

    @Test("docs/05 §3 problems carry title, trace id and code; APIError.from keeps title and trace id")
    func docs053ProblemsBecomeApierror() async throws {
        let next = RecordingNext(
            statuses: [422],
            body: #"{"title":"Fill every step first","status":422,"traceId":"t-1"}"#,
        )
        await #expect(throws: ProblemError(
            status: 422,
            title: "Fill every step first",
            traceId: "t-1",
            extensions: ["title": "Fill every step first", "traceId": "t-1"],
        )) {
            _ = try await ProblemMiddleware().intercept(
                HTTPRequest(method: .get, scheme: nil, authority: nil, path: "/x"),
                body: nil,
                baseURL: base,
                operationID: "x",
            ) { request, _, _ in await next.handle(request) }
        }
        let ok = RecordingNext(statuses: [204])
        let (response, _) = try await ProblemMiddleware().intercept(
            HTTPRequest(method: .get, scheme: nil, authority: nil, path: "/x"),
            body: nil,
            baseURL: base,
            operationID: "x",
        ) { request, _, _ in await ok.handle(request) }
        #expect(response.status.code == 204)
    }

    @Test("docs/07 §3.20 error messages for offline, server and client errors")
    func docs07320ErrorMessages() {
        #expect(APIError.from(URLError(.notConnectedToInternet)) == .offline)
        #expect(APIError.from(URLError(.badURL)) == .server(status: 0, title: nil, traceId: nil))
        #expect(APIError.from(AuthError.sessionExpired) == .sessionExpired)
        #expect(APIError.from(AuthError.network) == .offline)
        #expect(APIError.from(CancellationError()) == .server(status: 0, title: nil, traceId: nil))
        #expect(APIError.offline.message.hasPrefix("You're offline"))
        #expect(APIError.server(status: 503, title: "Unavailable", traceId: "t")
            .message == "Something went wrong on our side.")
        #expect(APIError.server(status: 409, title: "Conflict", traceId: "t").message == "Conflict")
        #expect(APIError.server(status: 409, title: nil, traceId: "t").traceId == "t")
        #expect(APIError.sessionExpired.message.contains("Sign in again"))
        #expect(APIError.offline.traceId == nil)
    }
}

@Suite("Repositories over the generated clients")
struct RepositoryTests {
    @Test("AC-01.05.5 a 401 through the clients renews the token and repeats the call before it becomes an error")
    func ac01055Through() async throws {
        let body = #"{"id":"0193a5b0-7c1e-7a10-9d2e-6f4b8c1a2e01","email":"m@example.com","roles":["STUDENT"],"#
            + #""onboardingStatus":"COMPLETED","createdAt":"2026-11-18T12:02:22Z"}"#
        let transport = ScriptedTransport(replies: [(401, nil), (200, body)])
        let tokens = RotatingTokens()
        let clients = APIClients(configuration: .local, transport: transport, tokens: tokens)
        let profile = try await LiveProfileRepository(client: clients.profile).me()
        #expect(profile.email == "m@example.com")
        #expect(await tokens.rejections == ["old"])
        #expect(await transport.authorizations == ["Bearer old", "Bearer new"])
    }

    @Test("AC-11.03.1 one check stream lasts until the check ends instead of returning on the status sent on connect")
    func ac11031OneStreamPerCheck() async throws {
        let id = "0193f2b0-1d4e-7c55-9e1a-6b6f2b8d0c11"
        let event = { (name: String, data: String) in "event: \(name)\ndata: {\"submissionId\":\"\(id)\",\(data)}\n\n" }
        let transport = StreamedReply(chunks: [
            ": open\nretry: 3000\n\n",
            event("evaluation.status", #""versionNo":1,"status":"SUBMITTED""#),
            event("evaluation.status", #""versionNo":1,"status":"EVALUATING""#),
            event("evaluation.progress", #""stage":"SCORING""#),
            event("evaluation.status", #""versionNo":1,"status":"EVALUATED""#),
            event("evaluation.completed", #""versionNo":1,"score":2.0"#),
        ])
        let clients = APIClients(configuration: .local, transport: transport, tokens: StaticTokens())
        try await LiveAssessmentRepository(client: clients.assessment)
            .nextEvaluationEvent(submissionId: #require(UUID(uuidString: id)))
        #expect(transport.pulled == 5)
        #expect(LiveAssessmentRepository.endsCheck("evaluation.deferred", data: nil))
        #expect(LiveAssessmentRepository.endsCheck("evaluation.status", data: #"{"status":"DRAFT"}"#))
        #expect(!LiveAssessmentRepository.endsCheck("evaluation.status", data: #"{"status":"SUBMITTED"}"#))
        #expect(!LiveAssessmentRepository.endsCheck("evaluation.status", data: "not json"))
    }

    @Test("docs/05 §2.3 times with fractions of a second decode: the services write Instant with them")
    func docs0523FractionalTimes() async throws {
        let body = #"""
        {"id":"0193a5b0-7c1e-7a10-9d2e-6f4b8c1a2e01","email":"maria@example.com","roles":["STUDENT"],
        "onboardingStatus":"COMPLETED","createdAt":"2026-11-18T12:02:22.776344Z"}
        """#
        let clients = APIClients(configuration: .local, transport: OneReply(json: body), tokens: StaticTokens())
        let profile = try await LiveProfileRepository(client: clients.profile).me()
        #expect(profile.email == "maria@example.com")
        let transcoder = FlexibleDateTranscoder()
        #expect(try transcoder.decode("2026-11-18T12:02:22.776344Z").timeIntervalSince1970 == 1_795_003_342.776)
        #expect(try transcoder.decode("2026-11-18T12:02:22Z").timeIntervalSince1970 == 1_795_003_342)
        #expect(try transcoder.encode(Date(timeIntervalSince1970: 1_795_003_342)) == "2026-11-18T12:02:22Z")
        #expect(throws: DecodingError.self) { try transcoder.decode("18.11.2026") }
    }

    @Test("AC-01.01.5 the profile of the signed-in user")
    func ac01015TheProfile() async throws {
        let fixture = fixtureRepositories(.newStudent)
        let profiles = fixture.profiles
        let profile = try await profiles.me()
        #expect(profile.email == "maria.petrova@example.com")
        #expect(profile.roles == [.student])
        #expect(profile.onboardingStatus == .notStarted)
    }

    @Test("AC-02.04.2 saving steps fills them and moves the next step")
    func ac02042SavingSteps() async throws {
        let fixture = fixtureRepositories(.newStudent)
        let profiles = fixture.profiles
        #expect(try await profiles.onboarding().nextStep == .goal)
        let afterGoal = try await profiles.saveOnboarding(OnboardingUpdate(sectionTargets: SectionTargets(
            reading: 5,
            listening: 5,
            writing: 4,
            speaking: 4,
        )))
        #expect(afterGoal.sectionTargets?.reading == 5)
        #expect(afterGoal.nextStep == .examDate)
        let afterDate = try await profiles.saveOnboarding(OnboardingUpdate(examBooked: true, examDate: day(60)))
        #expect(afterDate.examDate == day(60))
        #expect(afterDate.status == .inProgress)
        await #expect(throws: APIError.server(status: 422, title: "Fill every step first", traceId: "fixture-trace")) {
            _ = try await profiles.saveOnboarding(OnboardingUpdate(complete: true))
        }
    }

    @Test("Consents are recorded from iOS and read back")
    func consentsAreRecordedFromIosAnd() async throws {
        let fixture = fixtureRepositories(.newStudent)
        let profiles = fixture.profiles
        let backend = fixture.backend
        try await profiles.recordConsent(.aiProcessing, granted: false)
        #expect(try await profiles.consents() == [.aiProcessing: false])
        #expect(await backend.savedRequests == ["recordConsent:AI_PROCESSING=false"])
    }

    @Test("AC-02.04.4 no goal and no plan before the onboarding is done")
    func ac02044NoGoal() async throws {
        let fixture = fixtureRepositories(.newStudent)
        let profiles = fixture.profiles
        let planning = fixture.planning
        #expect(try await profiles.studyGoal() == nil)
        #expect(try await planning.currentPlan() == nil)
        await #expect(throws: APIError.self) { _ = try await planning.currentWeek() }
    }

    @Test("US-05.02 plan, current week and today of a student with a plan")
    func us0502PlanCurrentWeek() async throws {
        let fixture = fixtureRepositories(.withPlan)
        let profiles = fixture.profiles
        let planning = fixture.planning
        #expect(try await profiles.studyGoal() == StudyGoal(
            overallTarget: 5,
            examBooked: false,
            examDate: nil,
            minutesPerDay: 45,
        ))
        #expect(try await planning.currentPlan() == StudyPlanSummary(
            weeksCount: 8,
            currentWeekNo: 3,
            examDate: nil,
            daysToExam: nil,
        ))
        #expect(try await planning.currentWeek() == WeekProgress(weekNo: 3, progressPercent: 46.6, mockExam: false))
        let today = try await planning.today()
        #expect(today.weekNo == 3)
        #expect(today.orderedTasks.map(\.section) == [.reading, .listening, .speaking, .writing])
        #expect(today.orderedTasks.first?.status == .pending)
        #expect(today.vocabularyDue == 12)
    }

    @Test("Mapping drops tasks with unknown ids")
    func mappingDropsTasksWithUnknownIds() {
        #expect(PlanningMapping.task(.init(
            taskId: "not-a-uuid",
            weekId: "w",
            kind: .itemSet,
            section: .reading,
            dayIndex: 1,
            ordinal: 1,
            status: .pending,
            estimatedMinutes: 3,
            title: "t",
        )) == nil)
    }
}

/// Answers every request with one JSON body.
struct OneReply: ClientTransport {
    let json: String

    func send(_: HTTPRequest, body _: HTTPBody?, baseURL _: URL, operationID _: String) async throws
        -> (HTTPResponse, HTTPBody?) {
        var response = HTTPResponse(status: .ok)
        response.headerFields[.contentType] = "application/json"
        return (response, HTTPBody(json))
    }
}

/// Answers with an event stream sent in chunks and counts the chunks read.
final class StreamedReply: ClientTransport, @unchecked Sendable {
    private let chunks: [String]
    private let lock = NSLock()
    private var _pulled = 0

    init(chunks: [String]) {
        self.chunks = chunks
    }

    var pulled: Int {
        lock.withLock { _pulled }
    }

    func send(_: HTTPRequest, body _: HTTPBody?, baseURL _: URL, operationID _: String) async throws
        -> (HTTPResponse, HTTPBody?) {
        var response = HTTPResponse(status: .ok)
        response.headerFields[.contentType] = "text/event-stream"
        let stream = AsyncStream<HTTPBody.ByteChunk> { continuation in
            for chunk in chunks {
                continuation.yield(ArraySlice(chunk.utf8))
            }
            continuation.finish()
        }
        let counted = stream.map { [self] chunk in
            lock.withLock { _pulled += 1 }
            return chunk
        }
        return (response, HTTPBody(counted, length: .unknown, iterationBehavior: .single))
    }
}

/// Answers the calls in order with the given statuses and JSON bodies.
actor ScriptedTransport: ClientTransport {
    private var replies: [(Int, String?)]
    private(set) var authorizations: [String] = []
    private(set) var paths: [String] = []

    init(replies: [(Int, String?)]) {
        self.replies = replies
    }

    func send(_ request: HTTPRequest, body _: HTTPBody?, baseURL _: URL, operationID _: String) async throws
        -> (HTTPResponse, HTTPBody?) {
        authorizations.append(request.headerFields[.authorization] ?? "")
        paths.append(request.path ?? "")
        let (status, json) = replies.isEmpty ? (200, nil) : replies.removeFirst()
        var response = HTTPResponse(status: .init(code: status))
        response.headerFields[.contentType] = "application/json"
        return (response, json.map { HTTPBody($0) })
    }
}
