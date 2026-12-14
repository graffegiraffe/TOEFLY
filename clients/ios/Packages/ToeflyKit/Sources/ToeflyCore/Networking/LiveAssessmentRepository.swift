import AssessmentAPI
import ContentAPI
import Foundation
import OpenAPIRuntime

public struct LiveAssessmentRepository: AssessmentRepository {
    private let client: AssessmentAPI.Client
    private let makeKey: @Sendable () -> String

    public init(client: AssessmentAPI.Client, makeKey: @escaping @Sendable () -> String = {
        UUID().uuidString.lowercased()
    }) {
        self.client = client
        self.makeKey = makeKey
    }

    public func submission(weekTaskId: UUID) async throws(APIError) -> SubmissionSummary? {
        try await call {
            let output = try await client.listSubmissions(query: .init(weekTaskId: weekTaskId.lowercased, limit: 1))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            guard let row = try ok.body.json.items.first else { return nil }
            guard let id = UUID(uuidString: row.id), let type = TaskType(rawValue: row.taskType.rawValue)
            else { throw APIError.unexpected }
            return SubmissionSummary(
                id: id,
                status: SubmissionStatus(rawValue: row.status.rawValue) ?? .draft,
                taskType: type,
            )
        }
    }

    public func createSubmission(
        itemSetId: UUID,
        weekTaskId: UUID?,
        interviewSessionId: UUID?,
    ) async throws(APIError) -> Submission {
        try await call {
            let output = try await client.createSubmission(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(
                    itemSetId: itemSetId.lowercased,
                    weekTaskId: weekTaskId?.lowercased,
                    interviewSessionId: interviewSessionId?.lowercased,
                    mode: .practice,
                )),
            )
            guard case let .created(created) = output else { throw APIError.unexpected }
            return try AssessmentMapping.submission(created.body.json)
        }
    }

    public func createExamSubmission(
        itemSetId: UUID,
        examSessionId: UUID,
        idempotencyKey: String,
    ) async throws(APIError) -> Submission {
        try await call {
            let output = try await client.createSubmission(
                headers: .init(idempotencyKey: idempotencyKey),
                body: .json(.init(
                    itemSetId: itemSetId.lowercased,
                    examSessionId: examSessionId.lowercased,
                    mode: .exam,
                )),
            )
            guard case let .created(created) = output else { throw APIError.unexpected }
            return try AssessmentMapping.submission(created.body.json)
        }
    }

    public func submission(id: UUID) async throws(APIError) -> Submission {
        try await call {
            let output = try await client.getSubmission(path: .init(submissionId: id.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try AssessmentMapping.submission(ok.body.json)
        }
    }

    public func saveDraft(
        submissionId: UUID,
        text: String,
        elapsedSeconds: Int,
        version: Int,
    ) async throws(APIError) -> Int {
        try await call {
            let output = try await client.saveDraft(
                path: .init(submissionId: submissionId.lowercased),
                headers: .init(ifMatch: ETag.header(version)),
                body: .json(.init(text: text, elapsedSeconds: max(0, elapsedSeconds))),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return ETag.version(ok.headers.eTag) ?? version + 1
        }
    }

    public func attachRecording(
        submissionId: UUID,
        itemId: UUID,
        recordingId: UUID,
        version: Int,
    ) async throws(APIError) -> Int {
        try await call {
            let output = try await client.attachRecording(
                path: .init(submissionId: submissionId.lowercased, itemId: itemId.lowercased),
                headers: .init(ifMatch: ETag.header(version)),
                body: .json(.init(recordingId: recordingId.lowercased)),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return ETag.version(ok.headers.eTag) ?? version + 1
        }
    }

    public func submit(submissionId: UUID, idempotencyKey: String) async throws(APIError) -> Submission {
        try await call {
            let output = try await client.submitSubmission(
                path: .init(submissionId: submissionId.lowercased),
                headers: .init(idempotencyKey: idempotencyKey),
            )
            guard case let .accepted(accepted) = output else { throw APIError.unexpected }
            return try AssessmentMapping.submission(accepted.body.json)
        }
    }

    public func createVersion(submissionId: UUID, idempotencyKey: String) async throws(APIError) {
        try await call {
            let output = try await client.createVersion(
                path: .init(submissionId: submissionId.lowercased),
                headers: .init(idempotencyKey: idempotencyKey),
            )
            guard case .created = output else { throw APIError.unexpected }
        }
    }

    /// Reads one stream to the end of the check. The stream opens with the current status and reports progress: a
    /// return on those left the stream open (URLSession cancels it only when the next chunk arrives, the server polls
    /// for it up to 120 s) and the next round opened another one every 3 s.
    public func nextEvaluationEvent(submissionId: UUID) async throws(APIError) {
        try await call {
            let output = try await client.streamSubmissionEvents(path: .init(submissionId: submissionId.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            for try await event in try ok.body.textEventStream.asDecodedServerSentEvents()
                where Self.endsCheck(event.event, data: event.data) {
                return
            }
        }
    }

    static func endsCheck(_ name: String?, data: String?) -> Bool {
        switch name {
        case "evaluation.completed", "evaluation.deferred":
            return true
        case "evaluation.status":
            struct Status: Decodable { let status: String }
            guard let data, let status = try? JSONDecoder().decode(Status.self, from: Data(data.utf8)) else {
                return false
            }
            return SubmissionStatus(rawValue: status.status)?.isChecking != true
        default:
            return false
        }
    }
}

public struct LiveContentRepository: ContentRepository {
    private let client: ContentAPI.Client

    public init(client: ContentAPI.Client) {
        self.client = client
    }

    public func openItemSet(id: UUID) async throws(APIError) -> OpenItemSet {
        try await call {
            let output = try await client.getItemSet(path: .init(itemSetId: id.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            let dto = try ok.body.json
            guard let type = TaskType(rawValue: dto.taskType.rawValue) else { throw APIError.unexpected }
            let payload = try JSONEncoder().encode(dto.payload)
            return ItemSetPayload.parse(id: id, taskType: type, topic: dto.topic, payload: payload)
        }
    }
}

/// Strong ETags are the aggregate version in quotes (docs/05-api-contracts.md §2.7).
enum ETag {
    static func header(_ version: Int) -> String {
        "\"\(version)\""
    }

    static func version(_ header: String?) -> Int? {
        header.flatMap { Int($0.trimmingCharacters(in: CharacterSet(charactersIn: "\"W/"))) }
    }
}

extension UUID {
    /// The services write UUIDs in lower case.
    var lowercased: String {
        uuidString.lowercased()
    }
}

enum AssessmentMapping {
    typealias Schemas = AssessmentAPI.Components.Schemas

    static func submission(_ dto: Schemas.Submission) throws -> Submission {
        guard let id = UUID(uuidString: dto.id), let itemSetId = UUID(uuidString: dto.itemSetId),
              let type = TaskType(rawValue: dto.taskType.rawValue) else { throw APIError.unexpected }
        return Submission(
            id: id,
            itemSetId: itemSetId,
            taskType: type,
            isExam: dto.mode == .exam,
            weekTaskId: dto.weekTaskId.flatMap(UUID.init(uuidString:)),
            status: SubmissionStatus(rawValue: dto.status.rawValue) ?? .draft,
            currentVersionNo: dto.currentVersionNo,
            version: dto.version,
            timeLimitSeconds: dto.timeLimitSeconds,
            versions: dto.versions.map(version).sorted { $0.versionNo < $1.versionNo },
        )
    }

    static func version(_ dto: Schemas.SubmissionVersion) -> SubmissionVersion {
        SubmissionVersion(
            versionNo: dto.versionNo,
            status: SubmissionStatus(rawValue: dto.status.rawValue) ?? .draft,
            text: dto.text,
            wordCount: dto.wordCount,
            activeSeconds: dto.activeSeconds,
            overtimeSeconds: dto.overtimeSeconds,
            submittedAt: dto.submittedAt,
            evaluation: dto.evaluation.map(evaluation),
            tutorEvaluation: dto.tutorEvaluation.map(evaluation),
            effectiveScore: dto.effectiveScore,
            scoreDelta: dto.scoreDelta,
        )
    }

    static func evaluation(_ dto: Schemas.Evaluation) -> Evaluation {
        Evaluation(
            id: dto.id,
            versionNo: dto.versionNo,
            byTutor: dto.evaluator == .tutor,
            finalScore: dto.finalScore,
            criteria: dto.criteria.map { CriterionScore(criterion: $0.criterion, level: $0.level, note: $0.note) },
            strengths: dto.strengths,
            priorities: dto.priorities,
            annotations: dto.annotations.map { note in
                InlineAnnotation(
                    id: note.id,
                    start: note.start,
                    end: note.end,
                    anchorQuote: note.anchorQuote,
                    category: MistakeCategory(rawValue: note.category.rawValue) ?? .grammar,
                    message: note.message,
                    suggestion: note.suggestion,
                    unitTitle: note.unitTitle,
                    status: AnnotationStatus(rawValue: note.status.rawValue) ?? .open,
                )
            },
        )
    }
}
