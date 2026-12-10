import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Word detail (docs/07-ux-ui.md §5.14): the word, IPA, the definition, the Russian translation, the sentences it was
/// met in, the note, "Suspend" and "Delete" with a confirmation (AC-15.06.2).
struct WordDetailView: View {
    @Bindable var model: WordDetailViewModel

    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var translation = ""
    @State private var note = ""

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .navigationTitle(model.entry?.lemma ?? "Word")
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("word-detail")
        .task {
            await model.load()
            translation = model.entry?.data.translation ?? ""
            note = model.entry?.note ?? ""
        }
        .onChange(of: model.loadState) { _, state in
            if state == .deleted {
                dismiss()
            }
        }
        .alert("Delete this word?", isPresented: $model.isConfirmingDelete) {
            Button("Cancel", role: .cancel) {}
            Button("Delete", role: .destructive) { Task { await model.delete() } }
                .accessibilityIdentifier("word-delete-confirm")
        } message: {
            Text("The word and its review card are removed from your dictionary.")
        }
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading, .deleted:
            Skeleton(height: 160)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            if let entry = model.entry {
                header(entry)
                if !model.examples.isEmpty {
                    examples
                }
                form
                actions(entry)
            }
        }
    }

    private func header(_ entry: VocabularyEntry) -> some View {
        Card(large: true) {
            // At the accessibility sizes the IPA goes under the word, which then keeps its line whole.
            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.s1))
                : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: Space.s2))
            layout {
                Text(entry.lemma)
                    .font(.toeflyTitle1)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("word-lemma")
                if let ipa = entry.data.ipa {
                    Text(ipa).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
                }
            }
            HStack(spacing: Space.s2) {
                if let pos = entry.data.partOfSpeech {
                    Pill(text: pos, style: .muted)
                }
                Pill(text: model.statusText, style: entry.card.suspended ? .muted : .accent)
                    .accessibilityIdentifier("word-status")
                StabilityDots(count: model.dots, status: model.statusText)
            }
            Text(entry.data.definition ?? "The definition is on its way.")
                .font(.toeflyBodyLarge)
                .foregroundStyle(Color.toefly.ink)
            if let translation = entry.data.translation {
                Text(translation)
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .environment(\.locale, Locale(identifier: "ru"))
            }
        }
    }

    private var examples: some View {
        Card {
            Overline(text: "Examples")
            ForEach(Array(model.examples.enumerated()), id: \.offset) { _, example in
                VStack(alignment: .leading, spacing: 2) {
                    Text(example.sentence)
                        .font(.toeflyBody)
                        .italic()
                        .foregroundStyle(example.source == nil ? Color.toefly.inkMuted : Color.toefly.ink)
                    if let source = example.source {
                        Text("from: \(source)").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                    }
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("word-example")
            }
        }
    }

    private var form: some View {
        Card {
            Overline(text: "Your notes")
            TextField("Translation", text: $translation)
                .textFieldStyle(.roundedBorder)
                .accessibilityIdentifier("word-translation")
            TextField("Note", text: $note, axis: .vertical)
                .lineLimit(1 ... 4)
                .textFieldStyle(.roundedBorder)
                .accessibilityIdentifier("word-note")
            if let error = model.error {
                Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
            }
            Button {
                Task {
                    await model.save(translation: translation, note: note)
                    translation = model.entry?.data.translation ?? ""
                    note = model.entry?.note ?? ""
                }
            } label: {
                ButtonLabel(title: "Save", systemImage: "checkmark", isLoading: model.saving)
            }
            .buttonStyle(.toefly(.secondary))
            .disabled(model.saving)
            .accessibilityIdentifier("word-save")
        }
    }

    private func actions(_ entry: VocabularyEntry) -> some View {
        VStack(spacing: Space.s2) {
            Button {
                Task { await model.toggleSuspended() }
            } label: {
                ButtonLabel(
                    title: entry.card.suspended ? "Resume reviews" : "Suspend",
                    systemImage: entry.card.suspended ? "play.circle" : "pause.circle",
                )
            }
            .buttonStyle(.toefly(.secondary, block: true))
            .disabled(model.saving)
            .accessibilityIdentifier("word-suspend")
            Button("Delete", role: .destructive) { model.isConfirmingDelete = true }
                .buttonStyle(.toefly(.ghost, block: true))
                .accessibilityIdentifier("word-delete")
        }
    }
}

/// A Collins Vocabulary unit (AC-15.04.1, AC-15.04.2): the table of its words and "Add N words to my dictionary".
struct WordSetView: View {
    let model: WordSetViewModel

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle(model.title)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("word-set")
        .task { await model.load() }
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 120)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            if let set = model.wordSet {
                Text(model.title)
                    .font(.toeflyTitle1)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(set.summary.countsText).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
                if let enroll = model.enrollTitle {
                    Button {
                        Task { await model.enroll() }
                    } label: {
                        ButtonLabel(title: enroll, systemImage: "plus", isLoading: model.enrolling)
                    }
                    .buttonStyle(.toefly(.primary, block: true))
                    .disabled(model.enrolling)
                    .accessibilityIdentifier("word-set-enroll")
                }
                if let message = model.message {
                    Banner(kind: .info, text: message, systemImage: "checkmark.circle")
                        .accessibilityIdentifier("word-set-message")
                }
                if let error = model.error {
                    Banner(kind: .danger, text: error.message)
                }
                VStack(spacing: Space.s2) {
                    ForEach(set.words, id: \.lemma) { word in
                        Card {
                            HStack(alignment: .firstTextBaseline, spacing: Space.s2) {
                                Text(word.lemma).font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
                                Text(word.partOfSpeech).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                                if let ipa = word.ipa {
                                    Text(ipa).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                                }
                            }
                            Text(word.definition).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                            if let example = word.example, !example.isEmpty {
                                Text(example).font(.toeflyBody).italic().foregroundStyle(Color.toefly.inkMuted)
                            }
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
            }
        }
    }
}
