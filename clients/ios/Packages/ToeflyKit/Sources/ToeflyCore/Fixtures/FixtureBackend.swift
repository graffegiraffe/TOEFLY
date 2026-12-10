import Foundation
import HTTPTypes
import OpenAPIRuntime

/// Starting state of the in-memory backend used by UI tests, previews and the `-fixtures` launch argument.
public enum FixtureScenario: String, Sendable, CaseIterable {
    /// A student who has just signed up: the onboarding starts at the goal (EP-02).
    case newStudent = "new-student"
    /// The onboarding is half done: the goal and the exam date are saved (AC-02.04.2).
    case midOnboarding = "mid-onboarding"
    /// The onboarding is done, the plan is not built yet (AC-02.04.4).
    case onboarded
    /// Week 3 of the plan with tasks for today (US-05.02).
    case withPlan = "with-plan"
    /// Week 3 with a task of yesterday still open: Today shows the Overdue group (AC-04.04.1).
    case behind
    /// Week 3 with a mock exam left in Listening three minutes ago: the runner opens by itself (AC-12.02.4).
    case examInProgress = "exam-in-progress"
    /// The tutor Anna Kowalska with two students and a draft week waiting for her (phase 12e). Like every account she
    /// also has the realm's default role STUDENT and never did the onboarding.
    case tutor
}

