package com.toefly.contentfactory.domain.policy;

/** Verdict of the LLM item validator (docs/06-ai-agent.md §5.8). */
public enum ValidatorVerdict {
    PASS,
    FIX,
    REJECT
}
