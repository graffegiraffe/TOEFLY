import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// A word tapped in a text (AC-15.01.1).
struct TappedWord: Identifiable, Hashable {
    let term: String
    let sentence: String?

    var id: String {
        term + "|" + (sentence ?? "")
    }
}

/// The text of a Reading set where every word is a link: a tap opens its card (AC-15.01.1). VoiceOver reads the text
/// as one paragraph and offers the words with the links rotor.
struct TappableReadingText: View {
    let paragraphs: [String]
    let onTap: (TappedWord) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s3) {
            ForEach(Array(paragraphs.enumerated()), id: \.offset) { _, paragraph in
                Text(Self.linked(paragraph))
                    .font(.toeflyBodyLarge)
                    .foregroundStyle(Color.toefly.ink)
                    .tint(Color.toefly.ink)
                    .fixedSize(horizontal: false, vertical: true)
                    .environment(\.openURL, OpenURLAction { url in
                        let term = url.host(percentEncoded: false) ?? ""
                        if let word = WordLookupViewModel.term(term) {
                            onTap(TappedWord(
                                term: word,
                                sentence: WordLookupViewModel.sentence(in: paragraph, around: word),
                            ))
                        }
                        return .handled
                    })
            }
        }
        .accessibilityIdentifier("reading-text")
    }

    /// Every word becomes a `toefly-word://<word>` link; spaces and punctuation stay plain.
    static func linked(_ text: String) -> AttributedString {
        var result = AttributedString()
        var word = ""
        func flush() {
            guard !word.isEmpty else { return }
            var part = AttributedString(word)
            let encoded = word.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? word
            part.link = URL(string: "toefly-word://\(encoded)")
            result += part
            word = ""
        }
        for character in text {
            if character.isLetter || ((character == "'" || character == "’" || character == "-") && !word.isEmpty) {
                word.append(character)
            } else {
                flush()
                result += AttributedString(String(character))
            }
        }
        flush()
        return result
    }
}

/// The sheet of a tapped word; its model lives in `@State`, so a redraw of the screen keeps the loaded card.
struct WordLookupSheet: View {
    @State private var model: WordLookupViewModel?

    init(make: () -> WordLookupViewModel?) {
        _model = State(initialValue: make())
    }

    var body: some View {
        if let model {
            WordLookupView(model: model)
        }
    }
}

/// The card of a tapped word (AC-15.01.1–3): definition, part of speech, example, Russian, IPA and "Save word".
struct WordLookupView: View {
    let model: WordLookupViewModel

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s3) {
                    content
                }
                .padding(Space.s5)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", systemImage: "xmark") { dismiss() }
                        .accessibilityIdentifier("word-card-close")
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("word-card")
        .task { await model.load() }
    }

    @ViewBuilder private var content: some View {
        switch model.state {
        case .loading:
            Text(model.term).font(.toeflyTitle2).foregroundStyle(Color.toefly.ink)
            Skeleton(height: 80)
        case let .failed(error):
            Text(model.term).font(.toeflyTitle2).foregroundStyle(Color.toefly.ink)
            ErrorState(error: error) { Task { await model.load() } }
        case let .card(card):
            HStack(alignment: .firstTextBaseline, spacing: Space.s2) {
                Text(card.lemma)
                    .font(.toeflyTitle2)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("word-card-lemma")
                if let pos = card.data.partOfSpeech {
                    Text(pos).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                }
                if let ipa = card.data.ipa {
                    Text(ipa).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                }
            }
            if card.available {
                if let definition = card.data.definition {
                    Text(definition).font(.toeflyBodyLarge).foregroundStyle(Color.toefly.ink)
                }
                if let translation = card.data.translation {
                    Text(translation).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
                }
                if let example = card.data.example {
                    Text(example).font(.toeflyBody).italic().foregroundStyle(Color.toefly.inkMuted)
                }
            } else {
                Text("The dictionary has no card for this word yet. You can still save it.")
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
            if let saved = model.savedText {
                Label(saved, systemImage: "checkmark.circle.fill")
                    .font(.toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.success)
                    .accessibilityIdentifier("word-card-saved")
            } else {
                Button {
                    Task { await model.save() }
                } label: {
                    ButtonLabel(title: "Save word", systemImage: "plus", isLoading: model.saving)
                }
                .buttonStyle(.toefly(.primary, block: true))
                .disabled(!model.canSave)
                .accessibilityIdentifier("word-card-save")
            }
            if let error = model.error {
                Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
            }
        }
    }
}

/// "Key words" under the review of a Reading or Listening set (AC-15.02.1, AC-15.02.2); hidden while AI is out. The
/// screen that shows it loads the model.
struct KeyWordsView: View {
    let model: KeyWordsViewModel

    var body: some View {
        if !model.words.isEmpty {
            Card {
                Overline(text: "Key words", systemImage: "sparkles")
                ForEach(model.words, id: \.lemma) { word in
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(alignment: .firstTextBaseline, spacing: Space.s2) {
                            Text(word.lemma).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                            if let pos = word.partOfSpeech {
                                Text(pos).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                            }
                        }
                        if let definition = word.definition {
                            Text(definition).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
                if let added = model.addedText {
                    Text(added)
                        .font(.toeflyCaption.weight(.semibold))
                        .foregroundStyle(Color.toefly.success)
                        .accessibilityIdentifier("key-words-added")
                } else {
                    Button {
                        Task { await model.addAll() }
                    } label: {
                        ButtonLabel(title: "Add all", systemImage: "plus", isLoading: model.adding)
                    }
                    .buttonStyle(.toefly(.secondary))
                    .disabled(model.adding)
                    .accessibilityIdentifier("key-words-add-all")
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("key-words")
        }
    }
}
