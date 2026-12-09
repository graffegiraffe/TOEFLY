package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.report.ValidationReport;
import java.util.Optional;
import java.util.UUID;

public interface ValidationReportRepository {

    void save(ValidationReport report);

    Optional<ValidationReport> findById(UUID id);
}
