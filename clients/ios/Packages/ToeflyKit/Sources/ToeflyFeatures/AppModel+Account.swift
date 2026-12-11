import Foundation
import ToeflyCore

// MARK: The tutor workspace (phase 12e)

public extension AppModel {
    func tutorStudentModel(_ studentId: UUID) -> TutorStudentViewModel? {
        guard let tutor else { return nil }
        let model = TutorStudentViewModel(studentId: studentId, services: tutor, now: now)
        model.onRemoved = { [weak self] in
            guard let self else { return }
            tutorPath = []
            Task { await self.tutorDashboard?.load() }
        }
        return model
    }

    func tutorWeekModel(weekId: UUID, studentName: String) -> TutorWeekViewModel? {
        guard let tutor else { return nil }
        let model = TutorWeekViewModel(weekId: weekId, studentName: studentName, services: tutor, now: now)
        model.onApproved = { [weak self] in
            Task { await self?.tutorDashboard?.load() }
        }
        return model
    }

    func tutorSubmissionModel(submissionId: UUID, studentId: UUID) -> TutorSubmissionViewModel? {
        guard let tutor, let learning else { return nil }
        return TutorSubmissionViewModel(
            submissionId: submissionId,
            studentId: studentId,
            assessment: learning.assessment,
            content: learning.content,
            classroom: tutor.classroom,
            now: now,
        )
    }

    /// A Writing submission of the learner from a notification, with its comment threads (phase 12e).
    func submissionReviewModel(_ submissionId: UUID) -> TutorSubmissionViewModel? {
        guard let tutor, let learning else { return nil }
        let model = TutorSubmissionViewModel(
            submissionId: submissionId,
            studentId: nil,
            assessment: learning.assessment,
            content: learning.content,
            classroom: tutor.classroom,
            now: now,
        )
        let classroom = tutor.classroom
        model.canStartThreads = {
            await (try? classroom.enrollments())?.contains { $0.status == .active } == true
        }
        return model
    }

    /// The comment threads of the learner's own Writing submission (AC-25.01.1); a new thread needs a tutor
    /// (AC-25.01.5).
    func studentCommentsModel(_ submissionId: UUID) async -> CommentThreadsViewModel? {
        guard let classroom = tutor?.classroom else { return nil }
        let model = CommentThreadsViewModel(
            target: CommentTarget(type: .submissionVersion, id: submissionId, studentId: nil),
            classroom: classroom,
            now: now,
        )
        model.canStart = await (try? classroom.enrollments())?.contains { $0.status == .active } == true
        await model.load()
        return model
    }

    func invitationsModel() -> InvitationsViewModel? {
        tutor.map { InvitationsViewModel(classroom: $0.classroom) }
    }
}

// MARK: Plans, the App Store and the paywall (phase 12e)

public extension AppModel {
    func billingModel() -> BillingViewModel? {
        guard let billing else { return nil }
        let model = BillingViewModel(
            services: billing,
            userId: profile?.id,
            isTutor: profile?.roles.contains(.tutor) == true,
        )
        model.purchase.onPurchased = { [weak self, weak model] _ in
            self?.purchased()
            Task { await model?.load() }
        }
        return model
    }

    /// The paywall of a missing right; without the billing services nothing opens. Over the tutor chat the chat closes
    /// first and the paywall follows once it is gone (one sheet at a time).
    func openPaywall(_ reason: Entitlement) {
        guard billing != nil else { return }
        if isTutorPresented {
            pendingPaywall = PaywallRequest(reason: reason)
            isTutorPresented = false
        } else {
            paywall = PaywallRequest(reason: reason)
        }
    }

    /// A sheet is gone: the paywall the tutor chat asked for, or the sheet of a link, opens now.
    func sheetDismissed() {
        if let pendingPaywall {
            paywall = pendingPaywall
            self.pendingPaywall = nil
        } else if let pendingSheet {
            self.pendingSheet = nil
            present(pendingSheet)
        }
    }

    func paywallModel(_ request: PaywallRequest) -> PaywallViewModel? {
        guard let billing else { return nil }
        let model = PaywallViewModel(reason: request.reason, services: billing, userId: profile?.id)
        model.purchase.onPurchased = { [weak self] _ in self?.purchased() }
        return model
    }

    /// AC-27.04.3: transactions left unfinished and the updates of the App Store go to billing-service.
    internal func observeTransactions() {
        guard let billing, transactions == nil else { return }
        let observer = TransactionObserver(services: billing)
        observer.onChange = { [weak self] in self?.purchased() }
        transactions = observer
        observer.start()
    }

    /// New rights: the weeks, Today and Home read them again (the locked week opens, AC-27.03.2 on iOS).
    internal func purchased() {
        // The weeks first: the locked week is what the person just paid for; the others load at the same time.
        Task { await weeks?.load() }
        Task { await today?.load() }
        Task { await home?.load() }
    }
}

// MARK: Settings (phase 12e)

public extension AppModel {
    var settingsPages: [SettingsPage] {
        SettingsPage.pages(for: profile, notifications: notificationServices != nil)
    }

    func profileSettingsModel() -> ProfileSettingsViewModel? {
        guard let account else { return nil }
        let model = ProfileSettingsViewModel(account: account)
        model.onRenamed = { [weak self] renamed in
            self?.profileRenamed(renamed)
        }
        return model
    }

    func goalSettingsModel() -> GoalSettingsViewModel? {
        account.map { GoalSettingsViewModel(account: $0, now: now()) }
    }

    func privacySettingsModel() -> PrivacySettingsViewModel? {
        guard let account else { return nil }
        let model = PrivacySettingsViewModel(
            account: account,
            session: session,
            billing: billing?.billing,
            values: values,
        )
        model.onDeleted = { [weak self] in
            Task {
                await self?.signOut(
                    notice: "Your account is being deleted. It is switched off now and your data goes within 30 days.",
                )
            }
        }
        return model
    }

    func accountSettingsModel() -> AccountSettingsViewModel? {
        guard let account else { return nil }
        let model = AccountSettingsViewModel(account: account, issuer: configuration.oidc.issuer)
        // Every session ends, this one's access token too: the push token goes before (docs/10 §4.3).
        model.beforeSignOut = { [weak self] in await self?.pushSync?.unregister() }
        model.signOutFailed = { [weak self] in await self?.syncPush() }
        model.onSignedOutEverywhere = { [weak self] in
            Task { await self?.signOut(notice: "You signed out of all devices.") }
        }
        return model
    }

    func appearanceSettingsModel() -> AppearanceSettingsViewModel {
        let model = AppearanceSettingsViewModel(values: values)
        model.onChange = { [weak self] choice in self?.appearance = choice }
        return model
    }

    /// Settings → My tutor of a learner (US-26.01).
    func myTutorModel() -> MyTutorViewModel? {
        tutor.map { MyTutorViewModel(classroom: $0.classroom) }
    }
}
