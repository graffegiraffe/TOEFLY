package com.toefly.contentfactory.application.service;

import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit transaction boundaries, so the minute-long AI calls stay outside them. */
@Component
public class Transactions {

    private final TransactionTemplate template;

    public Transactions(PlatformTransactionManager transactions) {
        this.template = new TransactionTemplate(transactions);
    }

    public <T> T once(Supplier<T> work) {
        return Objects.requireNonNull(template.execute(status -> work.get()));
    }

    public void run(Runnable work) {
        template.executeWithoutResult(status -> work.run());
    }
}
