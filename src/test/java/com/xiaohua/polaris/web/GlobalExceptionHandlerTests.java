package com.xiaohua.polaris.web;

import com.openai.errors.UnauthorizedException;
import com.xiaohua.polaris.observability.TraceId;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerTests {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/chat");

    @Test
    void formatsResponseStatusException() {
        var response = handler.handleResponseStatus(
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "message 不能为空"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("BAD_REQUEST");
        assertThat(response.getBody().message()).isEqualTo("message 不能为空");
        assertThat(response.getBody().traceId()).isNull();
    }

    @Test
    void formatsInvalidRequest() {
        var response = handler.handleInvalidRequest(mock(HttpMessageNotReadableException.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void formatsNotFound() {
        var response = handler.handleNotFound(mock(NoResourceFoundException.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("NOT_FOUND");
    }

    @Test
    void formatsModelAuthFailure() {
        UnauthorizedException error = mock(UnauthorizedException.class);
        when(error.statusCode()).thenReturn(401);

        var response = handler.handleModelError(error, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("MODEL_AUTH_FAILED");
        assertThat(response.getBody().message()).contains("DEEPSEEK_API_KEY");
        assertThat(response.getBody().traceId()).isNotBlank();
    }

    @Test
    void formatsUnexpectedErrorWithoutLeakingMessage() {
        var response = handler.handleUnexpected(new RuntimeException("secret detail"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.getBody().message()).doesNotContain("secret detail");
        assertThat(response.getBody().traceId()).isNotBlank();
    }

    @Test
    void reusesCurrentMdcTraceId() {
        MDC.put(TraceId.MDC_KEY, "trace-from-filter");
        try {
            var response = handler.handleUnexpected(new RuntimeException("boom"), request);

            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().traceId()).isEqualTo("trace-from-filter");
        }
        finally {
            MDC.remove(TraceId.MDC_KEY);
        }
    }
}
