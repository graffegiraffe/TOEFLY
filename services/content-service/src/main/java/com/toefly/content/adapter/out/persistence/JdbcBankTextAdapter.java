package com.toefly.content.adapter.out.persistence;

import com.toefly.content.application.port.out.BankTextPort;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** All strings of every EXTRACTED set, of any format and status except REJECTED (docs/08 §8.7). */
@Repository
public class JdbcBankTextAdapter implements BankTextPort {

    private final JdbcClient jdbc;

    public JdbcBankTextAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<BankText> extractedTexts() {
        return jdbc.sql("""
                        SELECT id, search_text FROM item_set
                        WHERE provenance = 'EXTRACTED' AND status <> 'REJECTED'
                        """)
                .query((rs, n) -> new BankText(rs.getObject("id", UUID.class), rs.getString("search_text")))
                .list();
    }
}
