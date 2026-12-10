import Foundation

/// The personal dictionary, the FSRS queue and two Collins units of vocabulary-service for the in-memory backend
/// (phase 12d). Grades move the cards with fixed steps (again 1 min, hard 10 min, good 3 days, easy 8 days) instead
/// of FSRS-5: the client only reads the state and the due time the service returns.
struct FixtureVocabulary {
    struct Entry {
        var id: String
        var cardId: String
        var lemma: String
        var data: [String: String]
        var contexts: [(sentence: String, label: String)] = []
        var origin = "TAP"
        var wordSetId: String?
        var state = "NEW"
        var due: Date
        var stability = 0.0
        var reps = 0
        var suspended = false
        var note: String?
        var version = 1
        var order: Int
    }

    struct Unit {
        var id: String
        var number: Int
        var theme: String
        var title: String
        var words: [String]
    }

    static let unitThreeId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1ab003"
    static let unitFourId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1ab004"

    static var dictionary: [String: [String]] {
        FixtureWords.dictionary
    }

    struct SessionState {
        var status = "IN_PROGRESS"
        var planned: [String]
        var graded: Set<String> = []
        var again = 0
    }

    private(set) var entries: [String: Entry] = [:]
    private var sessions: [String: SessionState] = [:]
    private var nextId = 20
    private let units = [
        Unit(id: unitThreeId, number: 3, theme: "LIFE_SCIENCE", title: "Life Science", words: FixtureWords.unitThree),
        Unit(
            id: unitFourId,
            number: 4,
            theme: "PHYSICAL_SCIENCE",
            title: "Physical Science",
            words: FixtureWords.unitFour,
        ),
    ]
    private let now: @Sendable () -> Date

    init(now: @escaping @Sendable () -> Date = Date.init) {
        self.now = now
        for (order, line) in FixtureWords.seed.split(separator: "\n").enumerated() {
            // lemma | origin | state | due in days | stability | sentence | source | unit 3
            let row = line.split(separator: "|", omittingEmptySubsequences: false).map(String.init)
            var entry = makeEntry(row[0], order: order)
            entry.origin = row[1]
            entry.state = row[2]
            entry.due = now().addingTimeInterval((Double(row[3]) ?? 0) * 86400)
            entry.stability = Double(row[4]) ?? 0
            entry.reps = row[2] == "NEW" ? 0 : 3
            entry.contexts = [(sentence: row[5], label: row[6])]
            entry.wordSetId = row[7] == "3" ? Self.unitThreeId : nil
            entries[entry.id] = entry
        }
    }

