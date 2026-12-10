import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Listen and Repeat and Take an Interview (docs/07-ux-ui.md §5.9 items 11–12): the consent and the microphone check,
/// then the situation, and for every item "Listen", the beep and the Recorder that starts and stops by itself. There
/// is no Stop, no replay and no re-recording (EP-10).
struct SpeakingPlayerView: View {
    let model: SpeakingPlayerViewModel
    let exit: () -> Void

    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @State private var running = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s4) {
                Text(model.submission.taskType.label)
                    .font(.toeflyTitle3)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("speaking-title")
                content
            }
            .padding(Space.s4)
            .frame(maxWidth: 720)
            .frame(maxWidth: .infinity)
        }
        .background(Color.toefly.surfaceTask.ignoresSafeArea())
        .navigationBarBackButtonHidden(true)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button {
                    model.cancel()
                    exit()
                } label: {
                    Label("Exit", systemImage: "chevron.backward")
                }
                .accessibilityIdentifier("speaking-exit")
            }
            ToolbarItem(placement: .principal) {
                if model.stage != .preparing, model.stage != .microphoneDenied {
                    Text(model.progressText)
                        .font(.toeflyCaption.weight(.semibold))
                        .foregroundStyle(Color.toefly.inkMuted)
                        .accessibilityIdentifier("speaking-progress")
                }
            }
        }
        .onDisappear { model.cancel() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                model.refreshPermission()
            }
        }
    }

    @ViewBuilder private var content: some View {
        switch model.stage {
        case .preparing:
            PrepareView(model: model) { run { await model.start() } }
        case .microphoneDenied:
            Card(large: true) {
                Label("Microphone access is off", systemImage: "mic.slash")
                    .font(.toeflyTitle3)
                    .foregroundStyle(Color.toefly.ink)
                Text(
                    "Speaking tasks record your voice. Allow microphone access for TOEFLY in Settings, then come back.",
                )
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.inkMuted)
                Button("Open Settings") {
                    if let url = URL(string: UIApplication.openSettingsURLString) {
                        openURL(url)
                    }
                }
                .buttonStyle(.toefly(.primary, block: true))
                .accessibilityIdentifier("speaking-open-settings")
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("speaking-denied")
        default:
            stage
        }
    }

    private var stage: some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            scene
            RecorderView(model: model)
            switch model.stage {
            case .uploadFailed:
                Button("Retry upload") { run { await model.retryUpload() } }
                    .buttonStyle(.toefly(.primary, block: true))
                    .accessibilityIdentifier("speaking-retry-upload")
            case .failed:
                Button("Try again") { run { await model.retrySubmit() } }
                    .buttonStyle(.toefly(.primary, block: true))
                    .accessibilityIdentifier("speaking-retry-submit")
            case .interrupted:
                Text("The answers you already gave are saved. Start a new attempt from the week page.")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            default:
                EmptyView()
            }
        }
    }

    /// The situation with the interviewer's avatar (docs/07-ux-ui.md §5.9 item 12) or the scene of the set.
    private var scene: some View {
        Card(large: true) {
            HStack(alignment: .top, spacing: Space.s3) {
                Image(systemName: model.isInterview ? "person.wave.2" : "figure.run")
                    .font(.title2)
                    .foregroundStyle(Color.toefly.accentOnSoft)
                    .frame(width: 56, height: 56)
                    .background(Color.toefly.accentSoft, in: .circle)
                    .symbolEffect(.variableColor.iterative, isActive: model.stage == .prompt || model.stage == .intro)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: Space.s1) {
                    if let name = model.interviewerName, model.isInterview {
                        Text(name).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                    }
                    Text(model.scenario).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                }
            }
        }
    }

    private func run(_ action: @escaping @MainActor () async -> Void) {
        guard !running else { return }
        running = true
        Task {
            await action()
            running = false
        }
    }
}

/// Consent `VOICE_RECORDINGS` and the microphone check before the set (AC-10.03.1, AC-10.03.2).
private struct PrepareView: View {
    @Bindable var model: SpeakingPlayerViewModel
    let start: () -> Void

    @State private var clips = ClipPlayer()

