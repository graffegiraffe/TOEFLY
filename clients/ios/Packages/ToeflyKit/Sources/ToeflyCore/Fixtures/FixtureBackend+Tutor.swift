import Foundation

/// The tutor workspace of the in-memory backend (phase 12e): classroom-service and the tutor's planning operations.
extension FixtureBackend {
    /// classroom-service (phase 12e).
    func respondClassroom(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        let threadId = request.after("comment-threads")
        switch operationID {
        case "getTutorProfile": return FixtureReply(classroom.tutorProfile())
        case "listStudents": return FixtureReply(classroom.listStudents())
        case "getStudent": return FixtureReply(classroom.student(request.after("students")))
        case "listInvitations": return FixtureReply(classroom.listInvitations())
        case "createInvitation": return FixtureReply(classroom.createInvitation())
        case "revokeInvitation": return FixtureReply(classroom.revokeInvitation(request.after("invitations")))
        case "listMyEnrollments": return FixtureReply(classroom.listEnrollments())
        case "previewInvitation": return FixtureReply(classroom.preview(request.after("invitations")))
        case "acceptInvitation":
            return FixtureReply(classroom.accept(request.after("invitations"), body: request.json))
        case "endEnrollment": return FixtureReply(classroom.endEnrollment(request.after("enrollments")))
        case "listCommentThreads": return FixtureReply(classroom.listThreads(targetId: request.query("targetId")))
        case "createCommentThread": return FixtureReply(classroom.startThread(request.json))
        case "addComment": return FixtureReply(classroom.reply(threadId, body: request.json))
        case "patchCommentThread": return FixtureReply(classroom.patchThread(threadId, body: request.json))
        default: return nil
        }
    }

    /// planning-service for the tutor (phase 12e): the weeks of the students and Maria's draft of week 4.
    func respondTutorPlanning(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        switch operationID {
        case "listStudentWeeks":
            switch request.after("students") {
            case FixtureClassroom.mariaId:
                return FixtureReply(status: 200, json: ["items": (1 ... 3).map(week) + [draftSummary]])
            case FixtureClassroom.ivanId:
                return FixtureReply(status: 200, json: ["items": [Self.ivanWeek(1), Self.ivanWeek(2)]])
            default:
                return FixtureReply(status: 403, json: nil)
            }
        case "listPendingApprovals":
            let items: [[String: Any]] = draftApproved ? [] : [[
                "weekId": Self.draftWeekId, "weekNo": 4, "studentId": FixtureClassroom.mariaId,
                "studentName": "Maria Petrova",
                "draftGeneratedAt": Timestamp.string(from: now().addingTimeInterval(-60000)),
                "approvalDeadline": Timestamp.string(from: draftDeadline), "taskCount": 14,
                "rationale": Self.draftRationale,
            ]]
            return FixtureReply(status: 200, json: ["items": items, "page": ["hasMore": false, "limit": 100]])
        case "approveWeek":
            guard request.after("weeks") == Self.draftWeekId, !draftApproved else {
                return FixtureReply(status: 409, json: nil)
            }
            draftApproved = true
            return FixtureReply(status: 200, json: draftWeek())
        default:
            return nil
        }
    }

    static let draftWeekId = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a3004"
    static let draftRationale = "More Speaking: two of the last three interviews were below 3.5. "
        + "Fewer grammar units — Maria finished the past tenses."

    /// 31 h 12 min 40 s after the clock: "Auto-publishes in 31:12:40" (docs/07-ux-ui.md §5.23).
    var draftDeadline: Date {
        now().addingTimeInterval(31 * 3600 + 12 * 60 + 40)
    }

    var draftSummary: [String: Any] {
        [
            "weekId": Self.draftWeekId, "weekNo": 4, "status": draftApproved ? "PUBLISHED" : "AWAITING_TUTOR_APPROVAL",
            "startDate": "2026-11-23", "endDate": "2026-11-29", "progressPercent": 0, "mockExam": true,
        ]
    }

    /// Week 3 of the study fixtures as Maria's week 4: every task still to do.
    func draftWeek() -> [String: Any] {
        var week = study.week()
        week["weekId"] = Self.draftWeekId
        week["weekNo"] = 4
        week["status"] = draftApproved ? "PUBLISHED" : "AWAITING_TUTOR_APPROVAL"
        week["startDate"] = "2026-11-23"
        week["endDate"] = "2026-11-29"
        week["currentDayIndex"] = NSNull()
        week["progressPercent"] = 0
        week["mockExam"] = true
        week["rationale"] = Self.draftRationale
        week["approvalDeadline"] = draftApproved ? NSNull() : Timestamp.string(from: draftDeadline)
        let sections = week["sections"] as? [[String: Any]] ?? []
        week["sections"] = sections.map { section in
            var section = section
            section["tasks"] = (section["tasks"] as? [[String: Any]] ?? []).map { task in
                var task = task
                task["weekId"] = Self.draftWeekId
                task["status"] = "PENDING"
                task["lastAttemptId"] = NSNull()
                return task
            }
            return section
        }
        return week
    }

    static func ivanWeek(_ number: Int) -> [String: Any] {
        [
            "weekId": String(format: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a31%02d", number), "weekNo": number,
            "status": number == 1 ? "COMPLETED" : "IN_PROGRESS", "progressPercent": number == 1 ? 100 : 22,
            "startDate": number == 1 ? "2026-11-09" : "2026-11-16",
            "endDate": number == 1 ? "2026-11-15" : "2026-11-22",
            "mockExam": false,
        ]
    }

    static var tutorProfile: [String: Any] {
        [
            "id": FixtureClassroom.tutorId,
            "email": "anna.kowalska@example.com",
            "displayName": FixtureClassroom.tutorName,
            "roles": ["STUDENT", "TUTOR"],
            "onboardingStatus": "NOT_STARTED",
            "createdAt": "2026-10-20T09:30:00Z",
        ]
    }
}
