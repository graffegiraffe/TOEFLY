import Foundation

/// Diagnostic and mock exam sessions of mockexam-service for the in-memory backend (phase 12d). The forms are built
/// from the item sets of `Resources/ItemSets`; module deadlines follow the clock of the device, so the timer, the
/// resume and the hand-in at 0:00 behave as on the stand. Writing and Speaking go through the assessment fixtures.
struct FixtureExam {
    struct Attempt {
        var id: String
        var set: ItemSet
        var answers: [String: Any] = [:]
    }

    struct Production {
        var set: ItemSet
        var ordinals: [Int]
        var submissionId: String?
    }

    struct Module {
        var id: String
        var section: String
        var stage: String
        var level: String
        var seconds: Int
        var attempts: [Attempt]
        var productions: [Production]
        var status = "PENDING"
        var startedAt: Date?
        var deadlineAt: Date?
    }

    struct Session {
        var id: String
        var kind: String
        var status = "IN_PROGRESS"
        var weekTaskId: String?
        var startedAt: Date
        var completedAt: Date?
        var modules: [Module]
        var current = 0
        var resultReads = 0
        var speakingSkipped = false
    }

    static let userId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a2e01"
    /// The finished diagnostic of the plan (history and comparison).
    static let diagnosticId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a8001"
    /// The mock exam left in Listening (`exam-in-progress`).
    static let runningId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a8002"

    private(set) var sessions: [String: Session] = [:]
    private var order: [String] = []
    private var nextId = 10
    private let now: @Sendable () -> Date

    init(scenario: FixtureScenario, now: @escaping @Sendable () -> Date = Date.init) {
        self.now = now
        guard scenario == .withPlan || scenario == .behind || scenario == .examInProgress else { return }
        var diagnostic = makeSession(id: Self.diagnosticId, kind: "DIAGNOSTIC", weekTaskId: nil)
        diagnostic.status = "COMPLETED"
        diagnostic.startedAt = Date(timeIntervalSince1970: 1_762_074_000) // 2025-11-02 09:00 UTC
        diagnostic.completedAt = diagnostic.startedAt.addingTimeInterval(25 * 60)
        diagnostic.current = diagnostic.modules.count
        diagnostic.resultReads = 2
        insert(diagnostic)
        if scenario == .examInProgress {
            var running = makeSession(id: Self.runningId, kind: "MOCK_EXAM", weekTaskId: nil)
            running.startedAt = now().addingTimeInterval(-25 * 60)
            // Reading is handed in; Listening started three minutes ago with one answer saved.
            for index in 0 ..< 2 {
                running.modules[index].status = "SUBMITTED"
            }
            running.current = 2
            running.modules[2].status = "IN_PROGRESS"
            running.modules[2].startedAt = now().addingTimeInterval(-180)
            running.modules[2].deadlineAt = now().addingTimeInterval(Double(running.modules[2].seconds - 180))
            if let item = running.modules[2].attempts[0].set.itemIds.first {
                running.modules[2].attempts[0].answers[item] = ["type": "CHOICE", "optionIds": ["A"]]
            }
            insert(running)
        }
    }

    // MARK: Forms

