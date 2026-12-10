import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

@MainActor
@Suite("Speaking")
struct SpeakingTests {
    /// A Listen and Repeat draft outside the week (the week's one is done in the fixtures).
    private func listenAndRepeat(
        _ fixture: LearningFixture,
        recorder: StubAudioRecorder = StubAudioRecorder(sleep: noSleep),
        prompts: any PromptPlaying = StubPromptPlayer(sleep: noSleep),
        microphone: StubMicrophone = StubMicrophone(),
        speech: (any SpeechRepository)? = nil,
    ) async throws -> SpeakingPlayerViewModel {
        let set = try await fixture.itemSet(.listenAndRepeat)
        let submission = try await fixture.assessment.createSubmission(
            itemSetId: set.id,
            weekTaskId: nil,
            interviewSessionId: nil,
        )
        return SpeakingPlayerViewModel(
            submission: submission,
            itemSet: set,
            interview: nil,
            assessment: fixture.assessment,
            speech: speech ?? fixture.speech,
            profiles: fixture.profiles,
            devices: SpeakingDevices(recorder: recorder, prompts: prompts, microphone: microphone, timeScale: 0.01),
            store: fixture.store,
            sleep: noSleep,
        )
    }

    private func interview(_ fixture: LearningFixture, recorder: StubAudioRecorder) async throws
        -> (OpenTaskViewModel, SpeakingPlayerViewModel) {
        let open = try await OpenTaskViewModel(
            task: fixture.task("Take an interview: Remote work"),
            services: fixture.services(recorder: recorder),
            profiles: fixture.profiles,
        )
        await open.load()
        guard case let .speaking(player) = open.stage else {
            Issue.record("the player did not open: \(open.stage)")
            throw CancellationError()
        }
        return (open, player)
    }

    @Test("AC-10.03.1 the first Speaking task asks for the voice consent and the microphone")
    func ac10031Consent() async throws {
        let fixture = LearningFixture()
        let player = try await listenAndRepeat(fixture)
        await player.prepare()
        #expect(player.stage == .preparing)
        #expect(player.needsConsent)
        #expect(!player.canStart)
        await player.start()
        #expect(player.stage == .preparing, "nothing starts without the consent")
        player.consentGiven = true
        #expect(player.canStart)
        await player.start()
        #expect(await fixture.backend.savedRequests.contains("recordConsent:VOICE_RECORDINGS=true"))
        let again = try await listenAndRepeat(fixture)
        await again.prepare()
        #expect(!again.needsConsent, "the consent is asked once")
    }

    @Test("AC-10.03.3 a refused microphone keeps the task from starting")
    func ac10033MicrophoneDenied() async throws {
        let fixture = LearningFixture()
        let denied = try await listenAndRepeat(fixture, microphone: StubMicrophone(permission: .denied))
        await denied.prepare()
        #expect(denied.stage == .microphoneDenied)
        #expect(denied.stageText == "Microphone access is off")
        let later = try await listenAndRepeat(fixture, microphone: StubMicrophone(permission: .undetermined))
        await later.prepare()
        #expect(later.stage == .preparing)
        let microphone = StubMicrophone(permission: .denied)
        let settings = try await listenAndRepeat(fixture, microphone: microphone)
        await settings.prepare()
        settings.refreshPermission()
        #expect(settings.stage == .microphoneDenied, "still off")
        microphone.permission = .granted
        settings.refreshPermission()
        #expect(settings.stage == .preparing, "back from Settings with access on")
    }

    @Test("AC-10.03.2 the microphone check shows the level and saves nothing")
    func ac10032MicCheck() async throws {
        let fixture = LearningFixture(seeded: false)
        let recorder = StubAudioRecorder(sleep: noSleep)
        let player = try await listenAndRepeat(fixture, recorder: recorder)
        await player.checkMicrophone()
        #expect(player.micCheck == .heard)
        #expect(!player.levels.isEmpty)
        #expect(player.micSample?.durationMs == 3000)
        #expect(recorder.recordings == 1)
        #expect(fixture.store.responses(submissionId: player.submission.id).isEmpty)
        recorder.failAfter = 1
        await player.checkMicrophone()
        #expect(player.micCheck == .failed)
        let denied = try await listenAndRepeat(fixture, microphone: StubMicrophone(permission: .denied))
        await denied.checkMicrophone()
        #expect(denied.stage == .microphoneDenied)
    }

