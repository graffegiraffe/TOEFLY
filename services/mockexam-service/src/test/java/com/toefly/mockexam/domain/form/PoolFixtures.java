package com.toefly.mockexam.domain.form;

import com.toefly.mockexam.domain.exam.TaskType;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A published item pool large enough for every TOEFL_2026 form. */
public final class PoolFixtures {

    private static final double[] SET_MEANS = {-1.0, -0.6, -0.2, 0.2, 0.6, 1.0};

    private PoolFixtures() {}

    public static List<PoolSet> pool() {
        List<PoolSet> pool = new ArrayList<>();
        sets(pool, TaskType.COMPLETE_THE_WORDS, 10);
        sets(pool, TaskType.READ_DAILY_LIFE, 2);
        sets(pool, TaskType.READ_DAILY_LIFE, 3);
        sets(pool, TaskType.READ_ACADEMIC_PASSAGE, 5);
        sets(pool, TaskType.LISTEN_CHOOSE_RESPONSE, 5);
        sets(pool, TaskType.LISTEN_CONVERSATION, 2);
        sets(pool, TaskType.LISTEN_ANNOUNCEMENT, 2);
        sets(pool, TaskType.LISTEN_ACADEMIC_TALK, 4);
        sets(pool, TaskType.BUILD_A_SENTENCE, 10);
        sets(pool, TaskType.WRITE_EMAIL, 1);
        sets(pool, TaskType.WRITE_ACADEMIC_DISCUSSION, 1);
        sets(pool, TaskType.LISTEN_AND_REPEAT, 7);
        sets(pool, TaskType.TAKE_AN_INTERVIEW, 4);
        return pool;
    }

    public static PoolSet set(TaskType type, int items, int index) {
        double mean = SET_MEANS[index % SET_MEANS.length];
        UUID id = uuid(type + ":" + items + ":" + index);
        List<PoolItem> list = new ArrayList<>();
        for (int ordinal = 1; ordinal <= items; ordinal++) {
            Double b = type.closed() ? mean + 0.1 * (ordinal - (items + 1) / 2.0) : null;
            list.add(new PoolItem(uuid(id + "#" + ordinal), ordinal, b));
        }
        return new PoolSet(
                id, 1, type, mean, items, 3.0, type + " topic " + index, list, Instant.parse("2026-11-01T00:00:00Z"));
    }

    public static UUID uuid(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    private static void sets(List<PoolSet> pool, TaskType type, int items) {
        for (int index = 0; index < SET_MEANS.length; index++) {
            pool.add(set(type, items, index));
        }
    }
}
