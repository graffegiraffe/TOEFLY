package com.toefly.contentfactory.domain.task;

/** How the blind solver answers a set of the type (docs/06-ai-agent.md §5.8). */
public enum SolveKind {
    /** One of four options per item. */
    CHOICE,
    /** Every hidden word of Complete the Words. */
    WORDS,
    /** The order of the chunks of Build a Sentence. */
    ORDER,
    /** Open tasks: no solver, the validator checks the model answers. */
    NONE
}