/// The profile-service and planning-service operations the app calls, answered from memory through the generated
/// clients, so the fixtures exercise the same decoding as the real API.
public actor FixtureBackend {
    var profile: [String: Any]
    var onboarding: [String: Any]
    var consents: [String: Bool] = [:]
    private var hasPlan: Bool
    var study: FixtureStudy
    private var open = FixtureOpenTasks()
    private var exam: FixtureExam
    private var vocabulary: FixtureVocabulary
    var classroom: FixtureClassroom
    var billing: FixtureBilling
    /// Versions, the export and the deletion of Settings (phase 12e).
    var account = FixtureAccount()
    /// The feed, the channels and the push devices (phase 12e).
    var notifications: FixtureNotifications
    /// Week 4 of Maria waits for the tutor until she approves it (AC-23.02.2).
    var draftApproved = false
    var isTutor: Bool {
        (profile["roles"] as? [String])?.contains("TUTOR") == true
    }

    let now: @Sendable () -> Date
    public private(set) var savedRequests: [String] = []

    /// Heartbeats the time tracker sent, in order (AC-16.01.1).
    public var heartbeats: [(state: String, delta: Int)] {
        study.heartbeats
    }

    /// `now` is the clock of the exam deadlines (the device clock in the app, a test clock in unit tests).
    public init(scenario: FixtureScenario, now: @escaping @Sendable () -> Date = Date.init) {
        let completed = scenario != .newStudent && scenario != .midOnboarding && scenario != .tutor
        self.now = now
        classroom = FixtureClassroom(now: now)
        notifications = FixtureNotifications(tutor: scenario == .tutor, now: now())
        billing = FixtureBilling(
            tutor: scenario == .tutor,
            userId: scenario == .tutor ? FixtureClassroom.tutorId : Self.userId,
            now: now,
        )
        profile = scenario == .tutor ? Self.tutorProfile : [
            "id": Self.userId,
            "email": "maria.petrova@example.com",
            "displayName": "Maria Petrova",
            "roles": ["STUDENT"],
            "onboardingStatus": completed ? "COMPLETED" : (scenario == .midOnboarding ? "IN_PROGRESS" : "NOT_STARTED"),
            "createdAt": "2026-11-01T09:30:00Z",
        ]
        onboarding = [
            "status": completed ? "COMPLETED" : "NOT_STARTED",
            "nextStep": "GOAL",
            "filledSteps": [String](),
            "minutesPerDay": 60,
            "preferredStudyTime": "19:00",
            "timezone": "Europe/Minsk",
            "explanationLanguage": "en",
        ]
        hasPlan = scenario == .withPlan || scenario == .behind || scenario == .examInProgress
        exam = FixtureExam(scenario: scenario, now: now)
        vocabulary = FixtureVocabulary(now: now)
        study = FixtureStudy(behind: scenario == .behind)
        if scenario == .midOnboarding {
            onboarding["status"] = "IN_PROGRESS"
            onboarding["overallTarget"] = 5.0
            onboarding["examBooked"] = false
            onboarding["filledSteps"] = ["GOAL", "EXAM_DATE"]
            onboarding["nextStep"] = "SCHEDULE"
        }
        if completed {
            onboarding["overallTarget"] = 5.0
            onboarding["examBooked"] = false
            onboarding["filledSteps"] = ["GOAL", "EXAM_DATE", "SCHEDULE", "EXPLANATION_LANGUAGE"]
            onboarding.removeValue(forKey: "nextStep")
            onboarding["minutesPerDay"] = 45
        }
    }

    /// The recordings of the seeded Listen and Repeat submission, as the device stored them (phase 12c).
    public nonisolated static var seededSpeakingResponses: [UUID: [(itemId: UUID, recordingId: UUID)]] {
        guard let id = UUID(uuidString: FixtureOpenTasks.seededSubmissionId) else { return [:] }
        return [id: FixtureOpenTasks.seededResponses]
    }

    /// Status, body, content type and ETag of one operation.
    func respondData(operationID: String, path: String, body: Data?, ifMatch: String?) -> FixtureReply {
        if let reply = respondOpenTask(operationID: operationID, path: path, body: body, ifMatch: ifMatch) {
            return reply
        }
        let (status, json) = respond(operationID: operationID, path: path, body: body)
        return FixtureReply(status: status, json: json)
    }

    /// The request of an operation of phase 12c: its JSON body, its path parts and its query.
    struct OpenTaskRequest {
        let json: [String: Any]
        let parts: [String]
        let components: URLComponents?
        let ifMatch: String?

        /// The path part after `name`: `after("submissions")` of `/submissions/{id}/…` is the id.
        func after(_ name: String) -> String {
            parts.firstIndex(of: name).flatMap { parts.indices.contains($0 + 1) ? parts[$0 + 1] : nil } ?? ""
        }

        func query(_ name: String) -> String? {
            components?.queryItems?.first { $0.name == name }?.value
        }
    }

    /// assessment-service, speech-service, content-service and tutor-agent-service (phase 12c).
    private func respondOpenTask(operationID: String, path: String, body: Data?, ifMatch: String?) -> FixtureReply? {
        let components = URLComponents(string: path)
        let request = OpenTaskRequest(
            json: body.flatMap { try? JSONSerialization.jsonObject(with: $0) } as? [String: Any] ?? [:],
            parts: (components?.path ?? path).split(separator: "/").map(String.init),
            components: components,
            ifMatch: ifMatch,
        )
        let reply = respondAssessment(operationID, request) ?? respondTutor(operationID, request)
            ?? respondExam(operationID, request) ?? respondVocabulary(operationID, request)
            ?? respondClassroom(operationID, request) ?? respondTutorPlanning(operationID, request)
            ?? respondBilling(operationID, request) ?? respondAccount(operationID, request)
            ?? respondNotifications(operationID, request)
        guard var reply, reply.status >= 400, reply.body == nil else { return reply }
        reply.body = try? JSONSerialization.data(withJSONObject: problem(reply.status, "Request failed"))
        return reply
    }

    private func respondAssessment(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        let submissionId = request.after("submissions")
        let recordingId = request.after("recordings")
        switch operationID {
        case "listSubmissions":
            return FixtureReply(open.listSubmissions(
                weekTaskId: request.query("weekTaskId"),
                studentId: request.query("studentId"),
            ))
        case "createSubmission": return FixtureReply(open.createSubmission(request.json))
        case "getSubmission": return FixtureReply(open.submission(submissionId))
        case "saveDraft": return open.saveDraft(submissionId, ifMatch: request.ifMatch, body: request.json)
        case "attachRecording":
            return open.attachRecording(
                submissionId,
                itemId: request.after("responses"),
                ifMatch: request.ifMatch,
                body: request.json,
            )
        case "submitSubmission":
            let (result, taskId) = open.submit(submissionId)
            if result.0 == 202, let taskId {
                study.complete(taskId: taskId)
            }
            return FixtureReply(result)
        case "createVersion": return FixtureReply(open.createVersion(submissionId))
        case "streamSubmissionEvents":
            let (status, text) = open.evaluationEvents(submissionId)
            return FixtureReply(status: status, text: text)
        case "createRecording": return FixtureReply(open.createRecording(request.json))
        case "completeRecordingUpload", "getRecording": return FixtureReply(open.recording(recordingId))
        case "getLatestTranscription": return FixtureReply(open.transcription(recordingId))
        case "getLatestPronunciationAssessment": return FixtureReply(open.pronunciation(recordingId))
        default: return nil
        }
    }

    private func respondTutor(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        let threadId = request.after("chat-threads")
        switch operationID {
        case "getItemSet": return FixtureReply(open.itemSet(request.after("item-sets")))
        case "listChatThreads": return FixtureReply(open.listThreads())
        case "createChatThread": return FixtureReply(open.createThread(request.json))
        case "patchChatThread": return FixtureReply(open.patchThread(threadId, body: request.json))
        case "listChatMessages": return FixtureReply(open.messages(threadId))
        case "sendChatMessage":
            let (status, text) = open.send(threadId, body: request.json)
            return FixtureReply(status: status, text: text)
        case "resumeChatStream":
            let (status, text) = open.resume(request.after("messages"))
            return FixtureReply(status: status, text: text)
        case "stopChatStream": return FixtureReply(status: 204, json: nil)
        case "listWeeklyReviews": return FixtureReply(open.weeklyReviews(weekId: request.query("weekId")))
        case "startInterviewSession": return FixtureReply(open.startInterview(request.json))
        default: return nil
        }
    }

    /// mockexam-service (phase 12d).
    private func respondExam(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        let sessionId = request.after("exam-sessions")
        let moduleId = request.after("modules")
        switch operationID {
        case "startExamSession": return FixtureReply(exam.start(request.json))
        case "listExamSessions": return FixtureReply(exam.list(status: request.query("status")))
        case "getExamSession": return FixtureReply(exam.session(sessionId))
        case "getCurrentExamModule": return FixtureReply(exam.currentModule(sessionId))
        case "recordExamModuleAnswer":
            return FixtureReply(exam.answer(
                sessionId,
                moduleId: moduleId,
                itemId: request.after("answers"),
                body: request.json,
            ))
        case "submitExamModule": return FixtureReply(exam.submit(sessionId, moduleId: moduleId, body: request.json))
        case "abandonExamSession": return FixtureReply(exam.abandon(sessionId))
        case "getExamResult": return FixtureReply(exam.result(sessionId))
        case "listExamResults": return FixtureReply(exam.results(kind: request.query("kind")))
        default: return nil
        }
    }

    /// vocabulary-service (phase 12d).
    private func respondVocabulary(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        switch operationID {
        case "lookupWord": FixtureReply(vocabulary.lookup(term: request.query("term")))
        case "addVocabularyEntry": FixtureReply(vocabulary.add(request.json))
        case "addVocabularyEntries": FixtureReply(vocabulary.addAll(request.json))
        case "listVocabularyEntries": FixtureReply(vocabulary.list { request.query($0) })
        case "getVocabularyEntry": FixtureReply(vocabulary.get(request.after("vocabulary-entries")))
        case "updateVocabularyEntry":
            vocabulary.update(request.after("vocabulary-entries"), ifMatch: request.ifMatch, body: request.json)
        case "deleteVocabularyEntry": FixtureReply(vocabulary.delete(request.after("vocabulary-entries")))
        case "listDueReviewCards": FixtureReply(vocabulary.due())
        case "startReviewSession": FixtureReply(vocabulary.startSession())
        case "getReviewSession": FixtureReply(vocabulary.session(request.after("review-sessions")))
        case "reviewCard": FixtureReply(vocabulary.grade(cardId: request.after("review-cards"), body: request.json))
        case "completeReviewSession": FixtureReply(vocabulary.complete(request.after("review-sessions")))
        case "listWordSets": FixtureReply(vocabulary.wordSets())
        case "getWordSet": FixtureReply(vocabulary.wordSet(request.after("word-sets")))
        case "enrollWordSet": FixtureReply(vocabulary.enroll(request.after("word-sets")))
        case "suggestWords": FixtureReply(vocabulary.suggestions())
        default: nil
        }
    }

    private func respond(operationID: String, path fullPath: String, body: Data?) -> (Int, Any?) {
        let json = body.flatMap { try? JSONSerialization.jsonObject(with: $0) } as? [String: Any] ?? [:]
        let components = URLComponents(string: fullPath)
        let path = components?.path ?? fullPath
        let parts = path.split(separator: "/").map(String.init)
        var query: [String: String] = [:]
        for item in components?.queryItems ?? [] {
            query[item.name] = item.value
        }
        if let response = respondStudy(operationID: operationID, parts: parts, query: query, json: json) {
            return response
        }
        switch operationID {
        case "getMe":
            return (200, profile)
        case "getOnboarding":
            return (200, onboarding)
        case "saveOnboarding":
            savedRequests.append(operationID)
            return saveOnboarding(json)
        case "listConsents":
            return (200, ["items": consents.map { Self.consent($0.key, granted: $0.value) }])
        case "recordConsent":
            let type = path.split(separator: "/").last.map(String.init) ?? ""
            let granted = json["granted"] as? Bool ?? false
            consents[type] = granted
            savedRequests.append("recordConsent:\(type)=\(granted)")
            return (200, Self.consent(type, granted: granted))
        case "getStudyGoal":
            return studyGoal()
        case "getCurrentStudyPlan", "listCurrentPlanWeeks":
            guard hasPlan else { return (404, problem(404, "No study plan yet")) }
            return operationID == "getCurrentStudyPlan" ? (200, Self.plan) : (200, ["items": (1 ... 8).map(week)])
        case "getToday":
            return (200, today())
        default:
            return (404, problem(404, "No fixture for \(operationID)"))
        }
    }

    /// planning-service weeks and practice-service attempts (phase 12b).
    private func respondStudy(
        operationID: String,
        parts: [String],
        query: [String: String],
        json: [String: Any],
    ) -> (Int, Any?)? {
        // /api/v1/attempts/{attemptId}/answers/{itemId}
        let attemptId = parts.firstIndex(of: "attempts")
            .flatMap { parts.indices.contains($0 + 1) ? parts[$0 + 1] : nil }
        let itemId = parts.last ?? ""
        switch operationID {
        case "getWeek":
            if parts.last == Self.draftWeekId {
                return (200, draftWeek())
            }
            // The tutor reads Maria's weeks too (phase 12e).
            guard hasPlan || isTutor, parts.last == FixtureStudy.weekId else {
                return (404, problem(404, "Week not found"))
            }
            return (200, study.week())
        case "startAttempt":
            return study.startAttempt(json)
        case "listAttempts":
            return study.listAttempts(query: query)
        case "getAttempt":
            return study.attempt(attemptId ?? "")
        case "recordAnswer":
            return study.recordAnswer(attemptId: attemptId ?? "", itemId: itemId, body: json)
        case "clearAnswer":
            return study.clearAnswer(attemptId: attemptId ?? "", itemId: itemId)
        case "sendAttemptHeartbeat":
            return study.heartbeat(attemptId: attemptId ?? "", body: json)
        case "submitAttempt":
            return study.submit(attemptId: attemptId ?? "", body: json)
        case "getAttemptReview":
            return study.review(attemptId ?? "")
        default:
            return nil
        }
    }

    static let userId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a2e01"

    private static var plan: [String: Any] {
        [
            "planId": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a2e02", "userId": userId, "examDate": NSNull(),
            "weeksCount": 8, "minutesPerDay": 45, "studyDays": [1, 2, 3, 4, 5, 6, 7], "startDate": "2026-11-02",
            "currentWeekNo": 3, "createdAt": "2026-11-01T09:30:00Z", "version": 1,
        ]
    }

    private static func consent(_ type: String, granted: Bool) -> [String: Any] {
        [
            "consentType": type,
            "granted": granted,
            "policyVersion": "2026-11",
            "source": "IOS",
            "recordedAt": "2026-11-01T09:30:00Z",
        ]
    }

    private func studyGoal() -> (Int, Any?) {
        guard onboarding["status"] as? String == "COMPLETED" else { return (404, problem(404, "Not found")) }
        return (200, [
            "overallTarget": onboarding["overallTarget"] ?? 4.5,
            "examBooked": onboarding["examBooked"] ?? false,
            "minutesPerDay": onboarding["minutesPerDay"] ?? 60,
            "revision": 1,
        ])
    }

    func week(_ number: Int) -> [String: Any] {
        let status: String = number < 3 ? "COMPLETED" : (number == 3 ? "IN_PROGRESS" : "DRAFT")
        let progress: Double = number < 3 ? (number == 1 ? 100 : 86) : (number == 3 ? study.progressPercent : 0)
        var week: [String: Any] = ["weekNo": number, "status": status, "progressPercent": progress]
        week["weekId"] = String(format: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a3%03d", number)
        let start = Calendar(identifier: .gregorian).date(
            byAdding: .day,
            value: (number - 1) * 7,
            to: LocalDateFormat.date(from: "2026-11-02", timeZone: .gmt) ?? Date(),
        ) ?? Date()
        week["startDate"] = LocalDateFormat.string(from: start, timeZone: .gmt)
        week["endDate"] = LocalDateFormat.string(from: start.addingTimeInterval(6 * 86400), timeZone: .gmt)
        week["mockExam"] = number == 4 || number == 8
        // Week 8 needs Pro on Student Free: its card opens the paywall (phase 12e).
        week["locked"] = number == 8 && billing.isFree
        return week
    }

    private func saveOnboarding(_ request: [String: Any]) -> (Int, Any?) {
        for key in [
            "overallTarget",
            "sectionTargets",
            "examBooked",
            "examDate",
            "minutesPerDay",
            "preferredStudyTime",
            "timezone",
            "explanationLanguage",
        ] {
            if let value = request[key] {
                onboarding[key] = value
            }
        }
        if request["examBooked"] as? Bool == false {
            onboarding.removeValue(forKey: "examDate")
        }
        // A step is filled once one of its fields is saved.
        let stepFields: [(String, [String])] = [
            ("GOAL", ["overallTarget", "sectionTargets"]),
            ("EXAM_DATE", ["examBooked"]),
            ("SCHEDULE", ["minutesPerDay"]),
            ("EXPLANATION_LANGUAGE", ["explanationLanguage"]),
        ]
        var filled = Set(onboarding["filledSteps"] as? [String] ?? [])
        for (step, fields) in stepFields where fields.contains(where: { request[$0] != nil }) {
            filled.insert(step)
        }
        let order = ["GOAL", "EXAM_DATE", "SCHEDULE", "EXPLANATION_LANGUAGE"]
        onboarding["filledSteps"] = order.filter(filled.contains)
        if let next = order.first(where: { !filled.contains($0) }) {
            onboarding["nextStep"] = next
        } else {
            onboarding.removeValue(forKey: "nextStep")
        }
        if request["complete"] as? Bool == true {
            guard filled.count == order.count else { return (422, problem(422, "Fill every step first")) }
            onboarding["status"] = "COMPLETED"
            profile["onboardingStatus"] = "COMPLETED"
        } else if onboarding["status"] as? String == "NOT_STARTED" {
            onboarding["status"] = "IN_PROGRESS"
            profile["onboardingStatus"] = "IN_PROGRESS"
        }
        return (200, onboarding)
    }

    private func today() -> [String: Any] {
        guard hasPlan else {
            return [
                "date": "2026-11-19",
                "overdue": [Any](),
                "today": [Any](),
                "vocabularyReview": ["dueCount": 0],
                "waitingForTutor": false,
                "estimatedMinutes": 0,
                "doneMinutes": 0,
            ]
        }
        return study.today()
    }

    private func problem(_ status: Int, _ title: String) -> [String: Any] {
        [
            "type": "https://toefly.app/problems/not-found",
            "title": title,
            "status": status,
            "code": "not-found",
            "traceId": "fixture-trace",
        ]
    }
}

/// `ClientTransport` over `FixtureBackend`; the generated clients cannot tell it from `URLSessionTransport`.
public struct FixtureTransport: ClientTransport {
    public let backend: FixtureBackend

    public init(backend: FixtureBackend) {
        self.backend = backend
    }

    public func send(
        _ request: HTTPRequest,
        body: HTTPBody?,
        baseURL _: URL,
        operationID: String,
    ) async throws -> (HTTPResponse, HTTPBody?) {
        var data: Data?
        if let body {
            data = try await Data(collecting: body, upTo: 4 * 1024 * 1024)
        }
        let reply = await backend.respondData(
            operationID: operationID,
            path: request.path ?? "",
            body: data,
            ifMatch: request.headerFields[.ifMatch],
        )
        var response = HTTPResponse(status: .init(code: reply.status))
        response.headerFields[.contentType] = reply.status >= 400 ? "application/problem+json" : reply.contentType
        if let etag = reply.etag {
            response.headerFields[.eTag] = etag
        }
        return (response, reply.body.map { HTTPBody($0) })
    }
}

/// One answer of the in-memory backend: JSON, or an SSE stream for the chat and the check of a submission.
struct FixtureReply {
    var status: Int
    var body: Data?
    var contentType: String
    var etag: String?

    init(_ result: (Int, Any?)) {
        self.init(status: result.0, json: result.1)
    }

    init(status: Int, json: Any?, etag: String? = nil) {
        self.status = status
        body = json.flatMap { try? JSONSerialization.data(withJSONObject: $0) }
        contentType = "application/json"
        self.etag = etag
    }

    init(status: Int, text: String) {
        self.status = status
        body = Data(text.utf8)
        contentType = status >= 400 ? "application/problem+json" : "text/event-stream"
    }
}
