package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.adapter.in.web.api.StudentsApi;
import com.toefly.classroom.adapter.in.web.dto.StudentDetail;
import com.toefly.classroom.adapter.in.web.dto.StudentSummaryList;
import com.toefly.classroom.application.port.in.RosterUseCase;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** The tutor's students; another tutor's student is {@code 403} (AC-22.06.5). */
@RestController
@PreAuthorize("hasRole('TUTOR')")
public class StudentController implements StudentsApi {

    private final RosterUseCase roster;
    private final CurrentCaller caller;

    public StudentController(RosterUseCase roster, CurrentCaller caller) {
        this.roster = roster;
        this.caller = caller;
    }

    @Override
    public ResponseEntity<StudentSummaryList> listStudents() {
        var students = roster.students(caller.get());
        return ResponseEntity.ok(new StudentSummaryList()
                .items(students.students().stream()
                        .map(ClassroomDtoMapper::student)
                        .toList())
                .seatLimit(students.seatLimit())
                .seatsUsed(students.seatsUsed()));
    }

    @Override
    public ResponseEntity<StudentDetail> getStudent(UUID studentId) {
        return ResponseEntity.ok(ClassroomDtoMapper.studentDetail(roster.student(caller.get(), studentId)));
    }
}