    @Test("AC-10.01.1 AC-10.01.2 AC-10.01.5 seven sentences: the prompt once, the beep, a fixed window, the hand-in")
    func ac10012ListenAndRepeat() async throws {
        let fixture = LearningFixture(seeded: false)
        let recorder = StubAudioRecorder(sleep: noSleep)
        let prompts = StubPromptPlayer(sleep: noSleep)
        let player = try await listenAndRepeat(fixture, recorder: recorder, prompts: prompts)
        await player.prepare()
        player.consentGiven = true
        #expect(player.steps.count == 7)
        #expect(player.steps.map(\.seconds) == [9, 10, 9, 10, 10, 11, 12])
        #expect(player.progressText == "Sentence 1 of 7")
        #expect(player.scenario.hasPrefix("You are a new student"))
        var submitted: Submission?
        player.onSubmitted = { submitted = $0 }
        await player.start()
        #expect(recorder.recordings == 7)
        #expect(prompts.played.count == 8, "the situation and each sentence once")
        #expect(fixture.store.responses(submissionId: player.submission.id).count == 7)
        #expect(submitted?.currentVersion?.status == .evaluating)
        #expect(player.stage == .submitting)
    }

    @Test("AC-10.02.1 AC-10.02.2 AC-10.02.3 the interview: the interviewer's four questions, 45 seconds each")
    func ac10022Interview() async throws {
        let fixture = LearningFixture()
        let recorder = StubAudioRecorder(sleep: noSleep)
        let (open, player) = try await interview(fixture, recorder: recorder)
        #expect(player.isInterview)
        #expect(player.interviewerName == "Dr. Lee")
        #expect(player.steps.count == 4)
        #expect(player.steps.allSatisfy { $0.seconds == 45 })
        #expect(player.progressText == "Question 1 of 4")
        #expect(open.isPlaying)
        player.consentGiven = true
        await player.start()
        #expect(recorder.recordings == 4)
        guard case let .speakingReview(review) = open.stage else {
            Issue.record("the review did not open")
            return
        }
        #expect(review.isChecking)
        await review.load()
        #expect(review.scoreText == "3.5")
        #expect(review.criteria.map(\.title) == ["Delivery", "Language use", "Topic development"])
        let row = try #require(review.rows.first)
        #expect(review.label(row) == "Question 1")
        #expect(row.transcript != nil)
        let fluency = try #require(review.fluencyText(row))
        #expect(fluency.contains("words per minute"))
        #expect(fluency.contains("Try to speak for at least 40 seconds"), "AC-11.04.4")
    }

    @Test("AC-10.03.4 a microphone that goes away stops the attempt and keeps the saved answers")
    func ac10034Disconnected() async throws {
        let fixture = LearningFixture(seeded: false)
        let recorder = StubAudioRecorder(sleep: noSleep)
        recorder.failAfter = 2
        let player = try await listenAndRepeat(fixture, recorder: recorder)
        await player.prepare()
        player.consentGiven = true
        await player.start()
        #expect(player.stage == .interrupted)
        #expect(player.stageText == "Recording stopped — your microphone disconnected")
        #expect(fixture.store.responses(submissionId: player.submission.id).count == 2)
    }

    @Test("AC-10.04.2 a failed upload tries three times, then Retry upload sends the same recording")
    func ac10042UploadRetries() async throws {
        let fixture = LearningFixture(seeded: false)
        let recorder = StubAudioRecorder(sleep: noSleep)
        let speech = FlakySpeech(fixture.speech, failures: 3)
        let player = try await listenAndRepeat(fixture, recorder: recorder, speech: speech)
        await player.prepare()
        player.consentGiven = true
        await player.start()
        #expect(player.stage == .uploadFailed)
        #expect(speech.uploads == 3)
        #expect(recorder.recordings == 1)
        var submitted = false
        player.onSubmitted = { _ in submitted = true }
        await player.retryUpload()
        #expect(submitted)
        #expect(recorder.recordings == 7, "the first sentence is not recorded again")
        #expect(speech.uploads == 10)
    }

