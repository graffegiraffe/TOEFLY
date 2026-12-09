package com.toefly.contentfactory.domain.draft;

import java.util.List;

/** The draft of the generator cannot become a payload; the problems go back to the generator as feedback. */
public class DraftException extends RuntimeException {

    private final List<String> problems;

    public DraftException(List<String> problems) {
        super(String.join("; ", problems));
        this.problems = List.copyOf(problems);
    }

    public DraftException(String problem) {
        this(List.of(problem));
    }

    public List<String> problems() {
        return problems;
    }
}
