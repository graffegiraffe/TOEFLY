package com.toefly.contentfactory.application.port.in;

/** One tick of the worker: the next due job advances by one slot attempt. */
public interface RunGenerationUseCase {

    /** {@code true} when a job was worked on. */
    boolean runNext();
}