    @Test("Leaving during a prompt stops the set: nothing more is recorded or handed in")
    func leavingStopsTheSet() async throws {
        let fixture = LearningFixture(seeded: false)
        let recorder = StubAudioRecorder(sleep: noSleep)
        let prompts = LeavingPrompts()
        let model = try await listenAndRepeat(fixture, recorder: recorder, prompts: prompts)
        prompts.onSecondPlay = { model.cancel() }
        await model.prepare()
        model.consentGiven = true
        var submitted = false
        model.onSubmitted = { _ in submitted = true }
        await model.start()
        #expect(recorder.recordings == 0)
        #expect(prompts.beeps == 0)
        #expect(!submitted)
        #expect(model.stage == .prompt)
    }

    @Test("A failed attach retries without uploading the recording again")
    func attachRetryKeepsTheUpload() async throws {
        let fixture = LearningFixture(seeded: false)
        let flaky = FlakyAssessment(fixture.assessment)
        let speech = FlakySpeech(fixture.speech, failures: 0)
        let set = try await fixture.itemSet(.listenAndRepeat)
        let submission = try await flaky.createSubmission(itemSetId: set.id, weekTaskId: nil, interviewSessionId: nil)
        let player = SpeakingPlayerViewModel(
            submission: submission, itemSet: set, interview: nil, assessment: flaky, speech: speech,
            profiles: fixture.profiles,
            devices: SpeakingDevices(
                recorder: StubAudioRecorder(sleep: noSleep), prompts: StubPromptPlayer(sleep: noSleep),
                microphone: StubMicrophone(), timeScale: 0.01,
            ),
            store: fixture.store, sleep: noSleep,
        )
        await player.prepare()
        player.consentGiven = true
        flaky.failedAttaches = 2
        var submitted = false
        player.onSubmitted = { _ in submitted = true }
        await player.start()
        #expect(submitted)
        #expect(speech.uploads == 7, "one upload per sentence")
    }

    @Test("A failed hand-in offers Try again")
    func failedHandIn() async throws {
        let fixture = LearningFixture(seeded: false)
        let flaky = FlakyAssessment(fixture.assessment)
        let set = try await fixture.itemSet(.listenAndRepeat)
        let submission = try await flaky.createSubmission(itemSetId: set.id, weekTaskId: nil, interviewSessionId: nil)
        let player = SpeakingPlayerViewModel(
            submission: submission, itemSet: set, interview: nil, assessment: flaky, speech: fixture.speech,
            profiles: fixture.profiles,
            devices: SpeakingDevices(
                recorder: StubAudioRecorder(sleep: noSleep), prompts: StubPromptPlayer(sleep: noSleep),
                microphone: StubMicrophone(), timeScale: 0.01,
            ),
            store: fixture.store, sleep: noSleep,
        )
        await player.prepare()
        player.consentGiven = true
        flaky.failSubmit = true
        await player.start()
        #expect(player.stage == .failed)
        #expect(player.stageText == APIError.offline.message)
        flaky.failSubmit = false
        var submitted = false
        player.onSubmitted = { _ in submitted = true }
        await player.retrySubmit()
        #expect(submitted)
        player.cancel()
    }

    @Test("AC-11.04.1 AC-11.04.2 the Listen and Repeat review: sentences, pronunciation and sounds to practice")
    func ac11041Review() async throws {
        let fixture = LearningFixture()
        let open = try await OpenTaskViewModel(
            task: fixture.task("Listen and repeat: Campus gym"),
            services: fixture.services(),
            profiles: fixture.profiles,
        )
        await open.load()
        guard case let .speakingReview(review) = open.stage else {
            Issue.record("the review did not open: \(open.stage)")
            return
        }
        #expect(!open.isPlaying)
        #expect(open.chatContext?.type == .submissionReview)
        await review.load()
        #expect(review.title == "Listen and Repeat: Campus gym")
        #expect(review.scoreText == "4")
        #expect(review.criteria.map(\.title) == ["Accuracy", "Pronunciation"])
        #expect(review.rows.count == 7)
        let row = try #require(review.rows.first)
        #expect(review.label(row) == "Sentence 1")
        #expect(row.audioURL != nil)
        #expect(review.fluencyText(row) == nil)
        let words = try #require(row.pronunciation?.words)
        #expect(words.map(\.tone).prefix(4) == [.good, .good, .fair, .poor])
        #expect(words[3].weakPhonemes.map(\.ipa) == ["θ"])
        #expect(review.soundsText == "Sounds to practice: /θ/")
    }

