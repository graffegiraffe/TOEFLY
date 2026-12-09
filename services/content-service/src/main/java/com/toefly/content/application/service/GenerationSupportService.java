package com.toefly.content.application.service;

import com.toefly.content.application.port.in.BrowseCatalogUseCase;
import com.toefly.content.application.port.in.BrowseCatalogUseCase.Filter;
import com.toefly.content.application.port.in.BrowseCatalogUseCase.Hit;
import com.toefly.content.application.port.in.BrowseCatalogUseCase.Row;
import com.toefly.content.application.port.in.GenerationSupportUseCase;
import com.toefly.content.application.port.out.BankTextPort;
import com.toefly.content.application.port.out.CatalogQueryPort;
import com.toefly.content.application.port.out.EmbeddingPort;
import com.toefly.content.application.port.out.EmbeddingStorePort;
import com.toefly.content.domain.catalog.ExamFormat;
import com.toefly.content.domain.catalog.ItemSet;
import com.toefly.content.domain.catalog.ItemStatus;
import com.toefly.content.domain.catalog.Provenance;
import com.toefly.content.domain.catalog.TaskType;
import com.toefly.content.domain.catalog.TextOverlap;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Few-shot examples (docs/08 §8.5) and the duplicate check (§8.7) for content-factory (docs/12, stage 9, decisions 5
 * and 6). The 6-gram index of the EXTRACTED texts is built on first use and rebuilt every ten minutes.
 */
@Service
public class GenerationSupportService implements GenerationSupportUseCase {

    static final double MMR_LAMBDA = 0.7;
    static final int NEAREST = 5;
    static final int POOL = 200;
    static final Duration INDEX_TTL = Duration.ofMinutes(10);

    private final CatalogQueryPort catalog;
    private final BrowseCatalogUseCase browse;
    private final EmbeddingPort embeddings;
    private final EmbeddingStorePort vectors;
    private final BankTextPort bank;
    private final Clock clock;
    private volatile @Nullable Index index;

    public GenerationSupportService(
            CatalogQueryPort catalog,
            BrowseCatalogUseCase browse,
            EmbeddingPort embeddings,
            EmbeddingStorePort vectors,
            BankTextPort bank,
            Clock clock) {
        this.catalog = catalog;
        this.browse = browse;
        this.embeddings = embeddings;
        this.vectors = vectors;
        this.bank = bank;
        this.clock = clock;
    }

    @Override
    public List<ItemSet> examples(
            TaskType type, @Nullable Double targetB, @Nullable String topic, int limit, List<UUID> exclude) {
        Filter filter = new Filter(
                null, type, ExamFormat.TOEFL_2026, Provenance.EXTRACTED, null, null, null, ItemStatus.APPROVED, null);
        Set<UUID> skip = new HashSet<>(exclude);
        List<ItemSet> pool = catalog.list(filter, null, null, POOL).stream()
                .map(Row::itemSet)
                .filter(s -> s.ownerTutorId() == null && !skip.contains(s.id()))
                .toList();
        if (pool.isEmpty()) {
            return List.of();
        }
        Map<UUID, Double> relevance = new HashMap<>();
        if (topic != null && !topic.isBlank()) {
            List<Hit> hits = browse.search(topic, filter, pool.size()).hits();
            for (int rank = 0; rank < hits.size(); rank++) {
                relevance.put(hits.get(rank).row().itemSet().id(), 1.0 - rank / (double) Math.max(1, hits.size()));
            }
        }
        double target = targetB == null ? 0.5 : targetB;
        List<ItemSet> ordered = new ArrayList<>(pool);
        ordered.sort(Comparator.comparingDouble((ItemSet s) -> -relevance.getOrDefault(s.id(), 0.0))
                .thenComparingDouble(s -> Math.abs(s.bMean() - target))
                .thenComparing(ItemSet::id));
        Map<UUID, Double> score = new HashMap<>();
        for (int rank = 0; rank < ordered.size(); rank++) {
            score.put(ordered.get(rank).id(), 1.0 - rank / (double) ordered.size());
        }
        return mmr(
                ordered,
                score,
                vectors.vectors(ordered.stream().map(ItemSet::id).toList()),
                limit);
    }

