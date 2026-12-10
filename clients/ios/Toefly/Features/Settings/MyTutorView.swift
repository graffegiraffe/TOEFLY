import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Settings → My tutor of a learner (US-26.01, US-22.03).
struct MyTutorScreen: View {
    @State private var model: MyTutorViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.myTutorModel())
    }

    var body: some View {
        if let model {
            MyTutorView(model: model)
        }
    }
}

struct MyTutorView: View {
    @Bindable var model: MyTutorViewModel

    var body: some View {
        SettingsForm(title: "My tutor", id: "settings-my-tutor-page") {
            switch model.stage {
            case .loading:
                Skeleton(height: 120)
            case let .failed(error):
                ErrorState(error: error) { Task { await model.load() } }
            case let .enrolled(enrollment):
                EnrolledCard(model: model, enrollment: enrollment)
            case .enterCode:
                CodeCard(model: model)
            case let .consent(preview):
                ConsentCard(model: model, preview: preview)
            }
            if let message = model.message {
                Banner(kind: .info, text: message).accessibilityIdentifier("my-tutor-message")
            }
        }
        .task { await model.load() }
        .alert("Leave your tutor?", isPresented: $model.isConfirmingLeave) {
            Button("Leave tutor", role: .destructive) { Task { await model.leave() } }
            Button("Stay", role: .cancel) {}
        } message: {
            Text("Your tutor will no longer see your progress. Your weeks, work and comments stay with you.")
        }
        .alert("Change your tutor?", isPresented: $model.isConfirmingReplace) {
            Button("Leave and join", role: .destructive) { Task { await model.join(replacingCurrent: true) } }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text(model.replaceQuestion)
        }
    }
}

/// The tutor, the date and what they see, with "Leave tutor" (AC-26.01.1).
private struct EnrolledCard: View {
    let model: MyTutorViewModel
    let enrollment: Enrollment

    var body: some View {
        Card(large: true) {
            Text(enrollment.tutorName)
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityIdentifier("my-tutor-name")
            Text(model.since(enrollment)).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            ScopeList(title: "Your tutor sees", scopes: enrollment.scopes.map(\.label))
            ScopeList(
                title: "Your tutor never sees",
                scopes: [HiddenFromTutor.tutorChat.label, HiddenFromTutor.payments.label],
            )
            Button("Leave tutor") { model.isConfirmingLeave = true }
                .buttonStyle(.toefly(.ghost, block: true))
                .accessibilityIdentifier("my-tutor-leave")
            Button("Join another tutor") { model.changeTutor() }
                .buttonStyle(.toefly(.ghost, block: true))
                .accessibilityIdentifier("my-tutor-change")
        }
    }
}

/// The code or the link of an invitation (AC-22.03.1).
private struct CodeCard: View {
    @Bindable var model: MyTutorViewModel

    var body: some View {
        Card(large: true) {
            Text("Join your tutor").font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
            Text("Enter the 8-character code or paste the link your tutor sent you.")
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.inkMuted)
            TextField("K7F2-9QXA", text: $model.code)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
                .font(.toeflyBody.monospaced())
                .padding(Space.s3)
                .background(Color.toefly.surfaceSunken, in: .rect(cornerRadius: Radius.sm))
                .accessibilityLabel("Invitation code or link")
                .accessibilityIdentifier("my-tutor-code")
            Button {
                Task { await model.lookUp() }
            } label: {
                ButtonLabel(title: "Continue", isLoading: model.working)
            }
            .buttonStyle(.toefly(.primary, block: true))
            .disabled(model.code.isEmpty || model.working)
            .accessibilityIdentifier("my-tutor-continue")
            if model.current != nil {
                Button("Cancel") { model.cancelJoin() }
                    .buttonStyle(.toefly(.ghost, block: true))
            }
        }
    }
}

/// The tutor card and the consent before "Join" (AC-22.03.1).
private struct ConsentCard: View {
    let model: MyTutorViewModel
    let preview: InvitationPreview

    var body: some View {
        Card(large: true) {
            Text("\(preview.tutorName) invited you to TOEFLY")
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityIdentifier("my-tutor-invited")
            if let bio = preview.tutorBio {
                Text(bio).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
            }
            ScopeList(title: "Your tutor will see", scopes: preview.scopes.map(\.label))
            ScopeList(title: "Your tutor will not see", scopes: preview.hiddenFromTutor.map(\.label))
            Button {
                Task { await model.join() }
            } label: {
                ButtonLabel(title: "Join", isLoading: model.working)
            }
            .buttonStyle(.toefly(.primary, block: true))
            .accessibilityIdentifier("my-tutor-join")
            Button("Cancel") { model.cancelJoin() }
                .buttonStyle(.toefly(.ghost, block: true))
                .accessibilityIdentifier("my-tutor-cancel")
        }
    }
}

private struct ScopeList: View {
    let title: String
    let scopes: [String]

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s1) {
            Text(title).font(.toeflyCaption.weight(.semibold)).foregroundStyle(Color.toefly.inkMuted)
            ForEach(scopes, id: \.self) { scope in
                Label(scope, systemImage: "checkmark").font(.toeflyCaption).foregroundStyle(Color.toefly.ink)
            }
        }
        .accessibilityElement(children: .combine)
    }
}
