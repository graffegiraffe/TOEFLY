import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The diagnostic intro (docs/07-ux-ui.md §5.4) and the mock exam intro (§5.12, AC-12.02.1): the sections with their
/// time, the rules, what is needed, the sound and microphone check, then the runner covers the tabs.
struct ExamIntroView: View {
    @Bindable var model: ExamIntroViewModel

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openPaywall) private var openPaywall

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    Text(model.title)
                        .font(.toeflyTitle1)
                        .foregroundStyle(Color.toefly.ink)
                        .accessibilityAddTraits(.isHeader)
                        .accessibilityIdentifier("exam-intro-title")
                    Text(model.text).font(.toeflyBodyLarge).foregroundStyle(Color.toefly.inkMuted)
                    if let active = model.active {
                        resumeCard(active)
                    }
                    sections
                    if !model.rules.isEmpty {
                        rules
                    }
                    checks
                    if model.kind == .mockExam {
                        Toggle("I'm in a quiet place and have 90 minutes", isOn: $model.isReady)
                            .toggleStyle(.toeflyCheckbox)
                            .accessibilityIdentifier("exam-ready")
                    }
                    if let problem = model.problem {
                        Banner(kind: .danger, text: problem).accessibilityIdentifier("exam-start-problem")
                    }
                    if model.needsPro, let openPaywall {
                        Button("Upgrade to Pro") { openPaywall(.mockExam) }
                            .buttonStyle(.toefly(.primary, block: true))
                            .accessibilityIdentifier("exam-upgrade")
                    }
                    buttons
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, Space.s8)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle(model.kind.label)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("exam-intro")
        .task { await model.load() }
    }

    private func resumeCard(_ session: ExamSession) -> some View {
        Card(large: true) {
            Text("You have an unfinished \(session.kind.label.lowercased())")
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
            Text("Pick up where you stopped. The timer of the current part kept running.")
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.inkMuted)
            Button("Continue") { model.resume() }
                .buttonStyle(.toefly(.primary, block: true))
                .accessibilityIdentifier("exam-resume")
        }
    }

    private var sections: some View {
        Card {
            Overline(text: "Sections")
            ForEach(ExamSection.allCases, id: \.self) { section in
                HStack(spacing: Space.s3) {
                    IconBox(systemImage: WeekSectionStyle.symbol(section.weekSection))
                    Text(section.label).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                    Spacer(minLength: Space.s2)
                    Text("\(ExamPlan.minutes(model.kind, section)) min")
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                }
                .accessibilityElement(children: .combine)
            }
        }
    }

    private var rules: some View {
        Card {
            Overline(text: "Rules")
            ForEach(model.rules, id: \.self) { rule in
                Label(rule, systemImage: "checkmark")
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.ink)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("exam-rules")
    }

    private var checks: some View {
        Card {
            Overline(text: "You will need")
            FlowLayout(spacing: Space.s2, lineSpacing: Space.s2) {
                Pill(text: "Headphones", systemImage: "headphones", style: .muted)
                Pill(text: "A quiet place", systemImage: "speaker.slash", style: .muted)
                Pill(text: "Microphone for Speaking", systemImage: "mic", style: .muted)
            }
            Text("Sound and microphone check").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
            Button {
                Task { await model.testSound() }
            } label: {
                ButtonLabel(title: "Play a test sound", systemImage: "speaker.wave.2")
            }
            .buttonStyle(.toefly(.secondary, block: true))
            .accessibilityIdentifier("exam-test-sound")
            Button {
                Task { await model.testMicrophone() }
            } label: {
                ButtonLabel(title: "Test microphone", systemImage: "mic", isLoading: model.mic == .recording)
            }
            .buttonStyle(.toefly(.secondary, block: true))
            .disabled(model.mic == .recording)
            .accessibilityIdentifier("exam-test-mic")
            if model.soundPlayed {
                Text("Did you hear the beep? Adjust the volume if not.")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
            if let text = model.micText {
                Text(text)
                    .font(.toeflyCaption.weight(.semibold))
                    .foregroundStyle(micColor)
                    .accessibilityIdentifier("exam-mic-result")
            }
        }
    }

    private var micColor: Color {
        switch model.mic {
        case .ok: Color.toefly.success
        case .recording, .idle: Color.toefly.inkMuted
        case .denied, .failed: Color.toefly.danger
        }
    }

    private var buttons: some View {
        VStack(spacing: Space.s2) {
            Button {
                Task { await model.start() }
            } label: {
                ButtonLabel(title: model.startTitle, systemImage: "play.fill", isLoading: model.isStarting)
            }
            .buttonStyle(.toefly(.primary, size: .lg, block: true))
            .disabled(!model.canStart)
            .accessibilityIdentifier("exam-start")
            if model.kind == .diagnostic {
                Button("Skip for now") { dismiss() }
                    .buttonStyle(.toefly(.ghost, block: true))
                    .accessibilityIdentifier("exam-skip")
            }
        }
    }
}
