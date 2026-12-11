import SwiftUI
import ToeflyCore
import ToeflyFeatures
import UIKit

/// Invitations (docs/07-ux-ui.md §5.26, US-22.02): seats, "Invite student", the code to copy and the link to share,
/// the list with "Revoke". TOEFLY sends nothing in the tutor's name (AC-22.02.3).
struct InvitationsView: View {
    @Bindable var model: InvitationsViewModel

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, Space.s8)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle("Invitations")
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.load() }
        .alert("Revoke this invitation?", isPresented: revoking) {
            Button("Revoke", role: .destructive) {
                if let invitation = model.revoking {
                    Task { await model.revoke(invitation) }
                }
            }
            Button("Keep", role: .cancel) {}
        } message: {
            Text("The code and the link stop working at once. Students who joined stay.")
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("invitations")
    }

    private var revoking: Binding<Bool> {
        let model = model
        return Binding(get: { model.revoking != nil }, set: {
            if !$0 {
                model.revoking = nil
            }
        })
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 120)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            if let workspace = model.workspace {
                Text(workspace.seatsText)
                    .font(.toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .accessibilityIdentifier("invitations-seats")
            }
            if let note = model.seatsNote {
                Banner(kind: .warning, text: note)
            }
            if let created = model.created {
                CreatedInvitation(invitation: created, shareText: model.shareText(created))
            }
            if let error = model.error {
                Banner(kind: .danger, text: error.message)
            }
            Button {
                Task { await model.invite() }
            } label: {
                ButtonLabel(title: "Invite student", systemImage: "person.badge.plus", isLoading: model.working)
            }
            .buttonStyle(.toefly(.primary, block: true))
            .disabled(!model.canInvite || model.working)
            .accessibilityIdentifier("invitations-create")
            Text("Your invitations").font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
                .accessibilityAddTraits(.isHeader)
            ForEach(model.invitations) { invitation in
                InvitationRow(invitation: invitation) { model.revoking = invitation }
            }
        }
    }
}

/// The new code, large, with "Copy code" and the system share sheet with the link (AC-22.02.3).
private struct CreatedInvitation: View {
    let invitation: Invitation
    let shareText: String
    @State private var copied = false

    var body: some View {
        Card(large: true) {
            Overline(text: "New invitation")
            Text(invitation.formattedCode)
                .font(.system(.largeTitle, design: .monospaced).weight(.bold))
                .foregroundStyle(Color.toefly.ink)
                .speechSpellsOutCharacters()
                .accessibilityIdentifier("invitations-code")
            Text("Valid until \(invitation.expiresAt.formatted(.dateTime.month(.abbreviated).day()))")
                .font(.toeflyCaption)
                .foregroundStyle(Color.toefly.inkMuted)
            HStack(spacing: Space.s2) {
                Button {
                    UIPasteboard.general.string = invitation.code
                    copied = true
                } label: {
                    ButtonLabel(title: copied ? "Copied" : "Copy code", systemImage: "doc.on.doc")
                }
                .buttonStyle(.toefly(.secondary, block: true))
                .accessibilityIdentifier("invitations-copy")
                ShareLink(item: shareText) {
                    ButtonLabel(title: "Share", systemImage: "square.and.arrow.up")
                }
                .buttonStyle(.toefly(.secondary, block: true))
                .accessibilityIdentifier("invitations-share")
            }
        }
    }
}

private struct InvitationRow: View {
    let invitation: Invitation
    let revoke: () -> Void

    var body: some View {
        HStack(spacing: Space.s3) {
            VStack(alignment: .leading, spacing: 2) {
                Text(invitation.formattedCode)
                    .font(.toeflyBodyStrong.monospaced())
                    .foregroundStyle(Color.toefly.ink)
                Text("\(invitation.status.label) · \(invitation.usesCount) of \(invitation.maxUses) used")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
            .accessibilityElement(children: .combine)
            Spacer(minLength: Space.s2)
            if invitation.status == .pending {
                Button("Revoke", action: revoke)
                    .buttonStyle(.toefly(.ghost, size: .sm))
                    .accessibilityLabel("Revoke \(invitation.formattedCode)")
                    .accessibilityIdentifier("invitations-revoke")
            }
        }
        .padding(Space.s3)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
        .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
        // `.contain` keeps the identifier of Revoke: on a plain stack the row's identifier replaces it.
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("invitations-row")
    }
}
