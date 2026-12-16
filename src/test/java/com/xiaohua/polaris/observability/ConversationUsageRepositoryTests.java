package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.util.UUID;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationUsageRepositoryTests {

    private ConversationUsageRepository repository;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:conversation-usage-" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("""
                CREATE TABLE conversation_usage (
                    conversation_id   VARCHAR(64)    NOT NULL PRIMARY KEY,
                    prompt_tokens     BIGINT         NOT NULL DEFAULT 0,
                    completion_tokens BIGINT         NOT NULL DEFAULT 0,
                    total_tokens      BIGINT         NOT NULL DEFAULT 0,
                    cost              DECIMAL(18, 6) NOT NULL DEFAULT 0,
                    currency          VARCHAR(8)     NOT NULL DEFAULT 'CNY',
                    call_count        INT            NOT NULL DEFAULT 0,
                    updated_at        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
        repository = new ConversationUsageRepository(jdbcTemplate);
    }

    @Test
    void accumulatesTokensCostAndCallsPerConversation() {
        repository.add("c1", 100, 50, 150, new BigDecimal("0.001000"), "CNY");
        repository.add("c1", 200, 100, 300, new BigDecimal("0.002000"), "CNY");

        ConversationUsage usage = repository.find("c1").orElseThrow();

        assertThat(usage.promptTokens()).isEqualTo(300);
        assertThat(usage.completionTokens()).isEqualTo(150);
        assertThat(usage.totalTokens()).isEqualTo(450);
        assertThat(usage.cost()).isEqualByComparingTo("0.003000");
        assertThat(usage.currency()).isEqualTo("CNY");
        assertThat(usage.callCount()).isEqualTo(2);
        assertThat(usage.updatedAt()).isNotNull();
    }

    @Test
    void isolatesConversations() {
        repository.add("c1", 100, 50, 150, new BigDecimal("0.001000"), "CNY");
        repository.add("c2", 10, 5, 15, new BigDecimal("0.000100"), "CNY");

        assertThat(repository.find("c1").orElseThrow().totalTokens()).isEqualTo(150);
        assertThat(repository.find("c2").orElseThrow().totalTokens()).isEqualTo(15);
    }

    @Test
    void returnsEmptyWhenConversationHasNoUsage() {
        assertThat(repository.find("missing")).isEmpty();
    }
}