    /// Plays the check from a temporary file; it never leaves the device.
    private func play(_ sample: RecordedAudio) {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("mic-check.wav")
        try? sample.wav.write(to: url)
        clips.stop()
        clips.toggle(url)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Card(large: true) {
                Text(model.scenario).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                Text(rules).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
            if model.needsConsent {
                Card {
                    Toggle(isOn: $model.consentGiven) {
                        VStack(alignment: .leading, spacing: Space.s1) {
                            Text("Record my voice for Speaking").font(.toeflyBodyStrong)
                            Text("Recordings are kept for 90 days and then deleted.")
                                .font(.toeflyCaption)
                                .foregroundStyle(Color.toefly.inkMuted)
                        }
                    }
                    .toggleStyle(ToeflyCheckboxStyle())
                    .accessibilityIdentifier("speaking-consent")
                }
            }
            Card {
                HStack {
                    Text("Mic check").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                    Spacer()
                    Text(micText).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                        .accessibilityIdentifier("speaking-mic-result")
                }
                Waveform(levels: model.levels)
                HStack(spacing: Space.s2) {
                    Button("Check microphone") { Task { await model.checkMicrophone() } }
                        .buttonStyle(.toefly(.secondary))
                        .disabled(model.micCheck == .checking)
                        .accessibilityIdentifier("speaking-mic-check")
                    if let sample = model.micSample, model.micCheck != .checking {
                        Button("Hear it") { play(sample) }
                            .buttonStyle(.toefly(.ghost))
                            .accessibilityIdentifier("speaking-mic-play")
                    }
                }
            }
            Button(action: start) { ButtonLabel(title: "Start", systemImage: "play.fill") }
                .buttonStyle(.toefly(.primary, block: true))
                .disabled(!model.canStart)
                .accessibilityIdentifier("speaking-start")
            if let error = model.error {
                Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
            }
        }
    }

    private var rules: String {
        model.isInterview
            ? "Answer four questions. Recording starts after the beep and stops after 45 seconds."
            : "Repeat each sentence after the beep. Recording starts and stops by itself; you hear each sentence once."
    }

    private var micText: String {
        switch model.micCheck {
        case .idle: "Say a few words"
        case .checking: "Listening…"
        case .heard: "We can hear you"
        case .silent: "We can't hear you. Speak louder or move closer."
        case .failed: "The microphone check failed"
        }
    }
}

/// Recorder (docs/07-ux-ui.md §3.8): the circular countdown, the red dot and the 32-bar level; "Listen" while the
/// prompt plays.
struct RecorderView: View {
    let model: SpeakingPlayerViewModel

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Card(large: true) {
            HStack(spacing: Space.s4) {
                countdown
                VStack(alignment: .leading, spacing: Space.s1) {
                    HStack(spacing: Space.s2) {
                        if model.stage == .recording {
                            Circle()
                                .fill(Color.toefly.recording)
                                .frame(width: 10, height: 10)
                                .phaseAnimator(reduceMotion ? [1.0] : [1.0, 0.4]) { dot, opacity in
                                    dot.opacity(opacity)
                                }
                                .accessibilityHidden(true)
                        }
                        Text(model.stageText)
                            .font(.toeflyBodyStrong)
                            .foregroundStyle(model.stage == .recording ? Color.toefly.recording : Color.toefly.ink)
                            .accessibilityIdentifier("speaking-stage")
                    }
                    if model.stage == .recording {
                        Text("Speak now. Recording stops at 0.").font(.toeflyCaption)
                            .foregroundStyle(Color.toefly.inkMuted)
                    }
                }
            }
            Waveform(levels: model.levels)
        }
        .overlay {
            if model.stage == .recording {
                RoundedRectangle(cornerRadius: Radius.lg).strokeBorder(Color.toefly.recording, lineWidth: 2)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("speaking-recorder")
    }

    private var countdown: some View {
        TimelineView(.periodic(from: .now, by: 0.1)) { context in
            let left = model.recordingEndsAt.map { max(0, $0.timeIntervalSince(context.date)) } ?? 0
            let total = max(model.recordingSeconds, 0.1)
            ZStack {
                Circle().stroke(Color.toefly.ringTrack, lineWidth: 6)
                Circle()
                    .trim(from: 0, to: model.stage == .recording ? left / total : 0)
                    .stroke(Color.toefly.recording, style: StrokeStyle(lineWidth: 6, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                Text(model.stage == .recording ? "\(Int(left.rounded(.up)))" : "")
                    .font(.toeflyBodyStrong.monospacedDigit())
                    .foregroundStyle(Color.toefly.ink)
            }
            .frame(width: 64, height: 64)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(model.stage == .recording ? "Seconds left" : model.stageText)
            .accessibilityValue(model.stage == .recording ? "\(Int(left.rounded(.up)))" : "")
        }
    }
}

/// The live level: 32 bars, 3 pt wide, the height by the RMS level (docs/07-ux-ui.md §3.8).
struct Waveform: View {
    let levels: [Double]

    var body: some View {
        HStack(alignment: .center, spacing: 3) {
            ForEach(0 ..< 32, id: \.self) { index in
                let offset = index - (32 - levels.count)
                let level = offset >= 0 && offset < levels.count ? levels[offset] : 0
                Capsule()
                    .fill(Color.toefly.accent)
                    .frame(width: 3, height: max(3, 32 * level))
            }
        }
        .frame(height: 32)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityHidden(true)
    }
}
