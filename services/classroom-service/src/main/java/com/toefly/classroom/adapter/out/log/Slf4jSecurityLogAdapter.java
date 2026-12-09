package com.toefly.classroom.adapter.out.log;

import com.toefly.classroom.application.port.out.SecurityLogPort;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Security journal: a dedicated logger that the log pipeline routes to the security stream (docs/10 §11). */
@Component
public class Slf4jSecurityLogAdapter implements SecurityLogPort {

    private static final Logger SECURITY = LoggerFactory.getLogger("com.toefly.security");

    @Override
    public void tutorDenied(UUID tutorId, UUID studentId, String operation) {
        SECURITY.warn(
                "tutor-access-denied tutorId={} studentId={} operation={} reason=no-active-enrollment",
                tutorId,
                studentId,
                operation);
    }
}
