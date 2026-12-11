import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Settings → Profile (docs/07-ux-ui.md §5.19): the name, the email to read, the account console.
struct ProfileSettingsScreen: View {
    @State private var model: ProfileSettingsViewModel?
    private let consoleURL: URL

    init(app: AppModel) {
        _model = State(initialValue: app.profileSettingsModel())
        consoleURL = app.configuration.oidc.issuer.appending(path: "account")
    }

    var body: some View {
        if let model {
            ProfileSettingsView(model: model, consoleURL: consoleURL)
        }
    }
}

struct ProfileSettingsView: View {
    @Bindable var model: ProfileSettingsViewModel
    let consoleURL: URL

    var body: some View {
        SettingsForm(title: "Profile", id: "settings-profile-page") {
            if case let .failed(error) = model.loadState {
                ErrorState(error: error) { Task { await model.load() } }
            }
            Card {
                Text("Name").font(.toeflyOverline).foregroundStyle(Color.toefly.inkMuted)
                TextField("Your name", text: $model.name)
                    .textContentType(.name)
                    .font(.toeflyBody)
                    .padding(Space.s3)
                    .background(Color.toefly.surfaceSunken, in: .rect(cornerRadius: Radius.sm))
                    .accessibilityLabel("Name")
                    .accessibilityIdentifier("settings-name")
                VStack(alignment: .leading, spacing: Space.s3) {
                    Text("Email").font(.toeflyOverline).foregroundStyle(Color.toefly.inkMuted)
                    Text(model.email).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                }
                .accessibilityElement(children: .combine)
                Link("Change in account settings", destination: consoleURL)
                    .font(.toeflyCaption)
                    .frame(minHeight: 44, alignment: .leading)
                    .contentShape(.rect)
                    .accessibilityIdentifier("settings-email-console")
            }
            SaveMessage(text: model.message)
            Button {
                Task { await model.save() }
            } label: {
                ButtonLabel(title: "Save changes", isLoading: model.saving)
            }
            .buttonStyle(.toefly(.primary, block: true))
            .disabled(!model.canSave)
            .accessibilityIdentifier("settings-save")
        }
        .task { await model.load() }
    }
}

/// Settings → Goal and schedule of a learner (US-02.05).
struct GoalSettingsScreen: View {
    @State private var model: GoalSettingsViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.goalSettingsModel())
    }

    var body: some View {
        if let model {
            GoalSettingsView(model: model)
        }
    }
}

struct GoalSettingsView: View {
    @Bindable var model: GoalSettingsViewModel

    var body: some View {
        SettingsForm(title: "Goal and schedule", id: "settings-goal-page") {
            if case let .failed(error) = model.loadState {
                ErrorState(error: error) { Task { await model.load() } }
            }
            goal
            schedule
            learning
            if model.appliesNextWeek {
                Banner(kind: .info, text: "Changes apply from next week. Your current week stays as it is.")
                    .accessibilityIdentifier("settings-next-week")
            }
            SaveMessage(text: model.message)
            Button {
                Task { await model.save() }
            } label: {
                ButtonLabel(title: "Save changes", isLoading: model.saving)
            }
            .buttonStyle(.toefly(.primary, block: true))
            .accessibilityIdentifier("settings-save")
        }
        .task { await model.load() }
    }

    private var goal: some View {
        Card {
            Picker("Target score", selection: $model.target) {
                ForEach(GoalSettingsViewModel.targets, id: \.self) { band in
                    Text(band.formatted(.number.precision(.fractionLength(1)))).tag(band)
                }
            }
            .accessibilityIdentifier("settings-target")
            Toggle("I have an exam date", isOn: $model.examBooked)
                // The label reaches the bare switch inside the toggle too (iOS 26), as on Settings → Notifications.
                .accessibilityLabel("I have an exam date")
                .accessibilityIdentifier("settings-exam-booked")
            if model.examBooked {
                DatePicker("Exam date", selection: $model.examDate, in: Date()..., displayedComponents: .date)
                    .accessibilityIdentifier("settings-exam-date")
                Text("Changing your date rebuilds future weeks.")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
        }
        .font(.toeflyBody)
    }

    private var schedule: some View {
        Card {
            Picker("Minutes per day", selection: $model.minutesPerDay) {
                ForEach(GoalSettingsViewModel.minutes, id: \.self) { Text("\($0) min").tag($0) }
            }
            .accessibilityIdentifier("settings-minutes")
            DatePicker("Study time", selection: $model.studyTime, displayedComponents: .hourAndMinute)
                .accessibilityIdentifier("settings-study-time")
            HStack {
                Text("Time zone")
                Spacer()
                Text(model.timezone).foregroundStyle(Color.toefly.inkMuted)
            }
            .accessibilityElement(children: .combine)
        }
        .font(.toeflyBody)
    }

    private var learning: some View {
        Card {
            Picker("Explanations in", selection: $model.language) {
                Text("English").tag(ExplanationLanguage.en)
                Text("Russian").tag(ExplanationLanguage.ru)
            }
            .pickerStyle(.segmented)
            .accessibilityIdentifier("settings-language")
            Text("The language of AI explanations and the tutor chat.")
                .font(.toeflyCaption)
                .foregroundStyle(Color.toefly.inkMuted)
        }
    }
}

/// Settings → Appearance (docs/07-ux-ui.md §5.19).
struct AppearanceSettingsScreen: View {
    @State private var model: AppearanceSettingsViewModel

    init(app: AppModel) {
        _model = State(initialValue: app.appearanceSettingsModel())
    }

    var body: some View {
        SettingsForm(title: "Appearance", id: "settings-appearance-page") {
            Card {
                Picker("Theme", selection: $model.choice) {
                    ForEach(AppearanceChoice.allCases, id: \.self) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                .accessibilityIdentifier("settings-theme")
                Text("System follows the light or dark mode of your iPhone. Reduce Transparency is in iOS Settings.")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
        }
    }
}

/// Settings → Account (docs/07-ux-ui.md §5.19): "Sign out of all devices"; password, two-factor sign-in and linked
/// accounts in the Keycloak account console.
struct AccountSettingsScreen: View {
    @State private var model: AccountSettingsViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.accountSettingsModel())
    }

    var body: some View {
        if let model {
            AccountSettingsView(model: model)
        }
    }
}

struct AccountSettingsView: View {
    @Bindable var model: AccountSettingsViewModel
    @Environment(\.openURL) private var openURL

    var body: some View {
        SettingsForm(title: "Account", id: "settings-account-page") {
            Card {
                Text(
                    "Password, two-factor sign-in and the Google or Apple accounts you sign in with are managed "
                        + "in your TOEFLY account.",
                )
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.ink)
                Button {
                    openURL(model.consoleURL)
                } label: {
                    ButtonLabel(title: "Open account settings", systemImage: "arrow.up.forward.square")
                }
                .buttonStyle(.toefly(.secondary, block: true))
                .accessibilityIdentifier("settings-console")
            }
            Card {
                Text("Signs you out on this iPhone, on the web and on every other device.")
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.ink)
                if let message = model.message {
                    Text(message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
                }
                Button {
                    model.isConfirming = true
                } label: {
                    ButtonLabel(title: "Sign out of all devices", isLoading: model.working)
                }
                .buttonStyle(.toefly(.ghost, block: true))
                .accessibilityIdentifier("settings-sign-out-everywhere")
            }
        }
        .alert("Sign out of all devices?", isPresented: $model.isConfirming) {
            Button("Sign out everywhere", role: .destructive) { Task { await model.signOutEverywhere() } }
            Button("Cancel", role: .cancel) {}
        }
    }
}