    private mutating func id(_ prefix: String) -> String {
        defer { nextId += 1 }
        return String(format: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a\(prefix)%03d", nextId)
    }

    private mutating func attempt(_ type: String) -> Attempt? {
        ItemSet.all.first { $0.taskType == type }.map { Attempt(id: id("9"), set: $0) }
    }

    private func production(_ type: String, _ ordinals: [Int] = []) -> Production? {
        ItemSet.all.first { $0.taskType == type }.map { Production(set: $0, ordinals: ordinals) }
    }

    private mutating func module(
        _ section: String,
        stage: String = "LINEAR",
        level: String = "ROUTER",
        seconds: Int,
        attempts: [String] = [],
        productions: [Production?] = [],
    ) -> Module {
        Module(
            id: id("8"),
            section: section,
            stage: stage,
            level: level,
            seconds: seconds,
            attempts: attempts.compactMap { attempt($0) },
            productions: productions.compactMap(\.self),
        )
    }

    /// The diagnostic form is linear (AC-03.01.1); the mock exam routes Reading and Listening (AC-12.02.2). Both are
    /// short: one task of each kind the players draw.
    private mutating func makeSession(id: String, kind: String, weekTaskId: String?) -> Session {
        let modules: [Module] = if kind == "DIAGNOSTIC" {
            [
                module("READING", seconds: 420, attempts: ["COMPLETE_THE_WORDS", "READ_DAILY_LIFE"]),
                module("LISTENING", seconds: 360, attempts: ["LISTEN_CHOOSE_RESPONSE"]),
                module(
                    "WRITING",
                    seconds: 540,
                    attempts: ["BUILD_A_SENTENCE"],
                    productions: [production("WRITE_EMAIL")],
                ),
                module("SPEAKING", seconds: 180, productions: [production("LISTEN_AND_REPEAT", [1, 2])]),
            ]
        } else {
            [
                module("READING", stage: "ROUTER", seconds: 660, attempts: ["COMPLETE_THE_WORDS"]),
                module("READING", stage: "ADAPTIVE", level: "UPPER", seconds: 540, attempts: ["READ_DAILY_LIFE"]),
                module("LISTENING", stage: "ROUTER", seconds: 540, attempts: ["LISTEN_CHOOSE_RESPONSE"]),
                module("LISTENING", stage: "ADAPTIVE", level: "LOWER", seconds: 420, attempts: ["LISTEN_CONVERSATION"]),
                module(
                    "WRITING",
                    seconds: 1380,
                    attempts: ["BUILD_A_SENTENCE"],
                    productions: [production("WRITE_EMAIL")],
                ),
                module("SPEAKING", seconds: 480, productions: [production("LISTEN_AND_REPEAT", [1, 2])]),
            ]
        }
        return Session(id: id, kind: kind, weekTaskId: weekTaskId, startedAt: now(), modules: modules)
    }

    private mutating func insert(_ session: Session) {
        sessions[session.id] = session
        order.insert(session.id, at: 0)
    }

    // MARK: Operations

    var active: Session? {
        order.compactMap { sessions[$0] }.first { $0.status == "IN_PROGRESS" }
    }

    mutating func start(_ body: [String: Any]) -> (Int, Any?) {
        if let active {
            return (
                409,
                Self.problem(409, "EXAM_SESSION_ACTIVE", "You have an exam in progress", ["sessionId": active.id]),
            )
        }
        var session = makeSession(
            id: id("7"),
            kind: body["kind"] as? String ?? "MOCK_EXAM",
            weekTaskId: body["weekTaskId"] as? String,
        )
        open(&session.modules[0])
        insert(session)
        return (201, json(session))
    }

    func list(status: String?) -> (Int, Any?) {
        let items = order.compactMap { sessions[$0] }.filter { status == nil || $0.status == status }.map(json)
        return (200, ["items": items, "nextCursor": NSNull()])
    }

    mutating func session(_ id: String) -> (Int, Any?) {
        guard sessions[id] != nil else { return (404, nil) }
        expire(id)
        return sessions[id].map { (200, json($0)) } ?? (404, nil)
    }

    mutating func currentModule(_ id: String) -> (Int, Any?) {
        guard sessions[id] != nil else { return (404, nil) }
        expire(id)
        guard let session = sessions[id], session.status == "IN_PROGRESS",
              session.modules.indices.contains(session.current)
        else { return (409, Self.problem(409, "EXAM_SESSION_CLOSED", "The session has ended")) }
        return (200, moduleJSON(session.modules[session.current], session: session))
    }

    mutating func answer(_ id: String, moduleId: String, itemId: String, body: [String: Any]) -> (Int, Any?) {
        expire(id)
        guard var session = sessions[id], session.status == "IN_PROGRESS" else {
            return (409, Self.problem(409, "EXAM_SESSION_CLOSED", "The session has ended"))
        }
        guard session.modules.indices.contains(session.current), session.modules[session.current].id == moduleId else {
            return (409, Self.problem(409, "EXAM_MODULE_LOCKED", "This part is handed in"))
        }
        let index = session.current
        guard let attempt = session.modules[index].attempts.firstIndex(where: { $0.set.itemIds.contains(itemId) })
        else { return (404, nil) }
        session.modules[index].attempts[attempt].answers[itemId] = body["answer"]
        sessions[id] = session
        let deadline = session.modules[index].deadlineAt ?? now()
        return (
            200,
            ["itemId": itemId, "answered": true, "recordedAt": Self.time(now()), "deadlineAt": Self.time(deadline)],
        )
    }

    mutating func submit(_ id: String, moduleId: String, body: [String: Any]) -> (Int, Any?) {
        expire(id)
        guard var session = sessions[id], session.status == "IN_PROGRESS" else {
            return (409, Self.problem(409, "EXAM_SESSION_CLOSED", "The session has ended"))
        }
        guard session.modules.indices.contains(session.current), session.modules[session.current].id == moduleId else {
            return (409, Self.problem(409, "EXAM_MODULE_LOCKED", "This part is handed in"))
        }
        let index = session.current
        let ids = body["submissionIds"] as? [String] ?? []
        for (offset, production) in session.modules[index].productions.enumerated() where offset < ids.count {
            session.modules[index].productions[offset].submissionId = production.submissionId ?? ids[offset]
        }
        session.speakingSkipped = session.speakingSkipped || body["speakingSkipped"] as? Bool == true
        close(&session.modules[index])
        session.current += 1
        if session.modules.indices.contains(session.current) {
            open(&session.modules[session.current])
        } else {
            session.status = "AWAITING_EVALUATION"
            session.completedAt = now()
        }
        sessions[id] = session
        let next: Any = session.modules.indices.contains(session.current)
            ? moduleJSON(session.modules[session.current], session: session) : NSNull()
        return (200, ["session": json(session), "nextModule": next])
    }

    mutating func abandon(_ id: String) -> (Int, Any?) {
        guard var session = sessions[id] else { return (404, nil) }
        guard session.status == "IN_PROGRESS" else {
            return (409, Self.problem(409, "EXAM_SESSION_CLOSED", "The session has ended"))
        }
        session.status = "ABANDONED"
        sessions[id] = session
        return (200, json(session))
    }

    /// Reading and Listening are scored at once; Writing and Speaking come with the second read (AC-12.03.3).
    mutating func result(_ id: String) -> (Int, Any?) {
        guard var session = sessions[id] else { return (404, nil) }
        if session.status == "IN_PROGRESS" {
            return (409, Self.problem(409, "EXAM_RESULT_NOT_READY", "The exam is not handed in"))
        }
        session.resultReads += 1
        if session.resultReads >= 2, session.status == "AWAITING_EVALUATION" {
            session.status = "COMPLETED"
        }
        sessions[id] = session
        return (200, resultJSON(session))
    }

    func results(kind: String?) -> (Int, Any?) {
        let items = order.compactMap { sessions[$0] }
            .filter { $0.status == "COMPLETED" || $0.status == "AWAITING_EVALUATION" }
            .filter { kind == nil || $0.kind == kind }
            .map(resultJSON)
        return (200, ["items": items, "nextCursor": NSNull()])
    }

    // MARK: Time

    private mutating func open(_ module: inout Module) {
        module.status = "IN_PROGRESS"
        module.startedAt = now()
        module.deadlineAt = now().addingTimeInterval(Double(module.seconds))
    }

    private func close(_ module: inout Module) {
        module.status = "SUBMITTED"
    }

    /// The scheduler hands expired modules in with the accepted answers (INV-EXM-02).
    private mutating func expire(_ id: String) {
        guard var session = sessions[id] else { return }
        while session.status == "IN_PROGRESS", session.modules.indices.contains(session.current),
              let deadline = session.modules[session.current].deadlineAt, deadline <= now() {
            close(&session.modules[session.current])
            session.current += 1
            if session.modules.indices.contains(session.current) {
                open(&session.modules[session.current])
            } else {
                session.status = "AWAITING_EVALUATION"
                session.completedAt = now()
            }
        }
        sessions[id] = session
    }
}

extension FixtureExam {
    // MARK: JSON

