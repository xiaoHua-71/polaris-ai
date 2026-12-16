package com.xiaohua.polaris.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import okhttp3.Request;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;

import static org.assertj.core.api.Assertions.assertThat;

class ModelRetryCustomizerTests {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ModelRetryCustomizer.RetryObservingInterceptor interceptor =
            new ModelRetryCustomizer.RetryObservingInterceptor(registry);
    private final Logger logger = (Logger) LoggerFactory.getLogger(ModelRetryCustomizer.RetryObservingInterceptor.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Level previousLevel;

    @BeforeEach
    void attachAppender() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.WARN);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
    }

    @Test
    void countsFirstAttemptWithoutRetry() {
        interceptor.observe(request(null));

        assertThat(registry.get("polaris.ai.http.attempts")
                .tag("retried", "false").counter().count()).isEqualTo(1);
        assertThat(registry.find("polaris.ai.http.retries").counter()).isNull();
        assertThat(logs()).isEmpty();
    }

    @Test
    void countsRetryAttemptsAndLogsWithoutHeaders() {
        interceptor.observe(request("1"));
        interceptor.observe(request("2"));

        assertThat(registry.get("polaris.ai.http.attempts")
                .tag("retried", "true").counter().count()).isEqualTo(2);
        assertThat(registry.get("polaris.ai.http.retries").counter().count()).isEqualTo(2);
        assertThat(logs()).anyMatch(line -> line.contains("ai_retry retryCount=1")
                && line.contains("method=POST")
                && line.contains("path=/chat/completions"));
    }

    @Test
    void treatsInvalidRetryHeaderAsFirstAttempt() {
        interceptor.observe(request("oops"));

        assertThat(registry.get("polaris.ai.http.attempts")
                .tag("retried", "false").counter().count()).isEqualTo(1);
    }

    @Test
    void registersInterceptorOnHttpClientBuilder() {
        SpringAiOpenAiHttpClient.Builder builder = SpringAiOpenAiHttpClient.builder();

        new ModelRetryCustomizer(registry).customize(builder);

        try (SpringAiOpenAiHttpClient client = builder.build()) {
            assertThat(client.getOkHttpClient().interceptors())
                    .anyMatch(added -> added instanceof ModelRetryCustomizer.RetryObservingInterceptor);
        }
    }

    private static Request request(String retryCount) {
        Request.Builder builder = new Request.Builder()
                .url("https://api.deepseek.com/chat/completions")
                .post(okhttp3.RequestBody.create("{}", okhttp3.MediaType.parse("application/json")));
        if (retryCount != null) {
            builder.header(ModelRetryCustomizer.RETRY_COUNT_HEADER, retryCount);
        }
        return builder.build();
    }

    private java.util.List<String> logs() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }
}
