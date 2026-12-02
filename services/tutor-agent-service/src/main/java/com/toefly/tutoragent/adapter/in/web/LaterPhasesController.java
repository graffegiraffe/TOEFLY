package com.toefly.tutoragent.adapter.in.web;

import com.toefly.tutoragent.adapter.in.web.api.AdminAgentApi;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** Operations of later phases answer 501 (docs/12, phase 5c, decision 6). */
@RestController
class LaterPhasesController implements AdminAgentApi {

    @Override
    public ResponseEntity<Void> listAgentRuns() {
        throw ApiException.notImplemented("15");
    }
}