    @Test("Word tones, phonemes and the pace of an answer")
    func pronunciationRules() {
        let word = { (accuracy: Double, error: String) in
            AssessedWord(word: "w", accuracy: accuracy, errorType: error, phonemes: [])
        }
        #expect(word(90, "None").tone == .good)
        #expect(word(70, "None").tone == .fair)
        #expect(word(40, "Mispronunciation").tone == .poor)
        #expect(word(0, "Omission").tone == .omission)
        #expect(word(100, "Insertion").tone == .insertion)
        #expect(Transcript(text: "a b", durationMs: 30000, words: 56).wordsPerMinute == 112)
        #expect(Transcript(text: "", durationMs: 0, words: 0).wordsPerMinute == nil)
    }

    @Test("WAV: the canonical 44-byte header at 16 kHz mono, resampling and the beep")
    func wav() {
        let data = WAV.encode(samples: [0, 1, -1, Int16.max])
        #expect(data.count == 52)
        #expect(String(bytes: data.prefix(4), encoding: .ascii) == "RIFF")
        #expect(String(bytes: data[8 ..< 16], encoding: .ascii) == "WAVEfmt ")
        #expect(String(bytes: data[36 ..< 40], encoding: .ascii) == "data")
        #expect(data[22] == 1, "mono")
        #expect(UInt32(data[24]) | UInt32(data[25]) << 8 | UInt32(data[26]) << 16 == 16000)
        #expect(data[34] == 16, "16 bits")
        #expect(WAV.durationMs(of: WAV.silence(seconds: 2)) == 2000)
        #expect(WAV.durationMs(of: WAV.beep()) == 300)
        let resampled = WAV.samples(from: Array(repeating: 0.5, count: 48000), sourceRate: 48000)
        #expect(resampled.count == 16000)
        #expect(resampled.allSatisfy { abs(Int($0) - Int(Int16.max) / 2) <= 1 })
        #expect(WAV.samples(from: [], sourceRate: 48000).isEmpty)
        #expect(WAV.samples(from: [2, -2], sourceRate: 16000) == [Int16.max, -Int16.max])
    }

    @Test("The response store keeps recordings per submission")
    func responseStores() throws {
        let submission = UUID()
        let item = UUID()
        let recording = UUID()
        let memory = InMemorySpeakingResponseStore()
        memory.save(itemId: item, recordingId: recording, submissionId: submission)
        #expect(memory.responses(submissionId: submission) == [item: recording])
        let defaults = try #require(UserDefaults(suiteName: "toefly-tests-\(UUID().uuidString)"))
        let stored = DefaultsSpeakingResponseStore(defaults: defaults)
        stored.save(itemId: item, recordingId: recording, submissionId: submission)
        #expect(DefaultsSpeakingResponseStore(defaults: defaults)
            .responses(submissionId: submission) == [item: recording])
        #expect(stored.responses(submissionId: UUID()).isEmpty)
    }

    @Test("Item set payloads: speaking windows and missing fields")
    func payloads() {
        #expect(ItemSetPayload.defaultResponseSeconds(wordCount: 3) == 8)
        #expect(ItemSetPayload.defaultResponseSeconds(wordCount: 10) == 10)
        #expect(ItemSetPayload.defaultResponseSeconds(wordCount: 30) == 12)
        let id = UUID()
        let payload = Data("""
        {"stimulus":{"image":{"src":"https://x.test/i.png"},"interviewer":{"name":"Dr. Lee"}},
         "items":[{"itemId":"\(id.uuidString)","ordinal":1,"text":"Hello there"},{"ordinal":2}]}
        """.utf8)
        let interview = ItemSetPayload.parse(id: UUID(), taskType: .takeAnInterview, topic: "t", payload: payload)
        #expect(interview.speaking.imageURL?.absoluteString == "https://x.test/i.png")
        #expect(interview.speaking.interviewerName == "Dr. Lee")
        #expect(interview.speakingItems.map(\.responseSeconds) == [45])
        let repeatSet = ItemSetPayload.parse(id: UUID(), taskType: .listenAndRepeat, topic: "t", payload: payload)
        #expect(repeatSet.speakingItems.map(\.responseSeconds) == [8])
        let writing = ItemSetPayload.parse(id: UUID(), taskType: .writeEmail, topic: "t", payload: Data("[]".utf8))
        #expect(writing.speakingItems.isEmpty)
        #expect(writing.modelAnswer == nil)
    }
}
