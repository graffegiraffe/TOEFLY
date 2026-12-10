import Foundation
import MockexamAPI
import OpenAPIRuntime
import PracticeAPI

public struct LiveMockExamRepository: MockExamRepository {
    private typealias Schemas = MockexamAPI.Components.Schemas

    private let client: MockexamAPI.Client
    private let makeKey: @Sendable () -> String

    public init(
        client: MockexamAPI.Client,
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.client = client
        self.makeKey = makeKey
    }

    public func start(kind: ExamKind, weekTaskId: UUID?) async throws(APIError) -> ExamStart {
        do {
            let output = try await client.startExamSession(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(
                    kind: kind == .diagnostic ? .diagnostic : .mockExam,
                    weekTaskId: weekTaskId?.lowercased,
                )),
            )
            guard case let .created(created) = output else { throw APIError.unexpected }
            return try .started(MockExamMapping.session(created.body.json))
        } catch {
            // INV-EXM-05: one session at a time; the server names the one that runs.
            if let problem = ProblemError.of(error), problem.code == ExamProblem.sessionActive.rawValue,
               let id = problem.extensions["sessionId"].flatMap(UUID.init(uuidString:)) {
                return .resumed(sessionId: id)
            }
            throw APIError.from(error)
        }
    }

    public func activeSession() async throws(APIError) -> ExamSession? {
        try await call {
            let output = try await client.listExamSessions(query: .init(status: .inProgress, limit: 1))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.items.first.map(MockExamMapping.session)
        }
    }

    public func session(id: UUID) async throws(APIError) -> ExamSession {
        try await call {
            let output = try await client.getExamSession(path: .init(sessionId: id.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try MockExamMapping.session(ok.body.json)
        }
    }

    public func currentModule(sessionId: UUID) async throws(APIError) -> ExamModule? {
        do {
            let output = try await client.getCurrentExamModule(path: .init(sessionId: sessionId.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try MockExamMapping.module(ok.body.json)
        } catch {
            if ProblemError.of(error)?.status == 409 {
                return nil
            }
            throw APIError.from(error)
        }
    }

    public func recordAnswer(
        _ answer: Answer,
        itemId: UUID,
        moduleId: UUID,
        sessionId: UUID,
    ) async throws(APIError) -> ExamProblem? {
        do {
            let output = try await client.recordExamModuleAnswer(
                path: .init(sessionId: sessionId.lowercased, moduleId: moduleId.lowercased, itemId: itemId.lowercased),
                body: .json(.init(answer: MockExamMapping.answer(answer))),
            )
            guard case .ok = output else { throw APIError.unexpected }
            return nil
        } catch {
            if let gone = Self.gone(error) {
                return gone
            }
            throw APIError.from(error)
        }
    }

    public func submitModule(
        sessionId: UUID,
        moduleId: UUID,
        idempotencyKey: String,
        submissionIds: [UUID],
        speakingSkipped: Bool,
    ) async throws(APIError) -> ExamHandIn {
        do {
            let output = try await client.submitExamModule(
                path: .init(sessionId: sessionId.lowercased, moduleId: moduleId.lowercased),
                headers: .init(idempotencyKey: idempotencyKey),
                body: .json(.init(
                    submissionIds: submissionIds.isEmpty ? nil : submissionIds.map(\.lowercased),
                    speakingSkipped: speakingSkipped ? true : nil,
                )),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            let transition = try ok.body.json
            return try .transition(ExamTransition(
                session: MockExamMapping.session(transition.session),
                nextModule: transition.nextModule.map(MockExamMapping.module),
            ))
        } catch {
            if let gone = Self.gone(error) {
                return .gone(gone)
            }
            throw APIError.from(error)
        }
    }

    public func abandon(sessionId: UUID) async throws(APIError) {
        try await call {
            let output = try await client.abandonExamSession(path: .init(sessionId: sessionId.lowercased))
            guard case .ok = output else { throw APIError.unexpected }
        }
    }

    public func result(sessionId: UUID) async throws(APIError) -> ExamResult? {
        do {
            let output = try await client.getExamResult(path: .init(sessionId: sessionId.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try MockExamMapping.result(ok.body.json)
        } catch {
            if ProblemError.of(error)?.status == 409 {
                return nil
            }
            throw APIError.from(error)
        }
    }

    public func results(kind: ExamKind?) async throws(APIError) -> [ExamResult] {
        try await call {
            let apiKind = kind.map { $0 == .diagnostic ? Schemas.ExamKind.diagnostic : .mockExam }
            let output = try await client.listExamResults(query: .init(kind: apiKind, limit: 20))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.items.map(MockExamMapping.result)
        }
    }

    /// `409` of a module that is no longer current (docs/05-api-contracts.md §6.9).
    private static func gone(_ error: any Error) -> ExamProblem? {
        guard let problem = ProblemError.of(error), problem.status == 409,
              let code = problem.code.flatMap(ExamProblem.init(rawValue:)), code.moduleGone else { return nil }
        return code
    }
}

enum MockExamMapping {
    typealias Schemas = MockexamAPI.Components.Schemas

    static func session(_ dto: Schemas.ExamSession) throws -> ExamSession {
        guard let id = UUID(uuidString: dto.sessionId) else { throw APIError.unexpected }
        return ExamSession(
            id: id,
            kind: ExamKind(rawValue: dto.kind.rawValue) ?? .mockExam,
            status: ExamSessionStatus(rawValue: dto.status.rawValue) ?? .inProgress,
            weekTaskId: dto.weekTaskId.flatMap(UUID.init(uuidString:)),
            startedAt: dto.startedAt,
            completedAt: dto.completedAt,
            currentModuleId: dto.currentModuleId.flatMap(UUID.init(uuidString:)),
            currentSection: dto.currentSection.flatMap { ExamSection(rawValue: $0.rawValue) },
            modules: dto.modules.compactMap { module in
                guard let id = UUID(uuidString: module.moduleId),
                      let section = ExamSection(rawValue: module.section.rawValue) else { return nil }
                return ExamModuleSummary(
                    id: id,
                    section: section,
                    stage: ExamModuleStage(rawValue: module.stage.rawValue) ?? .linear,
                    status: ExamModuleStatus(rawValue: module.status.rawValue) ?? .pending,
                    timeLimitSeconds: module.timeLimitSeconds,
                )
            },
        )
    }

    static func module(_ dto: Schemas.ExamModule) throws -> ExamModule {
        guard let id = UUID(uuidString: dto.moduleId), let sessionId = UUID(uuidString: dto.sessionId),
              let section = ExamSection(rawValue: dto.section.rawValue) else { throw APIError.unexpected }
        return try ExamModule(
            id: id,
            sessionId: sessionId,
            section: section,
            stage: ExamModuleStage(rawValue: dto.stage.rawValue) ?? .linear,
            timeLimitSeconds: dto.timeLimitSeconds,
            deadlineAt: dto.deadlineAt,
            serverTime: dto.serverTime,
            attempts: dto.attempts.map { try ExamAttempt(attempt: attempt($0.attempt)) },
            productions: dto.productions.compactMap { production in
                guard let itemSetId = UUID(uuidString: production.itemSetId),
                      let type = TaskType(rawValue: production.taskType.rawValue) else { return nil }
                return ExamProduction(
                    itemSetId: itemSetId,
                    taskType: type,
                    itemOrdinals: production.itemOrdinals,
                    submissionId: production.submissionId.flatMap(UUID.init(uuidString:)),
                )
            },
        )
    }

    static func result(_ dto: Schemas.ExamResult) throws -> ExamResult {
        guard let id = UUID(uuidString: dto.sessionId) else { throw APIError.unexpected }
        return ExamResult(
            sessionId: id,
            kind: ExamKind(rawValue: dto.kind.rawValue) ?? .mockExam,
            status: ExamSessionStatus(rawValue: dto.status.rawValue) ?? .awaitingEvaluation,
            provisional: dto.provisional,
            sections: dto.sections.compactMap { section in
                ExamSection(rawValue: section.section.rawValue).map {
                    SectionResult(
                        section: $0,
                        status: SectionResultStatus(rawValue: section.status.rawValue) ?? .pending,
                        band: section.band,
                        cefr: section.cefr.flatMap { $0.rawValue.isEmpty ? nil : $0.rawValue },
                        rawScore: section.rawScore,
                        maxScore: section.maxScore,
                        level: section.level.flatMap { ExamModuleLevel(rawValue: $0.rawValue) },
                    )
                }
            },
            overall: dto.overall,
            cefr: dto.cefr.flatMap { $0.rawValue.isEmpty ? nil : $0.rawValue },
            comparable: dto.comparable0to120,
            startedAt: dto.startedAt,
            completedAt: dto.completedAt,
        )
    }

    /// The `EXAM` attempt in the form `Attempt` of practice-service, read as the Practice player reads it.
    static func attempt(_ payload: Schemas.ExamAttempt.AttemptPayload) throws -> PracticeAttempt {
        let data = try JSONEncoder().encode(payload)
        return try PracticeMapping.attempt(makeDecoder().decode(
            PracticeAPI.Components.Schemas.Attempt.self,
            from: data,
        ))
    }

    /// The answer in the form `AnswerValue` of practice-service.
    static func answer(_ answer: Answer) -> Schemas.ExamAnswerRequest.AnswerPayload {
        let value = PracticeMapping.value(answer)
        guard let data = try? JSONEncoder().encode(value),
              let payload = try? JSONDecoder().decode(Schemas.ExamAnswerRequest.AnswerPayload.self, from: data)
        else { return .init() }
        return payload
    }

    /// RFC 3339 times with or without fractions of a second, as the services write them.
    static func makeDecoder() -> JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            let text = try decoder.singleValueContainer().decode(String.self)
            if let date = Timestamp.date(from: text) {
                return date
            }
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: text))
        }
        return decoder
    }
}