    static func time(_ date: Date) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatter.string(from: date)
    }

    static func problem(
        _ status: Int,
        _ code: String,
        _ title: String,
        _ extra: [String: String] = [:],
    ) -> [String: Any] {
        var problem: [String: Any] = [
            "type": "https://toefly.app/problems/" + code.lowercased().replacingOccurrences(of: "_", with: "-"),
            "title": title, "status": status, "code": code, "traceId": "fixture-trace",
        ]
        for (key, value) in extra {
            problem[key] = value
        }
        return problem
    }

    func json(_ session: Session) -> [String: Any] {
        let current = session.modules.indices.contains(session.current) && session.status == "IN_PROGRESS"
            ? session.modules[session.current] : nil
        return [
            "sessionId": session.id, "userId": Self.userId, "kind": session.kind, "status": session.status,
            "weekTaskId": session.weekTaskId ?? NSNull(), "startedAt": Self.time(session.startedAt),
            "completedAt": session.completedAt.map(Self.time) ?? NSNull(),
            "currentModuleId": current?.id ?? NSNull(), "currentSection": current?.section ?? NSNull(),
            "modules": session.modules.map { module -> [String: Any] in
                [
                    "moduleId": module.id, "section": module.section, "stage": module.stage,
                    "status": module.status, "timeLimitSeconds": module.seconds,
                    "startedAt": module.startedAt.map(Self.time) ?? NSNull(),
                    "deadlineAt": module.deadlineAt.map(Self.time) ?? NSNull(),
                    "submittedAt": NSNull(),
                ]
            },
        ]
    }

