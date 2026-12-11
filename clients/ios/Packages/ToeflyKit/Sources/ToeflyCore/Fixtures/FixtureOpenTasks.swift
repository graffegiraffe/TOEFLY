import Foundation
#if canImport(FoundationNetworking)
    import FoundationNetworking
#endif

/// Writing and Speaking submissions, recordings and the AI tutor of the in-memory backend (phase 12c). The check is
/// simulated: a submission handed in is evaluated by the next read of its check stream, with comments bound to the
/// text the student wrote. Nothing here calls a model.
struct FixtureOpenTasks {
    struct Version {
        var number: Int
        var status = "DRAFT"
        var text = ""
        var activeSeconds = 0
        var submittedAt: String?
        var evaluation: [String: Any]?
        var scoreDelta: Double?
    }

    struct Submission {
        var id: String
        var set: ItemSet
        var weekTaskId: String?
        var versions: [Version]
        var version = 1
        /// itemId → recordingId of a Speaking draft.
        var responses: [String: String] = [:]

        var current: Version {
            versions[versions.count - 1]
        }
    }

    struct Recording {
        var id: String
        var text: String
        var assessed = false
    }

    struct Thread {
        var id: String
        var title: String
        var language = "EN"
        var messages: [[String: Any]] = []
    }

    var submissions: [String: Submission] = [:]
    private(set) var recordings: [String: Recording] = [:]
    private var threads: [Thread]
    /// New ids start above the seeded ones (…7001, …8001–8007, …9001–9102).
    private var counter = 200

    static let listenAndRepeatTaskId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a4005"
    static let seededSubmissionId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a7001"
    /// An Email of Maria, checked and commented by her tutor (the tutor workspace of phase 12e).
    static let seededWritingId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a7002"
    static let weekTwoId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a3002"

    /// The recordings of the seeded Listen and Repeat submission, kept on the device like the web keeps them.
    static var seededResponses: [(itemId: UUID, recordingId: UUID)] {
        let items = ItemSet.all.first { $0.taskType == "LISTEN_AND_REPEAT" }?.items ?? []
        return items.enumerated().compactMap { index, item in
            guard let itemId = (item["itemId"] as? String).flatMap(UUID.init(uuidString:)),
                  let recordingId = UUID(uuidString: seededRecordingId(index)) else { return nil }
            return (itemId, recordingId)
        }
    }