    /** Greedy maximal marginal relevance: {@code λ·relevance − (1 − λ)·max cosine to the picked sets}. */
    static List<ItemSet> mmr(List<ItemSet> ordered, Map<UUID, Double> score, Map<UUID, float[]> vectors, int limit) {
        List<ItemSet> picked = new ArrayList<>();
        List<ItemSet> left = new ArrayList<>(ordered);
        while (picked.size() < limit && !left.isEmpty()) {
            ItemSet best = null;
            double bestValue = Double.NEGATIVE_INFINITY;
            for (ItemSet candidate : left) {
                double redundancy = 0;
                for (ItemSet chosen : picked) {
                    redundancy = Math.max(redundancy, closeness(candidate, chosen, vectors));
                }
                double value = MMR_LAMBDA * score.get(candidate.id()) - (1 - MMR_LAMBDA) * redundancy;
                if (value > bestValue) {
                    best = candidate;
                    bestValue = value;
                }
            }
            picked.add(best);
            left.remove(best);
        }
        return picked;
    }

    /** Cosine of the embeddings, or the overlap of topic words when a set has no embedding yet. */
    static double closeness(ItemSet a, ItemSet b, Map<UUID, float[]> vectors) {
        float[] va = vectors.get(a.id());
        float[] vb = vectors.get(b.id());
        if (va != null && vb != null && va.length == vb.length) {
            return cosine(va, vb);
        }
        Set<String> wa = new HashSet<>(TextOverlap.words(a.topic()));
        Set<String> wb = new HashSet<>(TextOverlap.words(b.topic()));
        if (wa.isEmpty() || wb.isEmpty()) {
            return 0;
        }
        Set<String> both = new HashSet<>(wa);
        both.retainAll(wb);
        Set<String> any = new HashSet<>(wa);
        any.addAll(wb);
        return (double) both.size() / any.size();
    }

    static double cosine(float[] a, float[] b) {
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / Math.sqrt(na * nb);
    }

    @Override
    public Similarity similarity(TaskType type, String text, List<UUID> exclude) {
        Set<UUID> skip = new HashSet<>(exclude);
        Double maxCosine = null;
        List<Nearest> nearest = new ArrayList<>();
        Optional<float[]> vector = embeddings.embed(text);
        if (vector.isPresent()) {
            Filter filter = new Filter(null, type, null, null, null, null, null, null, null);
            for (Hit hit : catalog.nearest(vector.get(), filter, NEAREST + skip.size())) {
                ItemSet s = hit.row().itemSet();
                if (skip.contains(s.id()) || nearest.size() >= NEAREST || s.status() == ItemStatus.REJECTED) {
                    continue;
                }
                double cos = Math.round(hit.score() * 1000) / 1000.0;
                nearest.add(new Nearest(s.id(), s.provenance(), cos));
                maxCosine = maxCosine == null ? cos : Math.max(maxCosine, cos);
            }
            if (maxCosine == null) {
                maxCosine = 0.0;
            }
        }
        Index bankIndex = index();
        List<String> words = TextOverlap.words(text);
        List<String> grams = TextOverlap.grams(words, TextOverlap.N);
        long found = grams.stream().filter(bankIndex.grams::containsKey).count();
        double overlap = grams.isEmpty() ? 0 : Math.round(1000.0 * found / grams.size()) / 1000.0;
        int run = 0;
        Set<String> mine = TextOverlap.gramSet(words, 3);
        for (Map.Entry<UUID, List<String>> entry : bankIndex.texts.entrySet()) {
            if (skip.contains(entry.getKey())) {
                continue;
            }
            List<String> other = entry.getValue();
            if (TextOverlap.grams(other, 3).stream().anyMatch(mine::contains)) {
                run = Math.max(run, TextOverlap.longestRun(words, other));
            }
        }
        return new Similarity(maxCosine, nearest, overlap, run);
    }

    private Index index() {
        Index current = index;
        Instant now = clock.instant();
        if (current == null || current.builtAt.plus(INDEX_TTL).isBefore(now)) {
            current = Index.of(bank.extractedTexts(), now);
            index = current;
        }
        return current;
    }

    /** 6-grams of all EXTRACTED texts and their word lists. */
    record Index(Map<String, Boolean> grams, Map<UUID, List<String>> texts, Instant builtAt) {

        static Index of(List<BankTextPort.BankText> texts, Instant now) {
            Map<String, Boolean> grams = new HashMap<>();
            Map<UUID, List<String>> words = new HashMap<>();
            for (BankTextPort.BankText text : texts) {
                List<String> w = TextOverlap.words(text.text());
                words.put(text.itemSetId(), w);
                TextOverlap.grams(w, TextOverlap.N).forEach(g -> grams.put(g, Boolean.TRUE));
            }
            return new Index(grams, words, now);
        }
    }
}
