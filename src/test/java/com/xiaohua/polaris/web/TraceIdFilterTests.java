package com.xiaohua.polaris.web;

import java.util.concurrent.atomic.AtomicReference;

import com.xiaohua.polaris.observability.TraceId;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class TraceIdFilterTests {

    @Test
    void setsMdcTraceIdResponseHeaderAndClearsAfterRequest() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/hello");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> captured = new AtomicReference<>();

        FilterChain chain = (req, res) -> captured.set(MDC.get(TraceId.MDC_KEY));
        filter.doFilter(request, response, chain);

        assertThat(captured.get()).isNotBlank();
        assertThat(response.getHeader(TraceIdFilter.HEADER)).isEqualTo(captured.get());
        assertThat(MDC.get(TraceId.MDC_KEY)).isNull();
    }
}