    private static func seededRecordingId(_ index: Int) -> String {
        String(format: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a8%03d", index + 1)
    }

    init() {
        threads = [Thread(
            id: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a9001",
            title: "Present perfect or past simple?",
            messages: [
                Self.message(
                    "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a9101",
                    role: "USER",
                    text: "When do I use the present perfect?",
                ),
                Self.message(
                    "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a9102",
                    role: "ASSISTANT",
                    text: "Use it when the time is not finished or not said: *I have finished the report.* "
                        + "With a finished time, like **yesterday**, use the past simple.",
                ),
            ],
        )]
        seedListenAndRepeat()
        seedWriting()
    }

    private mutating func seedListenAndRepeat() {
        guard let set = ItemSet.all.first(where: { $0.taskType == "LISTEN_AND_REPEAT" }) else { return }
        var submission = Submission(
            id: Self.seededSubmissionId,
            set: set,
            weekTaskId: Self.listenAndRepeatTaskId,
            versions: [Version(number: 1)],
        )
        for (index, item) in set.items.enumerated() {
            let id = Self.seededRecordingId(index)
            recordings[id] = Recording(id: id, text: item["text"] as? String ?? "", assessed: true)
            if let itemId = item["itemId"] as? String {
                submission.responses[itemId] = id
            }
        }
        submission.versions[0].status = "EVALUATED"
        submission.versions[0].submittedAt = "2026-11-16T18:10:00Z"
        submission.versions[0].evaluation = speakingEvaluation(set, versionNo: 1)
        submissions[submission.id] = submission
    }

    private mutating func newId(_ prefix: String) -> String {
        defer { counter += 1 }
        return String(format: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a\(prefix)%03d", counter)
    }

    // MARK: assessment-service

    /// The submissions of a week task; with `studentId` (the tutor) the Writing work of that student, which in the
    /// fixtures is Maria's.
    func listSubmissions(weekTaskId: String?, studentId: String? = nil) -> (Int, Any?) {
        let writing = ["WRITE_EMAIL", "WRITE_ACADEMIC_DISCUSSION"]
        let rows = submissions.values
            .filter { weekTaskId == nil || $0.weekTaskId == weekTaskId }
            .filter { studentId == nil || (studentId == FixtureClassroom.mariaId && writing.contains($0.set.taskType)) }
            .sorted { $0.id > $1.id }
            .map { submission in
                [
                    "id": submission.id, "itemSetId": submission.set.id, "taskType": submission.set.taskType,
                    "mode": "PRACTICE", "weekTaskId": submission.weekTaskId ?? NSNull(),
                    "status": submission.current.status, "currentVersionNo": submission.current.number,
                    "latestScore": submission.current.evaluation?["finalScore"] ?? NSNull(),
                    "createdAt": "2026-11-19T09:00:00Z",
                ] as [String: Any]
            }
        return (200, ["items": rows, "page": ["hasMore": false, "limit": 20]])
    }

    mutating func createSubmission(_ body: [String: Any]) -> (Int, Any?) {
        guard let set = ItemSet.all.first(where: { $0.id == body["itemSetId"] as? String }) else {
            return (409, nil)
        }
        let submission = Submission(
            id: newId("7"),
            set: set,
            weekTaskId: body["weekTaskId"] as? String,
            versions: [Version(number: 1)],
        )
        submissions[submission.id] = submission
        return (201, json(submission))
    }

    func submission(_ id: String) -> (Int, Any?) {
        guard let submission = submissions[id] else { return (404, nil) }
        return (200, json(submission))
    }

    mutating func saveDraft(_ id: String, ifMatch: String?, body: [String: Any]) -> FixtureReply {
        guard var submission = submissions[id] else { return FixtureReply(status: 404, json: nil) }
        guard submission.current.status == "DRAFT" else { return FixtureReply(status: 409, json: nil) }
        guard ifMatch == "\"\(submission.version)\"" else {
            return FixtureReply(status: 412, json: nil, etag: "\"\(submission.version)\"")
        }
        let last = submission.versions.count - 1
        submission.versions[last].text = body["text"] as? String ?? ""
        submission.versions[last].activeSeconds = body["elapsedSeconds"] as? Int ?? 0
        submission.version += 1
        submissions[id] = submission
        return FixtureReply(
            status: 200,
            json: versionJSON(submission.current, submission: submission),
            etag: "\"\(submission.version)\"",
        )
    }

    mutating func attachRecording(_ id: String, itemId: String, ifMatch: String?, body: [String: Any])
        -> FixtureReply {
        guard var submission = submissions[id] else { return FixtureReply(status: 404, json: nil) }
        guard submission.current.status == "DRAFT" else { return FixtureReply(status: 409, json: nil) }
        guard ifMatch == "\"\(submission.version)\"" else {
            return FixtureReply(status: 412, json: nil, etag: "\"\(submission.version)\"")
        }
        let recordingId = body["recordingId"] as? String ?? ""
        submission.responses[itemId] = recordingId
        submission.version += 1
        if let item = submission.set.items.first(where: { $0["itemId"] as? String == itemId }) {
            recordings[recordingId]?.text = item["text"] as? String ?? ""
        }
        submissions[id] = submission
        let ordinal = submission.set.items.firstIndex { $0["itemId"] as? String == itemId }.map { $0 + 1 } ?? 1
        return FixtureReply(
            status: 200,
            json: ["itemId": itemId, "itemOrdinal": ordinal, "recordingId": recordingId],
            etag: "\"\(submission.version)\"",
        )
    }

    /// Also returns the week task to mark done (planning consumes the submission event).
    mutating func submit(_ id: String) -> (result: (Int, Any?), weekTaskId: String?) {
        guard var submission = submissions[id] else { return ((404, nil), nil) }
        let last = submission.versions.count - 1
        if submission.current.status == "DRAFT" {
            if submission.set.taskType.hasPrefix("WRITE"), submission.current.text.isEmpty {
                return ((409, nil), nil)
            }
            submission.versions[last].status = "EVALUATING"
            submission.versions[last].submittedAt = "2026-11-19T10:00:00Z"
            submission.version += 1
            submissions[id] = submission
        }
        return ((202, json(submission)), submission.weekTaskId)
    }

    mutating func createVersion(_ id: String) -> (Int, Any?) {
        guard var submission = submissions[id] else { return (404, nil) }
        let current = submission.current
        guard current.status == "EVALUATED", submission.versions.count < 3 else { return (409, nil) }
        submission.versions.append(Version(number: current.number + 1, text: current.text))
        submission.version += 1
        submissions[id] = submission
        return (201, versionJSON(submission.current, submission: submission))
    }

    /// The check of every submission in `EVALUATING` finishes; the stream reports it.
    mutating func evaluationEvents(_ id: String) -> (Int, String) {
        guard var submission = submissions[id] else { return (404, "") }
        let last = submission.versions.count - 1
        if submission.current.status == "EVALUATING" {
            let previous = last > 0 ? submission.versions[last - 1] : nil
            if submission.set.taskType.hasPrefix("WRITE") {
                let evaluation = writingEvaluation(submission.current, previous: previous)
                submission.versions[last].evaluation = evaluation
                if let previous, let before = previous.evaluation?["finalScore"] as? Double,
                   let after = evaluation["finalScore"] as? Double {
                    submission.versions[last].scoreDelta = after - before
                }
            } else {
                submission.versions[last].evaluation = speakingEvaluation(submission.set, versionNo: last + 1)
                for recordingId in submission.responses.values {
                    recordings[recordingId]?.assessed = true
                }
            }
            submission.versions[last].status = "EVALUATED"
            submission.version += 1
            submissions[id] = submission
        }
        let data = "{\"submissionId\":\"\(id)\",\"versionNo\":\(last + 1),\"status\":\"\(submission.current.status)\"}"
        return (200, "retry: 3000\n\nid: \(id):1\nevent: evaluation.completed\ndata: \(data)\n\n")
    }

    // MARK: speech-service

    mutating func createRecording(_ body: [String: Any]) -> (Int, Any?) {
        guard (body["sizeBytes"] as? Int ?? 0) <= 2 * 1024 * 1024 else { return (413, nil) }
        let id = newId("8")
        recordings[id] = Recording(id: id, text: "")
        return (201, [
            "recordingId": id,
            "uploadUrl": "https://storage.toefly.test/recordings/\(id).wav",
            "uploadHeaders": ["Content-Type": "audio/wav"],
            "expiresAt": "2026-11-19T10:05:00Z",
        ])
    }

    func recording(_ id: String) -> (Int, Any?) {
        guard recordings[id] != nil else { return (404, nil) }
        let clip = Bundle.module.url(forResource: "response-1", withExtension: "m4a", subdirectory: "Audio")
        return (200, [
            "recordingId": id, "status": "UPLOADED", "contentType": "audio/wav", "sizeBytes": 320_044,
            "durationMs": 10000, "audioUrl": clip.map { $0.absoluteString as Any } ?? NSNull(), "audioDeleted": false,
            "createdAt": "2026-11-19T10:00:00Z", "expiresAt": "2027-02-17T10:00:00Z",
        ])
    }

    func transcription(_ id: String) -> (Int, Any?) {
        guard let recording = recordings[id], recording.assessed else { return (404, nil) }
        let words = recording.text.split(separator: " ").enumerated().map { index, word in
            ["w": String(word), "startMs": index * 400, "endMs": index * 400 + 350] as [String: Any]
        }
        return (200, [
            "recordingId": id, "available": true, "text": recording.text, "words": words,
            "durationMs": max(1000, words.count * 400), "language": "en", "fallback": false,
        ])
    }

    /// Every fourth word is weak on /θ/, every third fair; the rest is good.
    func pronunciation(_ id: String) -> (Int, Any?) {
        guard let recording = recordings[id], recording.assessed else { return (404, nil) }
        let words = recording.text.split(separator: " ").enumerated().map { index, word in
            let accuracy: Double = index % 4 == 3 ? 54 : (index % 3 == 2 ? 72 : 92)
            let phonemes: [[String: Any]] = accuracy < 60
                ? [["ipa": "θ", "score": 41.0], ["ipa": "ɪ", "score": 80.0]]
                : [["ipa": "ə", "score": accuracy]]
            return [
                "word": String(word).trimmingCharacters(in: .punctuationCharacters), "accuracy": accuracy,
                "errorType": "None", "offsetMs": index * 400, "durationMs": 350, "phonemes": phonemes,
            ] as [String: Any]
        }
        return (200, [
            "recordingId": id, "mode": "SCRIPTED", "status": "ASSESSED", "quotaExhausted": false,
            "referenceText": recording.text, "accuracy": 84.0, "fluency": 78.0, "completeness": 100.0,
            "prosody": 71.0, "pronScore": 80.0, "recognizedText": recording.text, "words": words,
        ])
    }

    // MARK: content-service

    func itemSet(_ id: String) -> (Int, Any?) {
        guard let set = ItemSet.all.first(where: { $0.id == id }),
              let url = Bundle.module.url(forResource: set.taskType, withExtension: "json", subdirectory: "ItemSets"),
              let data = try? Data(contentsOf: url),
              let raw = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return (404, nil) }
        return (200, [
            "id": set.id, "version": 1, "taskType": set.taskType, "section": set.section.map { $0 as Any } ?? NSNull(),
            "examFormat": "TOEFL_2026", "topic": set.topic, "itemCount": set.items.count,
            "estimatedMinutes": Double(set.normSeconds) / 60, "status": "APPROVED",
            "source": ["code": "TOEFLY", "title": "Toefly Tutor", "attribution": "TOEFLY", "legacy": false],
            "payload": ItemSet.withAudio(raw["payload"]) ?? [:],
        ])
    }
}

extension FixtureOpenTasks {
    // MARK: tutor-agent-service

