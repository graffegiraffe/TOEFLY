import Foundation
import OpenAPIRuntime
import SpeechAPI
#if canImport(FoundationNetworking)
    import FoundationNetworking
#endif

public struct LiveSpeechRepository: SpeechRepository {
    private let client: SpeechAPI.Client
    /// Sends the presigned PUT straight to object storage, without the bearer token.
    private let uploader: any HTTPDataLoading
    private let makeKey: @Sendable () -> String

    public init(
        client: SpeechAPI.Client,
        uploader: any HTTPDataLoading = URLSessionDataLoader(),
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.client = client
        self.uploader = uploader
        self.makeKey = makeKey
    }

    public func upload(_ audio: RecordedAudio) async throws(APIError) -> UUID {
        try await call {
            let created = try await client.createRecording(headers: .init(idempotencyKey: makeKey()), body: .json(.init(
                contentType: .audioWav,
                sizeBytes: Int32(audio.wav.count),
                durationMs: Int32(max(1, audio.durationMs)),
                purpose: .speakingResponse,
            )))
            guard case let .created(ticket) = created else { throw APIError.unexpected }
            let upload = try ticket.body.json
            guard let recordingId = UUID(uuidString: upload.recordingId), let url = URL(string: upload.uploadUrl)
            else { throw APIError.unexpected }
            var request = URLRequest(url: url)
            request.httpMethod = "PUT"
            for (name, value) in upload.uploadHeaders.additionalProperties {
                request.setValue(value, forHTTPHeaderField: name)
            }
            if request.value(forHTTPHeaderField: "Content-Type") == nil {
                request.setValue("audio/wav", forHTTPHeaderField: "Content-Type")
            }
            request.httpBody = audio.wav
            let (_, response) = try await uploader.data(for: request)
            guard (200 ..< 300).contains(response.statusCode) else {
                throw APIError.server(status: response.statusCode, title: "Upload failed", traceId: nil)
            }
            let completed = try await client.completeRecordingUpload(path: .init(recordingId: recordingId.lowercased))
            guard case .ok = completed else { throw APIError.unexpected }
            return recordingId
        }
    }

    public func recording(id: UUID) async throws(APIError) -> RecordingInfo {
        try await call {
            let output = try await client.getRecording(path: .init(recordingId: id.lowercased))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            let dto = try ok.body.json
            return RecordingInfo(
                id: id,
                audioURL: dto.audioUrl.flatMap(URL.init(string:)),
                audioDeleted: dto.audioDeleted,
                durationMs: Int(dto.durationMs),
            )
        }
    }

    public func pronunciation(recordingId: UUID) async throws(APIError) -> Pronunciation? {
        do {
            return try await call {
                let output = try await client.getLatestPronunciationAssessment(
                    path: .init(recordingId: recordingId.lowercased),
                )
                guard case let .ok(ok) = output else { throw APIError.unexpected }
                let dto = try ok.body.json
                return Pronunciation(
                    assessed: dto.status == .assessed,
                    accuracy: dto.accuracy,
                    fluency: dto.fluency,
                    completeness: dto.completeness,
                    prosody: dto.prosody,
                    recognizedText: dto.recognizedText,
                    words: dto.words.map { word in
                        AssessedWord(
                            word: word.word,
                            accuracy: word.accuracy,
                            errorType: word.errorType,
                            phonemes: word.phonemes.map { AssessedPhoneme(ipa: $0.ipa, score: $0.score) },
                        )
                    },
                )
            }
        } catch let error where error.isNotFound {
            return nil
        }
    }

    public func transcript(recordingId: UUID) async throws(APIError) -> Transcript? {
        do {
            return try await call {
                let output = try await client.getLatestTranscription(path: .init(recordingId: recordingId.lowercased))
                guard case let .ok(ok) = output else { throw APIError.unexpected }
                let dto = try ok.body.json
                guard dto.available else { return nil }
                return Transcript(text: dto.text, durationMs: Int(dto.durationMs), words: dto.words.count)
            }
        } catch let error where error.isNotFound {
            return nil
        }
    }
}

extension APIError {
    var isNotFound: Bool {
        if case let .server(status, _, _) = self {
            return status == 404
        }
        return false
    }

    /// The HTTP status of a refused call, 0 when there was no response.
    public var status: Int {
        if case let .server(status, _, _) = self {
            return status
        }
        return 0
    }
}
