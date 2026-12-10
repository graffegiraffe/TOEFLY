import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The exam runner over the tabs (docs/07-ux-ui.md §5.4, §5.12): the header with the section, the question and the
/// server timer, the task in the players of 12b and 12c in Exam mode, Next only, and `SectionTransition` between the
/// sections. The screen stays awake; the timer keeps running in the background (AC-06.02.4).
struct ExamRunnerView: View {
    @Bindable var runner: ExamRunnerViewModel

    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        content
            .background(Color.toefly.canvas.ignoresSafeArea())
            .task {
                await runner.load()
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(1))
                    await runner.tick()
                }
            }
            .onChange(of: scenePhase) { _, phase in
                Task { await runner.setForeground(phase == .active) }
            }
            .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
            .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
            .alert(runner.exitQuestion, isPresented: $runner.isConfirmingExit) {
                Button("Stay", role: .cancel) {}
                Button("Exit", role: .destructive) { Task { await runner.exit() } }
                    .accessibilityIdentifier("exam-exit-confirm")
            } message: {
                Text("Your progress will be lost.")
            }
    }

    @ViewBuilder private var content: some View {
        switch runner.stage {
        case .loading, .finished, .closed:
            ProgressView("Opening the exam…")
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityIdentifier("exam-loading")
        case let .failed(error):
            VStack(spacing: Space.s4) {
                ErrorState(error: error) { Task { await runner.load() } }
                Button(runner.exitTitle) { runner.isConfirmingExit = true }
                    .buttonStyle(.toefly(.ghost))
                    .accessibilityIdentifier("exam-exit")
            }
            .padding(Space.s4)
            .frame(maxHeight: .infinity, alignment: .top)
        case let .module(module):
            if let transition = runner.transition {
                SectionTransitionView(transition: transition) { runner.continueToNextSection() }
            } else {
                ExamModuleView(model: module, exitTitle: runner.exitTitle) { runner.isConfirmingExit = true }
                    .id(module.module.id)
                    .overlay(alignment: .bottom) {
                        if runner.showsAway {
                            Text("The timer kept running while you were away.")
                                .font(.toeflyCaption.weight(.semibold))
                                .foregroundStyle(Color.toefly.ink)
                                .padding(.horizontal, Space.s4)
                                .padding(.vertical, Space.s2)
                                .background(Color.toefly.surface, in: .capsule)
                                .overlay { Capsule().strokeBorder(Color.toefly.border) }
                                .padding(.bottom, 96)
                                .accessibilityIdentifier("exam-away")
                        }
                    }
            }
        }
    }
}

/// One module: the header, the task, and the footer with Next or "Finish this part" (US-06.02).
struct ExamModuleView: View {
    @Bindable var model: ExamModuleViewModel
    let exitTitle: String
    let exit: () -> Void

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        VStack(spacing: 0) {
            header
            if let warning = model.warningText {
                Banner(kind: .warning, text: warning, systemImage: "timer")
                    .padding(.horizontal, Space.s4)
                    .padding(.vertical, Space.s2)
                    .accessibilityIdentifier("exam-warning")
            }
            // The footer sits in the bottom inset, as in the player of 12b: the task scrolls under it.
            stepContent
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.toefly.surfaceTask)
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    if case .items = model.step {
                        footer
                    }
                }
        }
        .alert("Finish this part?", isPresented: $model.isConfirmingFinish) {
            Button("Keep working", role: .cancel) {}
            Button("Finish") { Task { await model.finish() } }
                .accessibilityIdentifier("exam-finish-confirm")
        } message: {
            Text("You can't come back to it. Unanswered questions count as wrong.")
        }
    }

    /// The section and the exit on the first line, the question and the timer on the second. The exit keeps its own
    /// width and the title wraps in the rest; at the accessibility sizes the exit is its icon, named for VoiceOver.
    private var header: some View {
        VStack(alignment: .leading, spacing: Space.s1) {
            HStack(alignment: .center, spacing: Space.s2) {
                Text(model.title)
                    .font(.toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.ink)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("exam-title")
                Button(action: exit) {
                    HStack(spacing: Space.s1) {
                        Image(systemName: "rectangle.portrait.and.arrow.right")
                        if !dynamicTypeSize.isAccessibilitySize {
                            Text(exitTitle)
                        }
                    }
                    .font(.toeflyCaption.weight(.semibold))
                    .fixedSize()
                    .padding(.horizontal, Space.s2)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .foregroundStyle(Color.toefly.inkMuted)
                .accessibilityLabel(exitTitle)
                .accessibilityIdentifier("exam-exit")
            }
            HStack(alignment: .center, spacing: Space.s2) {
                if model.step != nil {
                    Text(model.questionText)
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("exam-question")
                }
                Spacer(minLength: Space.s2)
                Label(model.clockText, systemImage: "timer")
                    .font(.toeflyBody.monospacedDigit().weight(.semibold))
                    .foregroundStyle(model.secondsLeft <= 60 ? Color.toefly.danger : Color.toefly.ink)
                    .fixedSize()
                    .accessibilityLabel("Time left in this part")
                    .accessibilityValue(model.clockText)
                    .accessibilityIdentifier("exam-timer")
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, Space.s4)
        .padding(.vertical, Space.s2)
        .background(Color.toefly.surface)
        .overlay(alignment: .bottom) { Divider().overlay(Color.toefly.border) }
    }

    @ViewBuilder private var stepContent: some View {
        switch model.step {
        case .items:
            if let player = model.currentPlayer {
                ScrollView {
                    VStack(alignment: .leading, spacing: Space.s3) {
                        Text(player.typeTitle)
                            .font(.toeflyTitle3)
                            .foregroundStyle(Color.toefly.ink)
                            .accessibilityAddTraits(.isHeader)
                        PlayerContent(model: player)
                    }
                    .padding(Space.s4)
                    .frame(maxWidth: 720)
                    .frame(maxWidth: .infinity)
                }
                .scrollDismissesKeyboard(.interactively)
                .id(model.index)
            }
        case .production:
            if let production = model.currentProduction {
                ExamProductionView(
                    model: production,
                    canSkipSpeaking: model.canSkipSpeaking,
                    skipSpeaking: { Task { await model.finish(speakingSkipped: true) } },
                )
                .id(production.production.itemSetId)
            }
        case nil:
            EmptyView()
        }
    }

    private var footer: some View {
        VStack(spacing: Space.s2) {
            switch model.phase {
            case .offline:
                Text("No connection. Your answers are kept on this device and will be sent when you are back online.")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.warning)
            case let .failed(error):
                HStack {
                    Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
                    Spacer(minLength: 0)
                    Button("Try again") { Task { await model.finish() } }
                        .buttonStyle(.toefly(.secondary, size: .sm))
                }
            default:
                EmptyView()
            }
            HStack(spacing: Space.s2) {
                Text("Exam mode: you can't go back")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: Space.s2)
                if model.isLastStep {
                    Button {
                        model.requestFinish()
                    } label: {
                        ButtonLabel(
                            title: model.phase == .finishing ? "Handing in…" : "Finish this part",
                            systemImage: "checkmark",
                            isLoading: model.phase == .finishing,
                        )
                    }
                    .buttonStyle(.toefly(.primary))
                    .disabled(model.phase == .finishing)
                    .accessibilityIdentifier("exam-finish")
                } else {
                    Button {
                        model.next()
                    } label: {
                        ButtonLabel(title: "Next", systemImage: "chevron.forward")
                    }
                    .buttonStyle(.toefly(.primary))
                    .accessibilityIdentifier("exam-next")
                }
            }
        }
        .padding(.horizontal, Space.s4)
        .padding(.vertical, Space.s3)
        .background(Color.toefly.surface)
        .overlay(alignment: .top) { Divider().overlay(Color.toefly.border) }
    }
}