    func listThreads() -> (Int, Any?) {
        (200, ["items": threads.reversed().map(threadJSON), "page": ["hasMore": false, "limit": 20]])
    }

    mutating func createThread(_: [String: Any]) -> (Int, Any?) {
        let thread = Thread(id: newId("9"), title: "New chat")
        threads.append(thread)
        return (201, threadJSON(thread))
    }

    mutating func patchThread(_ id: String, body: [String: Any]) -> (Int, Any?) {
        guard let index = threads.firstIndex(where: { $0.id == id }) else { return (404, nil) }
        threads[index].language = body["language"] as? String ?? threads[index].language
        return (200, threadJSON(threads[index]))
    }

    func messages(_ id: String) -> (Int, Any?) {
        guard let thread = threads.first(where: { $0.id == id }) else { return (404, nil) }
        return (200, ["items": thread.messages, "page": ["hasMore": false, "limit": 100]])
    }

    /// A Socratic answer: a hint and a question before the rule (AC-17.02.1), streamed word by word.
    mutating func send(_ threadId: String, body: [String: Any]) -> (Int, String) {
        guard let index = threads.firstIndex(where: { $0.id == threadId }) else { return (404, "") }
        let text = body["text"] as? String ?? ""
        let messageId = newId("9")
        let answer = threads[index].language == "RU"
            ? "Сначала подумай сам: какое слово в предложении говорит, когда это было? "
            + "If the time is finished, like *yesterday*, use the **past simple**: I missed the meeting."
            : "Good question. Before I explain, look at your sentence again: which word tells you when it happened? "
            + "If the time is finished, like *yesterday*, use the **past simple**: I missed the meeting."
        if threads[index].title == "New chat" {
            threads[index].title = String(text.prefix(40))
        }
        threads[index].messages.append(Self.message(newId("9"), role: "USER", text: text))
        threads[index].messages.append(Self.message(messageId, role: "ASSISTANT", text: answer))
        var events = ["retry: 3000\n", "id: 1\nevent: meta\ndata: {\"messageId\":\"\(messageId)\"}\n"]
        let tool = "\"name\":\"getLearnerModel\",\"label\":\"Looked at your recent mistakes\""
        events.append("id: 2\nevent: tool\ndata: {\(tool),\"status\":\"started\"}\n")
        events.append("id: 3\nevent: tool\ndata: {\(tool),\"status\":\"finished\"}\n")
        let pieces = answer.split(separator: " ", omittingEmptySubsequences: false)
        for (offset, piece) in pieces.enumerated() {
            let token = offset == pieces.count - 1 ? String(piece) : piece + " "
            let escaped = token.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(
                of: "\"",
                with: "\\\"",
            )
            events.append("id: \(offset + 4)\nevent: token\ndata: {\"t\":\"\(escaped)\"}\n")
        }
        events.append("id: \(pieces.count + 4)\nevent: done\ndata: {\"messageId\":\"\(messageId)\"}\n")
        return (200, events.joined(separator: "\n") + "\n")
    }

