package com.xiaohua.polaris.memory;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 删除「最后一条消息早于 TTL」的整段会话，避免 chat_message 无限增长。
 * 单实例、单租户的简单留存策略；分布式的按会话过期不在范围内。
 */
@Component
public class ChatMemoryCleaner {

    private static final Logger log = LoggerFactory.getLogger(ChatMemoryCleaner.class);

    static final String DELETE_EXPIRED_SQL = """
            DELETE FROM chat_message
            WHERE conversation_id IN (
                SELECT conversation_id FROM (
                    SELECT conversation_id FROM chat_message
                    GROUP BY conversation_id
                    HAVING MAX(created_at) < ?
                ) expired
            )
            """;

    private final JdbcTemplate jdbcTemplate;
    private final long ttlHours;

    public ChatMemoryCleaner(JdbcTemplate jdbcTemplate,
            @Value("${polaris.chat.memory.ttl-hours:168}") long ttlHours) {
        this.jdbcTemplate = jdbcTemplate;
        this.ttlHours = ttlHours;
    }

    @Scheduled(initialDelayString = "${polaris.chat.memory.cleanup-interval-minutes:60}",
            fixedDelayString = "${polaris.chat.memory.cleanup-interval-minutes:60}",
            timeUnit = TimeUnit.MINUTES)
    public void scheduledCleanup() {
        int removed = purgeExpired(Instant.now());
        if (removed > 0) {
            log.info("会话记忆清理完成，删除消息 {} 条，TTL={}h", removed, ttlHours);
        }
    }

    /**
     * 删除最后活动时间早于 {@code now - ttlHours} 的会话，返回删除的消息条数。
     * {@code ttlHours <= 0} 时表示关闭清理。
     */
    public int purgeExpired(Instant now) {
        if (ttlHours <= 0) {
            return 0;
        }
        Timestamp cutoff = Timestamp.from(now.minus(Duration.ofHours(ttlHours)));
        int removed = jdbcTemplate.update(DELETE_EXPIRED_SQL, cutoff);
        log.debug("会话记忆清理，cutoff={}，删除消息 {} 条", cutoff, removed);
        return removed;
    }
}
