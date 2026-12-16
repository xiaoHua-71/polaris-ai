package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConversationUsageControllerTests {

    private final ConversationUsageRepository repository = mock(ConversationUsageRepository.class);
    private final ConversationUsageController controller = new ConversationUsageController(repository);

    @Test
    void returnsConversationUsage() {
        ConversationUsage usage = new ConversationUsage("c1", 100, 50, 150,
                new BigDecimal("0.001500"), "CNY", 2, LocalDateTime.of(2026, 12, 16, 10, 0));
        when(repository.find("c1")).thenReturn(Optional.of(usage));

        assertThat(controller.conversation("c1")).isEqualTo(usage);
    }

    @Test
    void missingConversationReturnsNotFound() {
        when(repository.find("none")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> controller.conversation("none"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).contains("用量记录");
                });
    }

    @Test
    void rejectsInvalidConversationId() {
        assertThatThrownBy(() -> controller.conversation(" "))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> controller.conversation("x".repeat(65)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