    func resume(_ messageId: String) -> (Int, String) {
        (200, "id: 999\nevent: done\ndata: {\"messageId\":\"\(messageId)\"}\n\n")
    }

    /// Week 2 has its review; the current week is not closed yet.
    func weeklyReviews(weekId: String?) -> (Int, Any?) {
        guard weekId == nil || weekId == Self.weekTwoId else {
            return (200, ["items": [Any](), "page": ["hasMore": false, "limit": 1]])
        }
        return (200, ["items": [Self.weekTwoReview], "page": ["hasMore": false, "limit": 1]])
    }

    func startInterview(_ body: [String: Any]) -> (Int, Any?) {
        guard let set = ItemSet.all.first(where: { $0.id == body["itemSetId"] as? String }),
              set.taskType == "TAKE_AN_INTERVIEW" else { return (422, nil) }
        let scenarioAudio = (set.stimulus["scenarioAudio"] as? [String: Any])?["url"] as? String ?? ""
        let kinds = ["PERSONAL_EXPERIENCE", "PREFERENCE", "FUTURE_OPINION", "ABSTRACT_OPINION"]
        return (201, [
            "sessionId": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a9501", "itemSetId": set.id,
            "scenario": ["text": set.stimulus["scenario"] as? String ?? "", "audioUrl": scenarioAudio],
            "interviewer": ["name": "Dr. Lee", "voice": "en-US-JennyNeural"],
            "questions": set.items.enumerated().map { index, item in
                [
                    "ordinal": index + 1, "kind": kinds[index % 4],
                    "audioUrl": (item["audio"] as? [String: Any])?["url"] as? String ?? "",
                    "responseSeconds": item["responseSeconds"] as? Int ?? 45,
                ] as [String: Any]
            },
            "timeline": ["prepSec": 0, "beepBeforeRecord": true, "autoAdvance": true, "allowReplay": false],
            "createdAt": "2026-11-19T10:00:00Z",
        ])
    }
}

extension FixtureOpenTasks {
    // MARK: JSON

