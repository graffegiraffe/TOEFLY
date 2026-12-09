package com.toefly.contentfactory.evals;

import com.toefly.contentfactory.application.port.out.DraftStorePort;
import com.toefly.contentfactory.application.port.out.GeneratedSetPublisherPort;
import com.toefly.contentfactory.application.port.out.ItemGeneratorPort;
import com.toefly.contentfactory.application.port.out.GenerationJobRepository;
import com.toefly.contentfactory.application.port.out.ValidationReportRepository;
import com.toefly.contentfactory.application.service.Transactions;
import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationJobStatus;
import com.toefly.contentfactory.domain.job.GenerationPriority;
import com.toefly.contentfactory.domain.report.ValidationReport;
import com.toefly.contentfactory.domain.task.TaskType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** In-memory stores of the live evals: the pipeline runs as in the service, without factory_db and Kafka. */
final class InMemory {

    private InMemory() {}

    static final Set<GenerationJobStatus> FINAL =
            Set.of(GenerationJobStatus.COMPLETED, GenerationJobStatus.PARTIAL, GenerationJobStatus.FAILED);

    static final class Jobs implements GenerationJobRepository {
        final Map<UUID, GenerationJob> byId = new LinkedHashMap<>();

        @Override
        public Optional<GenerationJob> findById(UUID id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public Optional<GenerationJob> findByRequestId(UUID requestId) {
            return byId.values().stream()
                    .filter(job -> job.request().requestId().equals(requestId))
                    .findFirst();
        }

        @Override
        public boolean insert(GenerationJob job) {
            if (findByRequestId(job.request().requestId()).isPresent()) {
                return false;
            }
            byId.put(job.id(), job);
            return true;
        }

        @Override
        public void save(GenerationJob job) {
            byId.put(job.id(), job);
        }

        @Override
        public Optional<GenerationJob> nextDue(Instant now) {
            return byId.values().stream()
                    .filter(job -> !FINAL.contains(job.status()) && !job.nextRunAt().isAfter(now))
                    .min(Comparator.comparing((GenerationJob job) -> job.request().priority() != GenerationPriority.URGENT)
                            .thenComparing(GenerationJob::createdAt));
        }

        @Override
        public List<GenerationJob> page(
                @Nullable GenerationJobStatus status, @Nullable TaskType taskType, @Nullable UUID after, int limit) {
            return List.copyOf(byId.values());
        }

        @Override
        public List<String> recentTopics(TaskType type, int limit) {
            List<String> topics = new ArrayList<>();
            byId.values().stream()
                    .filter(job -> job.request().taskType() == type)
                    .flatMap(job -> job.slots().stream())
                    .map(slot -> slot.topic())
                    .filter(topic -> topic != null && !topic.isBlank())
                    .forEach(topics::add);
            return topics.reversed().stream().limit(limit).toList();
        }
    }

    static final class Reports implements ValidationReportRepository {
        final List<ValidationReport> all = new ArrayList<>();

        @Override
        public void save(ValidationReport report) {
            all.removeIf(saved -> saved.id().equals(report.id()));
            all.add(report);
        }

        @Override
        public Optional<ValidationReport> findById(UUID id) {
            return all.stream().filter(report -> report.id().equals(id)).findFirst();
        }
    }

    static final class Drafts implements DraftStorePort {
        final Map<String, Map.Entry<Integer, ItemGeneratorPort.Generated>> bySlot = new LinkedHashMap<>();

        @Override
        public void keep(UUID jobId, int slot, int attempt, ItemGeneratorPort.Generated generated) {
            bySlot.put(jobId + "#" + slot, Map.entry(attempt, generated));
        }

        @Override
        public Optional<ItemGeneratorPort.Generated> kept(UUID jobId, int slot, int attempt) {
            var entry = bySlot.get(jobId + "#" + slot);
            return entry != null && entry.getKey() == attempt ? Optional.of(entry.getValue()) : Optional.empty();
        }

        @Override
        public void drop(UUID jobId, int slot) {
            bySlot.remove(jobId + "#" + slot);
        }
    }

    static final class Published implements GeneratedSetPublisherPort {
        final List<GeneratedSet> sets = new ArrayList<>();

        @Override
        public void itemSetGenerated(GeneratedSet set) {
            sets.add(set);
        }
    }

    /** No database: every boundary just runs. */
    static Transactions transactions() {
        return new Transactions(new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(@Nullable TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {}

            @Override
            public void rollback(TransactionStatus status) {}
        });
    }
}
