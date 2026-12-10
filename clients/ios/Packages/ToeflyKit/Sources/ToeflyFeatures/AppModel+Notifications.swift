import Foundation
import ToeflyCore

// MARK: Notifications, push and links (phase 12e)

public extension AppModel {
    func notificationCenterModel() -> NotificationsViewModel? {
        guard let notifications = notificationServices else { return nil }
        let model = NotificationsViewModel(repository: notifications.repository, now: now)
        model.onUnreadChange = { [weak self] count in self?.unreadCount = count }
        // `open` closes the center; a sheet of the link follows once the center is gone.
        model.onOpen = { [weak self] link in
            Task { await self?.open(link ?? .today) }
        }
        return model
    }

    func notificationSettingsModel() -> NotificationSettingsViewModel? {
        guard let notifications = notificationServices else { return nil }
        let model = NotificationSettingsViewModel(
            services: notifications,
            permission: notificationPermission,
            now: now(),
        )
        model.onChange = { [weak self] in
            Task { await self?.syncPush() }
        }
        return model
    }

    /// The bell counts the unread in-app notifications (AC-19.08.1).
    func refreshUnread() async {
        guard let notifications = notificationServices, let feed = try? await notifications.repository.feed() else {
            return
        }
        unreadCount = feed.unreadCount
    }

    /// A tapped push (AC-19.05.3): read it and open its screen; before the screens are ready the link waits.
    func openPush(_ userInfo: [AnyHashable: Any]) async {
        let payload = PushPayload(userInfo: userInfo)
        if let id = payload.notificationId, let notifications = notificationServices {
            try? await notifications.repository.markRead(id: id)
        }
        await open(payload.link ?? .today)
        await refreshUnread()
    }

    /// The screen of a link in its tab, with the stack of that tab rebuilt (docs/07-ux-ui.md §4.3).
    func open(_ link: DeepLink) async {
        // The screen of the link comes to the front: the sheets over the tabs close. A sheet of the link (the chat,
        // the profile) waits until they are gone: SwiftUI drops a sheet presented while another one is dismissing.
        let covered = isNotificationsPresented || isProfilePresented || isTutorPresented || paywall != nil
        isNotificationsPresented = false
        isProfilePresented = false
        isTutorPresented = false
        pendingSheet = nil
        switch phase {
        case .main: await openStudent(link, covered: covered)
        case .tutor: await openTutor(link, covered: covered)
        case .launching, .signedOut, .onboarding: pendingLink = link
        }
    }

    /// The app became active: the bell, the token and the local reminders follow.
    func becameActive() async {
        guard phase == .main || phase == .tutor else { return }
        await refreshUnread()
        await syncPush()
    }
}

/// A sheet a link opens over the tabs.
enum LinkSheet: Equatable {
    case profile, tutorChat
}

extension AppModel {
    func present(_ sheet: LinkSheet) {
        switch sheet {
        case .profile: isProfilePresented = true
        case .tutorChat: isTutorPresented = true
        }
    }

    /// Now, or after the sheet on screen is gone (`sheetDismissed`).
    private func show(_ sheet: LinkSheet, covered: Bool) {
        if covered {
            pendingSheet = sheet
        } else {
            present(sheet)
        }
    }

    /// After sign-in: a link that came early opens first (the APNs token may take seconds), then the push token and
    /// the bell.
    func signedInForNotifications() {
        guard let notifications = notificationServices else { return }
        if pushSync == nil {
            pushSync = PushTokenSync(services: notifications, values: values)
        }
        Task {
            if let link = pendingLink {
                pendingLink = nil
                await open(link)
            }
            await syncPush()
            await refreshUnread()
        }
    }

    func syncPush() async {
        guard let pushSync else { return }
        await pushSync.register()
        guard phase == .main else { return }
        let today = try? await planning.today()
        let done = today.map { !$0.today.isEmpty && $0.today.allSatisfy { !$0.status.isOpen } } ?? false
        await pushSync.refreshReminders(todayDone: done, now: now(), calendar: .current)
    }

    private func openStudent(_ link: DeepLink, covered: Bool) async {
        switch link {
        case let .week(weekNo):
            guard let id = await weekId(weekNo) else { return showToday() }
            selectedTab = .weeks
            weeksPath = [.week(id)]
        case let .weeklyReview(weekNo):
            guard let id = await weekId(weekNo) else { return showToday() }
            selectedTab = .weeks
            weeksPath = [.week(id), .weeklyReview(weekId: id, weekNo: weekNo)]
        case let .task(taskId):
            guard let task = await task(taskId) else { return showToday() }
            selectedTab = .today
            todayPath = [route(for: task)]
        case let .submission(id):
            selectedTab = .home
            homePath = [.submission(id)]
        case .billing:
            show(.profile, covered: covered)
        case .chat:
            show(.tutorChat, covered: covered)
        case .today, .students, .student, .studentWeek, .studentSubmission:
            showToday()
        }
    }

    private func showToday() {
        selectedTab = .today
        todayPath = []
    }

    private func openTutor(_ link: DeepLink, covered: Bool) async {
        switch link {
        case let .student(id):
            tutorPath = [.student(id)]
        case let .studentSubmission(studentId, submissionId):
            tutorPath = [.student(studentId), .submission(submissionId: submissionId, studentId: studentId)]
        case let .studentWeek(studentId, weekNo):
            let weeks = try? await tutor?.planning.studentWeeks(studentId: studentId)
            guard let week = weeks?.first(where: { $0.weekNo == weekNo }) else {
                tutorPath = [.student(studentId)]
                return
            }
            let name = tutorDashboard?.rows.first { $0.student.id == studentId }?.student.displayName ?? "Student"
            tutorPath = [.student(studentId), .week(weekId: week.id, studentId: studentId, studentName: name)]
        case .billing:
            show(.profile, covered: covered)
        default:
            tutorPath = []
        }
    }

    private func weekId(_ weekNo: Int) async -> UUID? {
        try? await planning.weeks().first { $0.weekNo == weekNo }?.id
    }

    /// A task of today, else of the current week.
    private func task(_ id: UUID) async -> WeekTask? {
        if let today = try? await planning.today(),
           let task = (today.overdue + today.today + today.getAhead).first(where: { $0.id == id }) {
            return task
        }
        guard let current = try? await planning.weeks().first(where: { $0.status == .inProgress }),
              let week = try? await planning.week(id: current.id) else { return nil }
        return week.tasks.first { $0.id == id }
    }
}