    private func json(_ submission: Submission) -> [String: Any] {
        [
            "id": submission.id, "userId": FixtureStudy.userId, "itemSetId": submission.set.id, "itemSetVersion": 1,
            "taskType": submission.set.taskType, "mode": "PRACTICE",
            "weekTaskId": submission.weekTaskId ?? NSNull(), "status": submission.current.status,
            "currentVersionNo": submission.current.number, "version": submission.version,
            "createdAt": "2026-11-19T09:00:00Z",
            "timeLimitSeconds": submission.set.taskType == "WRITE_EMAIL" ? 420 : 600,
            "versions": submission.versions.map { versionJSON($0, submission: submission) },
        ]
    }

    private func versionJSON(_ version: Version, submission _: Submission) -> [String: Any] {
        let words = version.text.split(whereSeparator: \.isWhitespace).count
        let score = version.evaluation?["finalScore"] as? Double
        return [
            "versionNo": version.number, "status": version.status, "text": version.text, "wordCount": words,
            "activeSeconds": version.activeSeconds, "overtimeSeconds": 0,
            "submittedAt": version.submittedAt ?? NSNull(), "countsForEstimate": version.number == 1,
            "evaluation": version.evaluation ?? NSNull(), "tutorEvaluation": NSNull(),
            "effectiveScore": score ?? NSNull(), "scoreDelta": version.scoreDelta ?? NSNull(),
        ]
    }