    func moduleJSON(_ module: Module, session: Session) -> [String: Any] {
        [
            "moduleId": module.id, "sessionId": session.id, "kind": session.kind, "section": module.section,
            "stage": module.stage, "status": module.status, "timeLimitSeconds": module.seconds,
            "startedAt": Self.time(module.startedAt ?? now()), "deadlineAt": Self.time(module.deadlineAt ?? now()),
            "serverTime": Self.time(now()),
            "attempts": module.attempts.map { attempt -> [String: Any] in
                [
                    "attemptId": attempt.id, "itemSetId": attempt.set.id, "taskType": attempt.set.taskType,
                    "attempt": attemptJSON(attempt, session: session),
                ]
            },
            "productions": module.productions.map { production -> [String: Any] in
                [
                    "itemSetId": production.set.id, "itemSetVersion": 1, "taskType": production.set.taskType,
                    "itemOrdinals": production.ordinals, "submissionId": production.submissionId ?? NSNull(),
                ]
            },
        ]
    }

    /// The `EXAM` attempt in the form `Attempt` of practice-service, without keys.
    private func attemptJSON(_ attempt: Attempt, session: Session) -> [String: Any] {
        [
            "attemptId": attempt.id, "userId": Self.userId, "itemSetId": attempt.set.id,
            "taskType": attempt.set.taskType, "section": attempt.set.section ?? NSNull(), "mode": "EXAM",
            "status": "IN_PROGRESS", "weekTaskId": NSNull(), "startedAt": Self.time(session.startedAt),
            "estimatedSeconds": attempt.set.normSeconds, "activeSeconds": 0, "paused": false,
            "timingMultiplier": 1.0, "stimulus": ItemSet.redact(attempt.set.stimulus),
            "items": attempt.set.items.enumerated().map { index, item -> [String: Any] in
                let itemId = attempt.set.itemIds[index]
                return [
                    "itemId": itemId, "ordinal": item["ordinal"] ?? index + 1,
                    "content": attempt.set.visibleContent(item), "answer": attempt.answers[itemId] ?? NSNull(),
                ]
            },
            "version": 1,
        ]
    }

    /// Fixed bands: the diagnostic 3.5 (B1), a mock exam 4.5 (B2) with the upper Reading module.
    func resultJSON(_ session: Session) -> [String: Any] {
        let diagnostic = session.kind == "DIAGNOSTIC"
        let scored = session.status == "COMPLETED"
        let bands: [String: Double] = diagnostic
            ? ["READING": 4.0, "LISTENING": 3.5, "WRITING": 3.0, "SPEAKING": 3.5]
            : ["READING": 5.0, "LISTENING": 4.5, "WRITING": 4.0, "SPEAKING": 4.5]
        let raw: [String: (Double, Double)] = diagnostic
            ? ["READING": (14, 18), "LISTENING": (6, 9), "WRITING": (9, 15), "SPEAKING": (6, 10)]
            : ["READING": (31, 35), "LISTENING": (28, 35), "WRITING": (12, 15), "SPEAKING": (8, 10)]
        let levels = Dictionary(
            session.modules.filter { $0.stage == "ADAPTIVE" }.map { ($0.section, $0.level) },
            uniquingKeysWith: { first, _ in first },
        )
        let sections = ["READING", "LISTENING", "WRITING", "SPEAKING"].map { section -> [String: Any] in
            let skipped = section == "SPEAKING" && session.speakingSkipped
            let ready = section == "READING" || section == "LISTENING" || scored
            let band = ready && !skipped ? bands[section] : nil
            return [
                "section": section, "status": skipped ? "SKIPPED" : (band == nil ? "PENDING" : "SCORED"),
                "band": band ?? NSNull(), "cefr": band.map(Band.cefr(of:)) ?? NSNull(),
                "rawScore": band == nil ? NSNull() : raw[section]?.0 ?? NSNull(),
                "maxScore": band == nil ? NSNull() : raw[section]?.1 ?? NSNull(),
                "level": levels[section] ?? NSNull(), "timeSpentSeconds": NSNull(),
            ]
        }
        let overall: Double? = scored ? (diagnostic ? 3.5 : 4.5) : nil
        return [
            "sessionId": session.id, "kind": session.kind, "status": session.status, "provisional": !scored,
            "sections": sections, "overall": overall ?? NSNull(), "cefr": overall.map(Band.cefr(of:)) ?? NSNull(),
            "comparable0to120": overall.flatMap(Band.comparableScore(of:)) ?? NSNull(),
            "startedAt": Self.time(session.startedAt),
            "completedAt": session.completedAt.map(Self.time) ?? NSNull(),
        ]
    }
}
