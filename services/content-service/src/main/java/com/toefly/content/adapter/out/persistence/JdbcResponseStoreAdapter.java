package com.toefly.content.adapter.out.persistence;

import com.toefly.content.application.port.out.ResponseStorePort;
import com.toefly.content.domain.calibration.Response;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code item_response} and the calibrated difficulty of {@code item} (docs/08 §9.4). */
@Repository
public class JdbcResponseStoreAdapter implements ResponseStorePort {

    private static final String ITEM = """
            SELECT i.id, i.item_set_id, i.ordinal, s.version, i.b, coalesce(i.b0, i.b) AS b0
            FROM item i JOIN item_set s ON s.id = i.item_set_id
            """;

    private final JdbcClient jdbc;

    public JdbcResponseStoreAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CalibrationItem> itemsOf(UUID itemSetId) {
        return jdbc.sql(ITEM + " WHERE s.id = :id AND s.exam_format = 'TOEFL_2026' AND i.b IS NOT NULL")
                .param("id", itemSetId)
                .query(this::item)
                .list();
    }

    @Override
    public void saveFirst(
            UUID itemId,
            String userDigest,
            UUID itemSetId,
            int setVersion,
            double theta,
            boolean correct,
            Instant answeredAt) {
        jdbc.sql("""
                        INSERT INTO item_response (item_id, user_digest, item_set_id, set_version, theta, correct,
                            answered_at)
                        VALUES (:item, :user, :set, :version, :theta, :correct, :at)
                        ON CONFLICT (item_id, user_digest) DO NOTHING
                        """)
                .param("item", itemId)
                .param("user", userDigest)
                .param("set", itemSetId)
                .param("version", setVersion)
                .param("theta", Math.max(-9.999, Math.min(9.999, theta)))
                .param("correct", correct)
                .param("at", Timestamp.from(answeredAt))
                .update();
    }

    @Override
    public List<CalibrationItem> due(int minAnswers) {
        return jdbc.sql(ITEM + """
                         WHERE i.b IS NOT NULL AND s.exam_format = 'TOEFL_2026'
                           AND (SELECT count(*) FROM item_response r
                                WHERE r.item_id = i.id AND r.set_version = s.version) >= :min
                        ORDER BY i.item_set_id, i.ordinal
                        """).param("min", minAnswers).query(this::item).list();
    }

    @Override
    public List<Response> responses(UUID itemId, int setVersion) {
        return jdbc.sql("SELECT theta, correct FROM item_response WHERE item_id = :item AND set_version = :v")
                .param("item", itemId)
                .param("v", setVersion)
                .query((rs, n) -> new Response(rs.getDouble("theta"), rs.getBoolean("correct")))
                .list();
    }

    @Override
    public void updateDifficulty(UUID itemId, double b, int sampleSize, Instant now) {
        jdbc.sql("""
                        INSERT INTO item_calibration (item_id, sample_size, b_previous, calibrated_at)
                        SELECT id, :n, b, :now FROM item WHERE id = :item
                        ON CONFLICT (item_id) DO UPDATE SET sample_size = EXCLUDED.sample_size,
                            b_previous = EXCLUDED.b_previous, calibrated_at = EXCLUDED.calibrated_at
                        """)
                .param("item", itemId)
                .param("n", sampleSize)
                .param("now", Timestamp.from(now))
                .update();
        jdbc.sql("UPDATE item SET b = :b, b_basis = 'CALIBRATED' WHERE id = :item")
                .param("item", itemId)
                .param("b", b)
                .update();
    }

    @Override
    public double refreshSetMean(UUID itemSetId) {
        return jdbc.sql("""
                        UPDATE item_set SET b_mean = coalesce((SELECT round(avg(b), 2) FROM item
                            WHERE item_set_id = :id AND b IS NOT NULL), b_mean)
                        WHERE id = :id
                        RETURNING b_mean
                        """).param("id", itemSetId).query(Double.class).single();
    }

    @Override
    public int deleteByDigest(String userDigest) {
        return jdbc.sql("DELETE FROM item_response WHERE user_digest = :d")
                .param("d", userDigest)
                .update();
    }

    private CalibrationItem item(ResultSet rs, int row) throws SQLException {
        return new CalibrationItem(
                rs.getObject("id", UUID.class),
                rs.getObject("item_set_id", UUID.class),
                rs.getInt("ordinal"),
                rs.getInt("version"),
                rs.getDouble("b"),
                rs.getDouble("b0"));
    }
}