    /// Comments on what the student wrote: the first "I + base verb" gets a grammar note, a long text a coherence
    /// note; the comments of the previous version are fixed or still there.
    func writingEvaluation(_ version: Version, previous: Version?) -> [String: Any] {
        var annotations: [[String: Any]] = []
        let text = version.text as NSString
        let miss = text.range(of: "I miss the")
        if miss.location != NSNotFound {
            var grammar = annotation(
                "GRAMMAR",
                range: miss,
                message: "The meeting was yesterday, so use the past simple.",
            )
            grammar["anchorQuote"] = "I miss the"
            grammar["suggestion"] = "I missed the"
            grammar["unitTitle"] = "Round-Up Unit 4: Past simple"
            annotations.append(grammar)
        }
        annotations.append(annotation(
            "COHERENCE",
            range: nil,
            message: "Answer all three points of the task in separate short paragraphs.",
        ))
        for old in previous?.evaluation?["annotations"] as? [[String: Any]] ?? [] {
            if let quote = old["anchorQuote"] as? String, !quote.isEmpty, text.range(of: quote).location == NSNotFound {
                var fixed = old
                fixed["status"] = "FIXED"
                fixed["id"] = UUID().uuidString.lowercased()
                annotations.append(fixed)
            }
        }
        var result = evaluation(versionNo: version.number, score: previous == nil ? 3.5 : 4.0, rubric: "WRITE_EMAIL")
        result["criteria"] = [
            criterion("taskAchievement", 4, "All three points are there."),
            criterion("organization", 3, "Use one short paragraph per point."),
            criterion("languageRange", 3, "Try a few more linking words."),
            criterion("accuracy", previous == nil ? 3 : 4, "Check the verb forms."),
        ]
        result["strengths"] = ["You apologize politely and explain the reason."]
        result["priorities"] = ["Use the past simple for finished actions."]
        result["annotations"] = annotations
        return result
    }

    private func speakingEvaluation(_ set: ItemSet, versionNo: Int) -> [String: Any] {
        let interview = set.taskType == "TAKE_AN_INTERVIEW"
        var result = evaluation(versionNo: versionNo, score: interview ? 3.5 : 4.0, rubric: set.taskType)
        result["criteria"] = interview
            ? [
                criterion("delivery", 3, "Speak a little slower."),
                criterion("languageUse", 4, "Good range."),
                criterion("topicDevelopment", 3, "Give an example."),
            ]
            : [criterion("accuracy", 4, "Most words are right."), criterion("pronunciation", 4, "Watch the /θ/ sound.")]
        result["strengths"] = ["You repeat the sentences at a natural speed."]
        result["priorities"] = ["Practice the /θ/ sound in “the” and “three”."]
        return result
    }

    /// An AI evaluation without comments; the callers add criteria, strengths, priorities and annotations.
    private func evaluation(versionNo: Int, score: Double, rubric: String) -> [String: Any] {
        [
            "id": UUID().uuidString.lowercased(), "versionNo": versionNo, "evaluator": "AI",
            "rubricId": "\(rubric)-v1", "finalScore": score, "overallScore": Int(score),
            "criteria": [Any](), "strengths": [String](), "priorities": [String](), "annotations": [Any](),
            "needsHumanReview": false, "capsApplied": [String](), "integrityFlags": [String](), "degraded": false,
            "createdAt": "2026-11-19T10:01:00Z",
        ]
    }

    private func criterion(_ name: String, _ level: Int, _ note: String) -> [String: Any] {
        ["criterion": name, "level": level, "note": note]
    }

