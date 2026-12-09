package com.toefly.contentfactory.application.port.in;

import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationRequest;

/** Takes a {@code generation-requested} command; a repeated {@code requestId} returns the existing job. */
public interface AcceptGenerationUseCase {

    GenerationJob accept(GenerationRequest request);
}
