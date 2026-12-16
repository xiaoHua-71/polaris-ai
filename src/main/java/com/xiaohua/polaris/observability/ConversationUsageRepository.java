package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ConversationUsageRepository {

    private static final String UPDATE_SQL = """
            UPDATE conversation_usage
               SET prompt_tokens = prompt_tokens + ?,
                   completion_tokens = completion_tokens + ?,
                   total_tokens = total_tokens + ?,
                   cost = cost + ?,
                   currency = ?,
                   call_count = call_count + 1,
                   updated_at = CURRENT_TIMESTAMP
             WHERE conversation_id = ?
            """;

    private static final String INSERT_SQL = """
            INSERT INTO conversation_usage
                (conversation_id, prompt_tokens, completion_tokens, total_tokens, cost, currency, call_count)
            VALUES (?, ?, ?, ?, ?, ?, 1)
            """;

    private final JdbcTemplate jdbcTemplate;

    public ConversationUsageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void add(String conversationId, long promptTokens, long completionTokens, long totalTokens,
            BigDecimal cost, String currency) {
        if (increment(conversationId, promptTokens, completionTokens, totalTokens, cost, currency) > 0) {
            return;
        }
        try {
            jdbcTemplate.update(INSERT_SQL, conversationId, promptTokens, completionTokens,
                    totalTokens, cost, currency);
        }
        catch (DuplicateKeyException race) {
            increment(conversationId, promptTokens, completionTokens, totalTokens, cost, currency);
        }
    }

    public Optional<ConversationUsage> find(String conversationId) {
        List<ConversationUsage> rows = jdbcTemplate.query("""
                SELECT conversation_id, prompt_tokens, completion_tokens, total_tokens,
                       cost, currency, call_count, updated_at
                  FROM conversation_usage
                 WHERE conversation_id = ?
                """,
                (rs, rowNum) -> new ConversationUsage(
                        rs.getString("conversation_id"),
                        rs.getLong("prompt_tokens"),
                        rs.getLong("completion_tokens"),
                        rs.getLong("total_tokens"),
                        rs.getBigDecimal("cost"),
                        rs.getString("currency"),
                        rs.getInt("call_count"),
                        rs.getTimestamp("updated_at") == null
                                ? null
                                : rs.getTimestamp("updated_at").toLocalDateTime()),
                conversationId);
        return rows.stream().findFirst();
    }

    private int increment(String conversationId, long promptTokens, long completionTokens,
            long totalTokens, BigDecimal cost, String currency) {
        return jdbcTemplate.update(UPDATE_SQL, promptTokens, completionTokens, totalTokens,
                cost, currency, conversationId);
    }
}
