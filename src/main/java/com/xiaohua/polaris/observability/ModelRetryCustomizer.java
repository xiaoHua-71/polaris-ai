package com.xiaohua.polaris.observability;

import java.io.IOException;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.openai.http.okhttp.OpenAiHttpClientBuilderCustomizer;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;
import org.springframework.stereotype.Component;

/**
 * 观察 OpenAI SDK 内部重试：SDK 每次重发请求都会带递增的
 * {@code X-Stainless-Retry-Count} 请求头，在 OkHttp 拦截器里计数。
 */
@Component
public class ModelRetryCustomizer implements OpenAiHttpClientBuilderCustomizer {

    static final String RETRY_COUNT_HEADER = "X-Stainless-Retry-Count";

    private final MeterRegistry meterRegistry;

    public ModelRetryCustomizer(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Override
    public void customize(SpringAiOpenAiHttpClient.Builder builder) {
        builder.interceptor(new RetryObservingInterceptor(meterRegistry));
    }

    static final class RetryObservingInterceptor implements Interceptor {

        private static final Logger log = LoggerFactory.getLogger(RetryObservingInterceptor.class);

        private final MeterRegistry meterRegistry;

        RetryObservingInterceptor(MeterRegistry meterRegistry) {
            this.meterRegistry = meterRegistry;
        }

        @Override
        public Response intercept(Chain chain) throws IOException {
            Request request = chain.request();
            observe(request);
            return chain.proceed(request);
        }

        void observe(Request request) {
            int retryCount = parseRetryCount(request.header(RETRY_COUNT_HEADER));
            boolean retried = retryCount > 0;
            Counter.builder("polaris.ai.http.attempts")
                    .tag("retried", Boolean.toString(retried))
                    .register(meterRegistry)
                    .increment();
            if (retried) {
                Counter.builder("polaris.ai.http.retries")
                        .register(meterRegistry)
                        .increment();
                log.warn("ai_retry retryCount={} method={} path={}",
                        retryCount, request.method(), request.url().encodedPath());
            }
        }

        private static int parseRetryCount(String header) {
            if (header == null || header.isBlank()) {
                return 0;
            }
            try {
                return Math.max(0, Integer.parseInt(header.trim()));
            }
            catch (NumberFormatException error) {
                return 0;
            }
        }
    }
}
