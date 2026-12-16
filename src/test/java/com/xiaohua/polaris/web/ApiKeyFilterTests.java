package com.xiaohua.polaris.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyFilterTests {

    @Test
    void rejectsMissingKey() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(protectedRequest("POST", "/chat"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("UNAUTHORIZED");
    }

    @Test
    void rejectsWrongKey() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");
        MockHttpServletRequest request = protectedRequest("POST", "/chat");
        request.addHeader(ApiKeyFilter.HEADER, "wrong");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void acceptsHeaderKey() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");
        MockHttpServletRequest request = protectedRequest("POST", "/chat");
        request.addHeader(ApiKeyFilter.HEADER, "secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void acceptsBearerToken() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");
        MockHttpServletRequest request = protectedRequest("POST", "/rag/chat");
        request.addHeader("Authorization", "Bearer secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void protectsMcpEndpoint() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(protectedRequest("POST", "/mcp"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void protectsActuatorMetrics() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(protectedRequest("GET", "/actuator/metrics/polaris.ai.tokens"),
                response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("UNAUTHORIZED");
    }

    @Test
    void acceptsKeyForActuatorMetrics() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");
        MockHttpServletRequest request = protectedRequest("GET", "/actuator/metrics");
        request.addHeader(ApiKeyFilter.HEADER, "secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void leavesActuatorHealthOpen() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(protectedRequest("GET", "/actuator/health"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void protectsConversationUsageEndpoint() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(protectedRequest("GET", "/usage/conversation/c1"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void leavesUnprotectedPathsOpen() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(protectedRequest("GET", "/hello"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void disabledWhenKeyBlank() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(protectedRequest("POST", "/chat"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    private static MockHttpServletRequest protectedRequest(String method, String servletPath) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, servletPath);
        request.setServletPath(servletPath);
        return request;
    }
}
