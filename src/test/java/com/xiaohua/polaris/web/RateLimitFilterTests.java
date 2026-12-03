package com.xiaohua.polaris.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTests {

    @Test
    void rejectsRequestsOverLimit() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1);

        MockHttpServletResponse first = new MockHttpServletResponse();
        filter.doFilter(chatRequest(), first, new MockFilterChain());
        assertThat(first.getStatus()).isEqualTo(200);

        MockHttpServletResponse second = new MockHttpServletResponse();
        filter.doFilter(chatRequest(), second, new MockFilterChain());
        assertThat(second.getStatus()).isEqualTo(429);
        assertThat(second.getContentAsString()).contains("RATE_LIMITED");
    }

    @Test
    void limitsMcpPath() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1);

        MockHttpServletResponse first = new MockHttpServletResponse();
        filter.doFilter(mcpRequest(), first, new MockFilterChain());
        assertThat(first.getStatus()).isEqualTo(200);

        MockHttpServletResponse second = new MockHttpServletResponse();
        filter.doFilter(mcpRequest(), second, new MockFilterChain());
        assertThat(second.getStatus()).isEqualTo(429);
        assertThat(second.getContentAsString()).contains("RATE_LIMITED");
    }

    @Test
    void doesNotLimitOtherPaths() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1);

        for (int i = 0; i < 2; i++) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/hello");
            request.setServletPath("/hello");
            filter.doFilter(request, response, new MockFilterChain());
            assertThat(response.getStatus()).isEqualTo(200);
        }
    }

    private static MockHttpServletRequest chatRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/chat");
        request.setServletPath("/chat");
        return request;
    }

    private static MockHttpServletRequest mcpRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setServletPath("/mcp");
        return request;
    }
}