    private mutating func id(_ prefix: String) -> String {
        defer { nextId += 1 }
        return String(format: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a\(prefix)%03d", nextId)
    }

    private mutating func makeEntry(_ lemma: String, order: Int) -> Entry {
        let row = Self.dictionary[lemma] ?? []
        var data: [String: String] = [:]
        for (index, key) in ["partOfSpeech", "definitionEn", "exampleEn", "translationRu", "ipa"].enumerated()
            where index < row.count {
            data[key] = row[index]
        }
        return Entry(id: id("c"), cardId: id("d"), lemma: lemma, data: data, due: now(), order: order)
    }

    private func entry(lemma: String) -> Entry? {
        entries.values.first { $0.lemma == lemma }
    }

    private static func lemma(_ term: String) -> String {
        term.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    private var endOfDay: Date {
        Calendar(identifier: .gregorian).startOfDay(for: now()).addingTimeInterval(86400)
    }

    private func isDue(_ entry: Entry) -> Bool {
        !entry.suspended && entry.due < endOfDay
    }

    // MARK: Operations

    func lookup(term: String?) -> (Int, Any?) {
        let lemma = Self.lemma(term ?? "")
        guard !lemma.isEmpty else { return (400, nil) }
        let known = Self.dictionary[lemma] != nil
        var data: [String: Any] = [:]
        for (index, key) in ["partOfSpeech", "definitionEn", "exampleEn", "translationRu", "ipa"].enumerated() {
            data[key] = Self.dictionary[lemma].flatMap { index < $0.count ? $0[index] : nil } ?? NSNull()
        }
        return (200, [
            "lemma": lemma, "data": data, "available": known,
            "entryId": entry(lemma: lemma)?.id ?? NSNull(), "pronunciationAvailable": false,
        ])
    }

    mutating func add(_ body: [String: Any]) -> (Int, Any?) {
        let lemma = Self.lemma(body["term"] as? String ?? "")
        guard !lemma.isEmpty else { return (400, nil) }
        let source = body["sourceRef"] as? [String: Any]
        let label = source?["label"] as? String ?? "Your words"
        let context = body["context"] as? String
        if var existing = entry(lemma: lemma) {
            if let context, existing.contexts.count < 5 {
                existing.contexts.append((context, label))
                existing.version += 1
                entries[existing.id] = existing
            }
            var json = entryJSON(existing)
            json["alreadyInDictionary"] = true
            return (200, json)
        }
        var entry = makeEntry(lemma, order: entries.count)
        entry.origin = body["origin"] as? String ?? "TAP"
        entry.contexts = context.map { [($0, label)] } ?? []
        entries[entry.id] = entry
        var json = entryJSON(entry)
        json["alreadyInDictionary"] = false
        return (201, json)
    }

    mutating func addAll(_ body: [String: Any]) -> (Int, Any?) {
        var added = 0
        var already = 0
        var items: [Any] = []
        for word in body["words"] as? [[String: Any]] ?? [] {
            var request = word
            request["sourceRef"] = body["sourceRef"]
            request["origin"] = "KEY_WORDS"
            let (status, json) = add(request)
            if status == 201 {
                added += 1
            } else {
                already += 1
            }
            items.append(json ?? NSNull())
        }
        return (200, ["added": added, "alreadyInDictionary": already, "items": items])
    }

    func list(query: (String) -> String?) -> (Int, Any?) {
        let text = query("q").map(Self.lemma)
        let items = entries.values
            .filter { text == nil || text?.isEmpty == true || $0.lemma.contains(text ?? "") }
            .filter { query("status") == nil || status($0) == query("status") }
            .filter { query("origin") == nil || $0.origin == query("origin") }
            .filter { query("wordSetId") == nil || $0.wordSetId == query("wordSetId") }
            .filter { query("due") != "true" || isDue($0) }
            .sorted { $0.order > $1.order }
        return (200, [
            "items": items.map(entryJSON), "page": ["hasMore": false, "limit": 100, "nextCursor": NSNull()],
            "total": items.count,
        ])
    }

    func get(_ id: String) -> (Int, Any?) {
        entries[id].map { (200, entryJSON($0)) } ?? (404, nil)
    }

    mutating func update(_ id: String, ifMatch: String?, body: [String: Any]) -> FixtureReply {
        guard var entry = entries[id] else { return FixtureReply(status: 404, json: nil) }
        guard let ifMatch else { return FixtureReply(status: 428, json: nil) }
        guard ifMatch == "\"\(entry.version)\"" else { return FixtureReply(status: 412, json: nil) }
        if let translation = body["translationRu"] as? String {
            entry.data["translationRu"] = translation.isEmpty ? nil : translation
        }
        if let note = body["note"] as? String {
            entry.note = note.isEmpty ? nil : note
        }
        if let suspended = body["suspended"] as? Bool {
            entry.suspended = suspended
        }
        entry.version += 1
        entries[id] = entry
        return FixtureReply(status: 200, json: entryJSON(entry), etag: "\"\(entry.version)\"")
    }

    mutating func delete(_ id: String) -> (Int, Any?) {
        entries.removeValue(forKey: id) == nil ? (404, nil) : (204, nil)
    }

    private var dueEntries: [Entry] {
        entries.values.filter(isDue).sorted { ($0.due, $0.order) < ($1.due, $1.order) }
    }

    func due() -> (Int, Any?) {
        let due = dueEntries
        return (200, [
            "localDate": LocalDateFormat.string(from: now()), "timezone": "Europe/Minsk",
            "dueCount": due.filter { $0.state != "NEW" }.count, "newCount": due.filter { $0.state == "NEW" }.count,
            "dueTomorrow": 3, "items": due.map(cardJSON),
        ])
    }

    mutating func startSession() -> (Int, Any?) {
        let id = id("e")
        let planned = dueEntries.map(\.id)
        sessions[id] = SessionState(planned: planned)
        return (201, sessionJSON(id))
    }

    func session(_ id: String) -> (Int, Any?) {
        sessions[id] == nil ? (404, nil) : (200, sessionJSON(id))
    }

    /// The fixed steps of the fixtures; `RELEARNING` after a lapse of a learned card.
    mutating func grade(cardId: String, body: [String: Any]) -> (Int, Any?) {
        guard var entry = entries.values.first(where: { $0.cardId == cardId }),
              let sessionId = body["reviewSessionId"] as? String, var session = sessions[sessionId] else {
            return (404, nil)
        }
        guard session.status == "IN_PROGRESS" else { return (409, nil) }
        if entry.suspended {
            return (409, nil)
        }
        let rating = body["rating"] as? String ?? "GOOD"
        let learned = entry.state == "REVIEW"
        switch rating {
        case "AGAIN":
            entry.state = learned ? "RELEARNING" : "LEARNING"
            entry.due = now().addingTimeInterval(60)
            session.again += 1
        case "HARD":
            entry.state = learned ? "REVIEW" : "LEARNING"
            entry.due = now().addingTimeInterval(learned ? 86400 : 600)
        case "EASY":
            entry.state = "REVIEW"
            entry.stability = max(entry.stability, 8)
            entry.due = now().addingTimeInterval(8 * 86400)
        default:
            entry.state = "REVIEW"
            entry.stability = max(entry.stability, 3)
            entry.due = now().addingTimeInterval(3 * 86400)
        }
        entry.reps += 1
        entries[entry.id] = entry
        session.graded.insert(entry.id)
        sessions[sessionId] = session
        return (200, cardJSON(entry))
    }

    mutating func complete(_ id: String) -> (Int, Any?) {
        guard var session = sessions[id] else { return (404, nil) }
        session.status = "COMPLETED"
        sessions[id] = session
        return (200, sessionJSON(id))
    }

    func wordSets() -> (Int, Any?) {
        (200, ["items": units.map(unitJSON)])
    }

    func wordSet(_ id: String) -> (Int, Any?) {
        guard let unit = units.first(where: { $0.id == id }) else { return (404, nil) }
        var json = unitJSON(unit)
        json["words"] = unit.words.map { lemma -> [String: Any] in
            let row = Self.dictionary[lemma] ?? ["noun", lemma, "", "", ""]
            return [
                "lemma": lemma, "partOfSpeech": row[0], "definitionEn": row[1], "exampleEn": row[2], "ipa": row[4],
            ]
        }
        return (200, json)
    }

    mutating func enroll(_ id: String) -> (Int, Any?) {
        guard let unit = units.first(where: { $0.id == id }) else { return (404, nil) }
        var added = 0
        for lemma in unit.words where entry(lemma: lemma) == nil {
            var entry = makeEntry(lemma, order: entries.count)
            entry.origin = "COLLINS_UNIT"
            entry.wordSetId = unit.id
            entry.contexts = [(
                (Self.dictionary[lemma] ?? [])[safe: 2] ?? lemma,
                "Collins Vocabulary Unit \(unit.number)",
            )]
            entries[entry.id] = entry
            added += 1
        }
        return (200, ["wordSetId": unit.id, "added": added, "alreadyInDictionary": unit.words.count - added])
    }

    /// The key words of any text of the fixtures (AC-15.02.1).
    func suggestions() -> (Int, Any?) {
        let words = ["absorb", "dense", "mitigate", "sustain", "fluctuate"]
        return (200, ["items": words.map { lemma -> [String: Any] in
            let row = Self.dictionary[lemma] ?? []
            return [
                "lemma": lemma, "partOfSpeech": row[safe: 0] ?? NSNull(), "definitionEn": row[safe: 1] ?? NSNull(),
                "sentence": row[safe: 2] ?? NSNull(),
            ]
        }])
    }
}

extension FixtureVocabulary {
    // MARK: JSON

    private func status(_ entry: Entry) -> String {
        switch entry.state {
        case "NEW": "NEW"
        case "LEARNING", "RELEARNING": "LEARNING"
        default: entry.stability >= 90 ? "MASTERED" : "REVIEW"
        }
    }

    private func summaryJSON(_ entry: Entry) -> [String: Any] {
        [
            "id": entry.cardId, "state": entry.state, "due": FixtureExam.time(entry.due), "stability": entry.stability,
            "difficulty": 5.0, "reps": entry.reps, "lapses": 0, "lastReviewAt": NSNull(), "suspended": entry.suspended,
        ]
    }

    private func dataJSON(_ entry: Entry) -> [String: Any] {
        var data: [String: Any] = [:]
        for key in ["partOfSpeech", "definitionEn", "exampleEn", "translationRu", "ipa"] {
            data[key] = entry.data[key] ?? NSNull()
        }
        return data
    }

    func entryJSON(_ entry: Entry) -> [String: Any] {
        [
            "id": entry.id, "lemma": entry.lemma, "data": dataJSON(entry), "note": entry.note ?? NSNull(),
            "contexts": entry.contexts
                .map { ["sentence": $0.sentence, "itemSetId": NSNull(), "sourceLabel": $0.label] },
            "origin": entry.origin, "wordSetId": entry.wordSetId ?? NSNull(), "enriched": !entry.data.isEmpty,
            "status": status(entry), "card": summaryJSON(entry), "createdAt": "2026-11-10T09:00:00Z",
            "updatedAt": "2026-11-10T09:00:00Z", "version": entry.version,
        ]
    }

    /// The format turns with the reps of the card (AC-15.03.2).
    func cardJSON(_ entry: Entry) -> [String: Any] {
        let formats = ["WORD_TO_DEFINITION", "DEFINITION_TO_WORD", "CLOZE"]
        let format = entry.lemma == "habitat" ? "CLOZE" : formats[(entry.order + entry.reps) % 2]
        return [
            "id": entry.cardId, "entryId": entry.id, "lemma": entry.lemma, "data": dataJSON(entry),
            "contextSentence": entry.contexts.last?.sentence ?? entry.data["exampleEn"] ?? NSNull(), "format": format,
            "status": status(entry), "card": summaryJSON(entry),
            "intervals": ["again": 60, "hard": entry.state == "REVIEW" ? 86400 : 600, "good": 259_200, "easy": 691_200],
        ]
    }

    private func sessionJSON(_ id: String) -> [String: Any] {
        guard let session = sessions[id] else { return [:] }
        let completed = session.status == "COMPLETED"
        return [
            "id": id, "weekTaskId": NSNull(), "status": session.status,
            "localDate": LocalDateFormat.string(from: now()), "timezone": "Europe/Minsk",
            "planned": session.planned.count, "reviewed": session.graded.count, "againCount": session.again,
            "newIntroduced": 0, "activeSeconds": 0, "startedAt": FixtureExam.time(now()),
            "completedAt": completed ? FixtureExam.time(now()) : NSNull(),
            "dueRemaining": completed ? 0 : NSNull(), "dueTomorrow": completed ? 3 : NSNull(),
            "nextDueInSeconds": completed ? 21600 : NSNull(),
            "cards": completed ? [] : session.planned.compactMap { entries[$0] }.map(cardJSON),
        ]
    }

    private func unitJSON(_ unit: Unit) -> [String: Any] {
        let mine = entries.values.filter { unit.words.contains($0.lemma) }
        return [
            "id": unit.id, "unitNo": unit.number, "theme": unit.theme, "title": unit.title,
            "wordsTotal": unit.words.count, "inDictionary": mine.count,
            "learned": mine.filter { status($0) == "REVIEW" || status($0) == "MASTERED" }.count,
            "sourceLabel": "Collins Vocabulary Unit \(unit.number)",
        ]
    }
}

extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}

/// The words of the vocabulary fixtures.
enum FixtureWords {
    /// lemma | part of speech | definition | example | Russian | IPA
    private static let table = """
    sustain|verb|to keep something going over time|Cities need parks to sustain cool air.|поддерживать|/səˈsteɪn/
    abundant|adjective|existing in large quantities|Fish are abundant near the reef.|обильный|/əˈbʌndənt/
    decline|verb|to become smaller, fewer or less|Coral cover declined after the heat wave.|снижаться|/dɪˈklaɪn/
    habitat|noun|the natural home of an animal or a plant|The reef is a habitat for fish.|среда обитания|/ˈhæbɪtæt/
    organism|noun|a living thing|Every organism on the reef needs the coral.|организм|/ˈɔːɡənɪzəm/
    fluctuate|verb|to change often in amount or level|Temperatures fluctuate at night.|колебаться|/ˈflʌktʃueɪt/
    adapt|verb|to change to suit new conditions|Some corals adapt to warmer water.|приспосабливаться|/əˈdæpt/
    species|noun|a group of living things of the same kind|The reef has hundreds of fish species.|вид|/ˈspiːʃiːz/
    ecosystem|noun|the living things of an area and their home|A reef is a fragile ecosystem.|экосистема|/ˈiːkəʊsɪstəm/
    energy|noun|the power that makes things work or move|The sun gives the city energy.|энергия|/ˈenədʒi/
    friction|noun|the force that slows things that rub|Friction heats the brakes.|трение|/ˈfrɪkʃn/
    velocity|noun|the speed of something in one direction|The velocity of the wind rose at night.|скорость|/vəˈlɒsəti/
    absorb|verb|to take in heat, light or liquid|Dark roofs absorb more heat.|поглощать|/əbˈzɔːb/
    dense|adjective|with many things close together|Dense neighbourhoods stay warm at night.|плотный|/dens/
    mitigate|verb|to make something less harmful|Trees mitigate the heat of the streets.|смягчать|/ˈmɪtɪɡeɪt/
    """

    static let dictionary: [String: [String]] = Dictionary(
        table.split(separator: "\n").map { line in
            let row = line.split(separator: "|").map(String.init)
            return (row[0], Array(row.dropFirst()))
        },
        uniquingKeysWith: { first, _ in first },
    )

    /// lemma | origin | state | due in days | stability | sentence | source | Collins unit
    static let seed = """
    sustain|TAP|REVIEW|1|12|Cities need parks to sustain cool air.|Urban heat islands|
    abundant|TAP|LEARNING|-0.05|0.5|Fish are abundant near the healthy reef.|Coral reefs|
    decline|KEY_WORDS|REVIEW|-0.2|8|Coral cover declined after the heat wave.|Coral reefs|
    habitat|COLLINS_UNIT|NEW|0|0|The reef is a habitat for many species.|Collins Vocabulary Unit 3|3
    organism|COLLINS_UNIT|REVIEW|40|120|Every organism on the reef needs it.|Collins Vocabulary Unit 3|3
    fluctuate|TAP|REVIEW|5|30|Temperatures fluctuate between day and night.|Urban heat islands|
    """

    static let unitThree = ["habitat", "organism", "adapt", "species", "ecosystem"]
    static let unitFour = ["energy", "friction", "velocity"]
}