    /// A comment on a range of the text, or a general one without a range.
    private func annotation(_ category: String, range: NSRange?, message: String) -> [String: Any] {
        [
            "id": UUID().uuidString.lowercased(),
            "start": range.map { $0.location as Any } ?? NSNull(),
            "end": range.map { ($0.location + $0.length) as Any } ?? NSNull(),
            "anchorQuote": "", "category": category, "subcategory": "\(category).FIXTURE", "severity": "MAJOR",
            "message": message, "suggestion": NSNull(), "grammarTopic": NSNull(), "unitTitle": NSNull(),
            "status": "OPEN",
        ]
    }

    private func threadJSON(_ thread: Thread) -> [String: Any] {
        [
            "threadId": thread.id, "title": thread.title, "language": thread.language,
            "createdAt": "2026-11-18T09:00:00Z", "lastMessageAt": "2026-11-18T09:05:00Z",
            "messageCount": thread.messages.count,
        ]
    }

    private static func message(_ id: String, role: String, text: String) -> [String: Any] {
        ["messageId": id, "role": role, "text": text, "status": "COMPLETE", "createdAt": "2026-11-18T09:01:00Z"]
    }

    private static var weekTwoReview: [String: Any] {
        [
            "reviewId": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a9601", "weekId": weekTwoId, "weekNo": 2,
            "generatedAt": "2026-11-16T07:00:00Z", "language": "EN", "aiFallback": false, "lowActivity": false,
            "headline": "A steady week: Listening is up, verb forms still slip",
            "summary": "You finished 14 of 16 tasks. Your Listening sets went from 60% to 75% correct.",
            "stats": [
                "tasksTotal": 16, "tasksDone": 14, "progressPercent": 86.0, "activeMinutes": 250,
                "sections": [
                    ["section": "READING", "tasksTotal": 4, "tasksDone": 4, "minutesPlanned": 20, "minutesDone": 24],
                    ["section": "LISTENING", "tasksTotal": 4, "tasksDone": 4, "minutesPlanned": 16, "minutesDone": 18],
                    ["section": "WRITING", "tasksTotal": 4, "tasksDone": 3, "minutesPlanned": 30, "minutesDone": 25],
                    ["section": "SPEAKING", "tasksTotal": 4, "tasksDone": 3, "minutesPlanned": 16, "minutesDone": 12],
                ],
            ],
            "scores": [["taskType": "WRITE_EMAIL", "attempts": 1, "averageScore": 3.5]],
            "bandSnapshot": [
                "overall": 4.5, "reading": 4.5, "listening": 5.0, "writing": 4.0, "speaking": 4.0, "overallDelta": 0.5,
            ],
            "topMistakes": [
                [
                    "subcategory": "GRAMMAR.PAST_SIMPLE", "category": "GRAMMAR", "count": 5,
                    "pattern": "Present instead of past simple",
                    "example": ["wrong": "Yesterday I miss the bus.", "right": "Yesterday I missed the bus."],
                    "advice": "A finished time word (yesterday, last week) needs the past simple.",
                    "unitRefs": [["code": "ROUNDUP5.U4", "title": "Round-Up Unit 4: Past simple"]],
                ],
                [
                    "subcategory": "PRONUNCIATION.TH", "category": "PRONUNCIATION", "count": 3,
                    "pattern": "The /θ/ sound", "advice": "Put the tip of your tongue between your teeth.",
                    "unitRefs": [Any](),
                ],
            ],
            "strengths": ["You finished every Reading task on time.", "Your emails answer all three points."],
            "nextWeekFocus": [
                ["subcategory": "GRAMMAR.PAST_SIMPLE", "why": "It is your most frequent mistake."],
                ["subcategory": "SPEAKING.FLUENCY", "why": "Speak for at least 40 seconds in the interview."],
            ],
            "motivation": "Two more weeks like this and Listening reaches your target.",
            "tutorNote": NSNull(),
        ]
    }
}

/// The presigned PUT of the fixtures: object storage accepts every upload.
public struct FixtureUploader: HTTPDataLoading {
    public init() {}

    public func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        guard let url = request.url, let response = HTTPURLResponse(
            url: url,
            statusCode: request.httpMethod == "PUT" ? 200 : 405,
            httpVersion: "HTTP/1.1",
            headerFields: nil,
        ) else { throw URLError(.badURL) }
        return (Data(), response)
    }
}
