import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Settings → Privacy (US-31.01–31.04): consents, what external AI receives, "Export my data", "Delete my account".
struct PrivacySettingsScreen: View {
    @State private var model: PrivacySettingsViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.privacySettingsModel())
    }

    var body: some View {
        if let model {
            PrivacySettingsView(model: model)
        }
    }
}

struct PrivacySettingsView: View {
    @Bindable var model: PrivacySettingsViewModel

    var body: some View {
        SettingsForm(title: "Privacy", id: "settings-privacy-page") {
            if case let .failed(error) = model.loadState {
                ErrorState(error: error) { Task { await model.load() } }
            }
            consents
            Card {
                Text("AI processing").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                Text(model.aiDisclosure)
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .accessibilityIdentifier("settings-ai-disclosure")
            }
            ExportCard(model: model)
            DeleteAccountCard(model: model)
        }
        .task { await model.load() }
    }

    private var consents: some View {
        Card {
            Text("Consents").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
            ForEach(PrivacySettingsViewModel.toggles, id: \.self) { type in
                ConsentToggle(model: model, type: type)
            }
            SaveMessage(text: model.message)
        }
    }
}

/// A consent switch that saves at once, with the date it was given (AC-31.01.2).
private struct ConsentToggle: View {
    let model: PrivacySettingsViewModel
    let type: ConsentType

    var body: some View {
        Toggle(isOn: binding) {
            VStack(alignment: .leading, spacing: 2) {
                Text(model.title(type)).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                if let detail = model.detail(type) {
                    Text(detail).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                }
            }
        }
        // The label reaches the bare switch inside the toggle too (iOS 26); the date of the consent stays in it.
        .accessibilityLabel(model.detail(type).map { "\(model.title(type)), \($0)" } ?? model.title(type))
        .accessibilityIdentifier("settings-consent-\(type.rawValue)")
    }

    private var binding: Binding<Bool> {
        let model = model
        let type = type
        return Binding(
            get: { model.isGranted(type) },
            set: { granted in Task { await model.set(type, granted: granted) } },
        )
    }
}

/// "Export my data" (US-31.03): a JSON archive by email; once a day.
private struct ExportCard: View {
    let model: PrivacySettingsViewModel

    var body: some View {
        Card {
            Text("Export my data").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
            Text("A ZIP of JSON files with everything TOEFLY keeps about you. We email you a link within 24 hours.")
                .font(.toeflyCaption)
                .foregroundStyle(Color.toefly.inkMuted)
            if let text = model.exportText {
                Banner(kind: .info, text: text, systemImage: "shippingbox")
                    .accessibilityIdentifier("settings-export-status")
            }
            Button("Export my data") { Task { await model.requestExport() } }
                .buttonStyle(.toefly(.secondary, block: true))
                .accessibilityIdentifier("settings-export")
        }
    }
}

/// "Delete my account" (US-31.04): the word DELETE, the App Store warning and a fresh sign-in when needed.
private struct DeleteAccountCard: View {
    @Bindable var model: PrivacySettingsViewModel

    var body: some View {
        Card {
            Text("Delete my account").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
            Text(model.deletionNote).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            if model.hasAppStoreSubscription {
                Banner(
                    kind: .warning,
                    text: "Cancel your subscription in App Store settings — we can't cancel it for you.",
                )
                .accessibilityIdentifier("settings-app-store-warning")
            }
            TextField("Type DELETE", text: $model.confirmation)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
                .font(.toeflyBody)
                .padding(Space.s3)
                .background(Color.toefly.surfaceSunken, in: .rect(cornerRadius: Radius.sm))
                .accessibilityLabel("Type DELETE to confirm")
                .accessibilityIdentifier("settings-delete-confirmation")
            status
            Button(role: .destructive) {
                Task { await model.delete() }
            } label: {
                ButtonLabel(title: "Delete my account", isLoading: model.deletion == .deleting)
            }
            .buttonStyle(.toefly(.destructive, block: true))
            .disabled(!model.canDelete)
            .accessibilityIdentifier("settings-delete")
        }
    }

    @ViewBuilder private var status: some View {
        switch model.deletion {
        case .needsSignIn:
            Banner(kind: .warning, text: "For your safety, sign in again to delete your account.")
            Button("Sign in again") { Task { await model.signInAgain() } }
                .buttonStyle(.toefly(.secondary, block: true))
                .accessibilityIdentifier("settings-sign-in-again")
        case let .failed(message):
            Banner(kind: .danger, text: message)
        case .idle, .deleting:
            EmptyView()
        }
    }
}