/// A Writing or Speaking task inside the module: the editor or the Speaking player of 12c without their way out.
struct ExamProductionView: View {
    let model: ExamProductionViewModel
    let canSkipSpeaking: Bool
    let skipSpeaking: () -> Void

    var body: some View {
        content
            .task {
                if case .loading = model.stage {
                    await model.load()
                }
            }
    }

    @ViewBuilder private var content: some View {
        switch model.stage {
        case .loading:
            ProgressView("Preparing your task…").frame(maxWidth: .infinity, maxHeight: .infinity)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
                .padding(Space.s4)
                .frame(maxHeight: .infinity, alignment: .top)
        case let .writing(editor):
            WritingEditorView(model: editor) {}
        case let .speaking(player):
            SpeakingPlayerView(model: player) {}
                .safeAreaInset(edge: .bottom) {
                    if canSkipSpeaking {
                        Button("Skip speaking", action: skipSpeaking)
                            .buttonStyle(.toefly(.ghost, block: true))
                            .padding(.horizontal, Space.s4)
                            .padding(.vertical, Space.s2)
                            .background(Color.toefly.surface)
                            .accessibilityIdentifier("exam-skip-speaking")
                    }
                }
        case .done:
            ProgressView("Handing in…").frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

/// `SectionTransition` (docs/07-ux-ui.md §5.12): "Reading complete", what comes next, a hint about the headphones or
/// the microphone, "Continue" and the visible start after 60 s; the timer of the next part already runs.
struct SectionTransitionView: View {
    let transition: ExamRunnerViewModel.Transition
    let onContinue: () -> Void

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                Card(large: true) {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.system(size: 44))
                        .foregroundStyle(Color.toefly.accent)
                        .frame(maxWidth: .infinity)
                        .accessibilityHidden(true)
                    Text("\(transition.from.label) complete")
                        .font(.toeflyTitle2)
                        .foregroundStyle(Color.toefly.ink)
                        .frame(maxWidth: .infinity)
                        .accessibilityAddTraits(.isHeader)
                        .accessibilityIdentifier("transition-title")
                    Text("Next: \(transition.next.label) · about \(transition.minutes) min")
                        .font(.toeflyBodyLarge)
                        .foregroundStyle(Color.toefly.ink)
                        .frame(maxWidth: .infinity)
                    if transition.next == .listening || transition.next == .speaking {
                        Label(
                            transition.next == .listening ? "Put on your headphones" : "Get your microphone ready",
                            systemImage: transition.next == .listening ? "headphones" : "mic",
                        )
                        .font(.toeflyBodyStrong)
                        .foregroundStyle(Color.toefly.ink)
                        .frame(maxWidth: .infinity)
                    }
                    Text("The timer of the next part has started.")
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                        .frame(maxWidth: .infinity)
                    Button("Continue", action: onContinue)
                        .buttonStyle(.toefly(.primary, block: true))
                        .accessibilityIdentifier("transition-continue")
                    Text("Starts in \(transition.countdown) second\(transition.countdown == 1 ? "" : "s")")
                        .font(.toeflyCaption.monospacedDigit())
                        .foregroundStyle(Color.toefly.inkMuted)
                        .frame(maxWidth: .infinity)
                        .accessibilityIdentifier("transition-countdown")
                }
                .multilineTextAlignment(.center)
                .padding(Space.s4)
                .frame(maxWidth: 520)
                .frame(maxWidth: .infinity)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("section-transition")
    }
}
