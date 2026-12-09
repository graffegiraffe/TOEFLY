import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The Speaking review (docs/07-ux-ui.md §5.10, US-11.04): the rubric score, "Sounds to practice", and for every
/// sentence or question the reference text, PronunciationText, the answer to play and the model answer.
struct SpeakingReviewView: View {
    let model: SpeakingReviewViewModel
    let askTutor: () -> Void

    @State private var clips = ClipPlayer()

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    Text(model.title)
                        .font(.toeflyTitle2)
                        .foregroundStyle(Color.toefly.ink)
                        .accessibilityAddTraits(.isHeader)
                    status
                    if !model.isChecking {
                        if let sounds = model.soundsText {
                            Label(sounds, systemImage: "waveform")
                                .font(.toeflyBodyStrong)
                                .foregroundStyle(Color.toefly.ink)
                                .accessibilityIdentifier("speaking-sounds")
                        }
                        ForEach(model.rows) { row in
                            rowCard(row)
                        }
                    }
                    Button(action: askTutor) { ButtonLabel(title: "Ask tutor", systemImage: "sparkles") }
                        .buttonStyle(.toefly(.secondary, block: true))
                        .accessibilityIdentifier("speaking-ask-tutor")
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle("Review")
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.load() }
        .onDisappear { clips.stop() }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("speaking-review")
    }

    @ViewBuilder private var status: some View {
        if model.isChecking {
            Card(large: true) {
                Label("Checking your answers… usually under a minute", systemImage: "hourglass")
                    .font(.toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.ink)
                if model.isSlow {
                    Text("This takes longer than usual. We'll notify you when it's ready.")
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                }
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("speaking-checking")
        } else if model.isDeferred {
            Banner(
                kind: .warning,
                text: "AI feedback is delayed. Your answers are saved and will be checked automatically.",
            )
        } else if let score = model.scoreText {
            RubricCard(score: score, criteria: model.criteria)
            if let evaluation = model.evaluation {
                SummaryCards(strengths: evaluation.strengths, priorities: evaluation.priorities)
            }
        }
    }

    private func rowCard(_ row: SpeakingReviewViewModel.Row) -> some View {
        Card {
            Overline(text: model.label(row))
            if model.isInterview {
                Text(row.item.text).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
            }
            if let words = row.pronunciation?.words, !words.isEmpty {
                PronunciationText(words: words)
            } else if !model.isInterview {
                Text(row.item.text).font(.toeflyBodyLarge).foregroundStyle(Color.toefly.ink)
            }
            if let transcript = row.transcript, model.isInterview {
                Text(transcript.text).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
            }
            if let fluency = model.fluencyText(row) {
                Text(fluency).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
            HStack(spacing: Space.s2) {
                if let reference = row.item.audioURL {
                    clipButton("Model", url: reference)
                }
                if row.audioDeleted {
                    Text("Recording deleted after 90 days").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                } else if let mine = row.audioURL {
                    clipButton("You", url: mine)
                }
            }
            if let answer = row.item.modelAnswer {
                Text("Sample answer: \(answer.text)").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("speaking-row-\(row.item.ordinal)")
    }

    private func clipButton(_ title: String, url: URL) -> some View {
        Button {
            clips.toggle(url)
        } label: {
            ButtonLabel(title: title, systemImage: clips.playing == url ? "stop.fill" : "play.fill")
        }
        .buttonStyle(.toefly(.secondary, size: .sm))
        .accessibilityLabel(clips.playing == url ? "Stop \(title)" : "Play \(title)")
    }
}

/// PronunciationText (docs/07-ux-ui.md §3.14): every word marked by its accuracy, never by color alone, and a card
/// with the phonemes on tap.
struct PronunciationText: View {
    let words: [AssessedWord]

    /// The word whose phoneme card is open.
    private struct Selection: Identifiable {
        let id: Int
        let word: AssessedWord
    }

    @State private var selected: Selection?

    var body: some View {
        FlowLayout(spacing: Space.s1) {
            ForEach(Array(words.enumerated()), id: \.offset) { index, word in
                // Only the words to work on open the phoneme card (AC-11.04.2); each keeps a 44 pt target.
                if word.tone == .good {
                    wordText(word).frame(minHeight: 44)
                } else {
                    Button {
                        selected = Selection(id: index, word: word)
                    } label: {
                        wordText(word).frame(minWidth: 44, minHeight: 44).contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(spoken(word))
                }
            }
        }
        .popover(item: $selected) { selection in
            let word = selection.word
            VStack(alignment: .leading, spacing: Space.s2) {
                Text(word.word).font(.toeflyTitle3)
                Text("accuracy \(Int(word.accuracy))").font(.toeflyBody)
                ForEach(Array(word.phonemes.enumerated()), id: \.offset) { _, phoneme in
                    Text("/\(phoneme.ipa)/ \(Int(phoneme.score))")
                        .font(.toeflyBody)
                        .foregroundStyle(phoneme.score < 60 ? Color.toefly.danger : Color.toefly.ink)
                }
            }
            .padding(Space.s4)
            .presentationCompactAdaptation(.popover)
        }
        .accessibilityElement(children: .contain)
    }

    private func wordText(_ word: AssessedWord) -> some View {
        let tone = word.tone
        return Text(word.word)
            .font(.toeflyBodyLarge)
            .italic(tone == .insertion)
            .strikethrough(tone == .omission, color: Color.toefly.inkSubtle)
            .underline(tone == .fair || tone == .poor, pattern: tone == .poor ? .solid : .dash, color: color(tone))
            .foregroundStyle(tone == .omission ? Color.toefly.inkSubtle : Color.toefly.ink)
            .padding(.horizontal, 2)
            .background(tone == .poor ? Color.toefly.dangerSoft : .clear, in: .rect(cornerRadius: Radius.xs))
    }

    private func color(_ tone: WordTone) -> Color {
        tone == .poor ? Color.toefly.danger : Color.toefly.warning
    }

    private func spoken(_ word: AssessedWord) -> String {
        switch word.tone {
        case .good: word.word
        case .fair: "\(word.word), accuracy \(Int(word.accuracy)), could be clearer"
        case .poor: "\(word.word), accuracy \(Int(word.accuracy)), practice this word"
        case .omission: "\(word.word), missed"
        case .insertion: "\(word.word), extra word"
        }
    }
}
