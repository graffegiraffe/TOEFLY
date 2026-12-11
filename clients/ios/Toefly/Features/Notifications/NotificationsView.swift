import SwiftUI
import ToeflyCore
import ToeflyFeatures
import UIKit

/// The bell of the toolbar with the number of unread notifications (AC-19.08.1).
struct NotificationBell: View {
    let app: AppModel

    var body: some View {
        Button {
            app.isNotificationsPresented = true
        } label: {
            // One badge, the number; its size stops at Large so the toolbar does not cut it at AX sizes.
            Image(systemName: "bell")
                .overlay(alignment: .topTrailing) {
                    if app.unreadCount > 0 {
                        Text("\(app.unreadCount)")
                            .font(.caption2.weight(.bold))
                            .dynamicTypeSize(...DynamicTypeSize.large)
                            .foregroundStyle(.white)
                            .padding(.horizontal, 4)
                            .background(Color.toefly.dangerSolid, in: .capsule)
                            .offset(x: 8, y: -4)
                            .accessibilityHidden(true)
                    }
                }
        }
        .accessibilityLabel(app.unreadCount > 0 ? "Notifications, \(app.unreadCount) unread" : "Notifications")
        .accessibilityIdentifier("notifications-bell")
    }
}

/// The notifications center as a sheet, its model in `@State`.
struct NotificationsHost: View {
    @State private var model: NotificationsViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.notificationCenterModel())
    }

    var body: some View {
        if let model {
            NotificationsView(model: model)
        }
    }
}

/// Notifications center (docs/07-ux-ui.md §5.18, US-19.08): the in-app feed by day, the unread dot, "Mark all as read";
/// a notification opens its screen.
struct NotificationsView: View {
    let model: NotificationsViewModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    content
                }
                .padding(Space.s4)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
            .background(Color.toefly.canvas)
            .navigationTitle("Notifications")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", systemImage: "xmark") { dismiss() }
                        .accessibilityIdentifier("notifications-close")
                }
                ToolbarItem(placement: .primaryAction) {
                    if model.unreadCount > 0 {
                        Button("Mark all as read") { Task { await model.markAllRead() } }
                            .accessibilityIdentifier("notifications-read-all")
                    }
                }
            }
            .task { await model.load() }
            .refreshable { await model.load() }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("notifications")
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 64)
            Skeleton(height: 64)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            if model.isEmpty {
                EmptyState(
                    systemImage: "bell",
                    title: "All caught up",
                    text: "New weeks, checked work and messages from your tutor appear here.",
                )
            }
            ForEach(model.days) { day in
                Text(day.title.uppercased())
                    .font(.toeflyOverline)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("notifications-day")
                ForEach(day.items) { item in
                    Button {
                        Task { await model.open(item) }
                    } label: {
                        NotificationRow(item: item, now: model.now)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("notification-\(item.type?.rawValue ?? "OTHER")")
                }
            }
        }
    }
}

private struct NotificationRow: View {
    let item: AppNotification
    let now: @Sendable () -> Date

    var body: some View {
        HStack(alignment: .top, spacing: Space.s3) {
            IconBox(systemImage: item.type?.symbol ?? "bell", size: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(item.title)
                    .font(item.read ? .toeflyBody : .toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.ink)
                    .multilineTextAlignment(.leading)
                Text(item.body)
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .multilineTextAlignment(.leading)
                Text(RelativeTime.text(item.createdAt, now: now()))
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkSubtle)
            }
            Spacer(minLength: Space.s2)
            if !item.read {
                Circle()
                    .fill(Color.toefly.accent)
                    .frame(width: 10, height: 10)
                    .accessibilityHidden(true)
            }
        }
        .padding(Space.s3)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
        .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
        .accessibilityValue(item.read ? "" : "Unread")
    }
}

/// Settings → Notifications (docs/07-ux-ui.md §5.19, US-19.07).
struct NotificationSettingsScreen: View {
    @State private var model: NotificationSettingsViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.notificationSettingsModel())
    }

    var body: some View {
        if let model {
            NotificationSettingsView(model: model)
        }
    }
}

struct NotificationSettingsView: View {
    @Bindable var model: NotificationSettingsViewModel
    @Environment(\.openURL) private var openURL

    var body: some View {
        SettingsForm(title: "Notifications", id: "settings-notifications-page") {
            if case let .failed(error) = model.loadState {
                ErrorState(error: error) { Task { await model.load() } }
            }
            if !model.authorized {
                Card {
                    Text("Notifications are off for TOEFLY on this iPhone.")
                        .font(.toeflyBody)
                        .foregroundStyle(Color.toefly.ink)
                    Button("Allow notifications") { Task { await model.allow() } }
                        .buttonStyle(.toefly(.primary, block: true))
                        .accessibilityIdentifier("settings-allow-notifications")
                    Button("Open iOS Settings") {
                        if let url = URL(string: UIApplication.openSettingsURLString) {
                            openURL(url)
                        }
                    }
                    .buttonStyle(.toefly(.ghost, block: true))
                }
            }
            times
            if let settings = model.settings {
                ForEach(settings.types) { row in
                    TypeCard(model: model, type: row.type)
                }
            }
            SaveMessage(text: model.message)
        }
        .task { await model.load() }
    }

    private var times: some View {
        Card {
            DatePicker("Daily reminder at", selection: $model.reminder, displayedComponents: .hourAndMinute)
                .accessibilityIdentifier("settings-reminder-time")
            DatePicker("Quiet hours from", selection: $model.quietStart, displayedComponents: .hourAndMinute)
            DatePicker("Quiet hours until", selection: $model.quietEnd, displayedComponents: .hourAndMinute)
            if let note = model.zoneNote {
                Text(note).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
        }
        .font(.toeflyBody)
        .onChange(of: model.reminder) { Task { await model.saveTimes() } }
        .onChange(of: model.quietStart) { Task { await model.saveTimes() } }
        .onChange(of: model.quietEnd) { Task { await model.saveTimes() } }
    }
}

/// The switches of one type: Push, Email, In app; payment emails always come (AC-19.07.1).
private struct TypeCard: View {
    let model: NotificationSettingsViewModel
    let type: NotificationType

    var body: some View {
        Card {
            Label(type.label, systemImage: type.symbol)
                .font(.toeflyBodyStrong)
                .foregroundStyle(Color.toefly.ink)
            ForEach(NotificationSettingsViewModel.Channel.allCases, id: \.self) { channel in
                Toggle(channel.title, isOn: binding(channel))
                    .font(.toeflyBody)
                    .accessibilityLabel("\(channel.title): \(type.label)")
                    .accessibilityIdentifier("settings-channel-\(type.rawValue)-\(channel.rawValue)")
            }
        }
    }

    private func binding(_ channel: NotificationSettingsViewModel.Channel) -> Binding<Bool> {
        let model = model
        let type = type
        return Binding(
            get: { model.isOn(type, channel) },
            set: { enabled in Task { await model.set(type, channel, enabled: enabled) } },
        )
    }
}

/// A Writing submission from a notification of the learner, with its comment threads.
struct SubmissionReviewScreen: View {
    @State private var model: TutorSubmissionViewModel?

    init(app: AppModel, submissionId: UUID) {
        _model = State(initialValue: app.submissionReviewModel(submissionId))
    }

    var body: some View {
        if let model {
            TutorSubmissionView(model: model)
        }
    }
}
