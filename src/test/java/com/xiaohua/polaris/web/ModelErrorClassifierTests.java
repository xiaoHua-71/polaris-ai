package com.xiaohua.polaris.web;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

import com.openai.errors.BadRequestException;
import com.openai.errors.NotFoundException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIException;
import com.openai.errors.OpenAIServiceException;
import com.openai.errors.RateLimitException;
import com.openai.errors.UnauthorizedException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ModelErrorClassifierTests {

    @Test
    void mapsUnauthorizedToAuthFailure() {
        UnauthorizedException error = mock(UnauthorizedException.class);
        when(error.statusCode()).thenReturn(401);

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_AUTH_FAILED");
        assertThat(result.status().value()).isEqualTo(502);
    }

    @Test
    void mapsNotFoundToModelNotFound() {
        NotFoundException error = mock(NotFoundException.class);
        when(error.statusCode()).thenReturn(404);

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_NOT_FOUND");
    }

    @Test
    void mapsModelNotExistBadRequestToModelNotFound() {
        BadRequestException error = mock(BadRequestException.class);
        when(error.statusCode()).thenReturn(400);
        when(error.getMessage()).thenReturn("Model Not Exist");

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_NOT_FOUND");
    }

    @Test
    void mapsDeepSeekSupportedModelMessageToModelNotFound() {
        BadRequestException error = mock(BadRequestException.class);
        when(error.statusCode()).thenReturn(400);
        when(error.getMessage()).thenReturn(
                "400: The supported API model names are deepseek-flash, deepseek-v4-pro, but you passed no-such-model.");

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_NOT_FOUND");
    }

    @Test
    void mapsOtherBadRequestToGenericModelError() {
        BadRequestException error = mock(BadRequestException.class);
        when(error.statusCode()).thenReturn(400);
        when(error.getMessage()).thenReturn("bad request");

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_ERROR");
    }

    @Test
    void mapsRateLimitToServiceUnavailable() {
        RateLimitException error = mock(RateLimitException.class);
        when(error.statusCode()).thenReturn(429);

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_RATE_LIMITED");
        assertThat(result.status().value()).isEqualTo(503);
    }

    @Test
    void mapsTimeoutCauseToGatewayTimeout() {
        OpenAIIoException error = new OpenAIIoException("request timeout", new TimeoutException());

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_TIMEOUT");
        assertThat(result.status().value()).isEqualTo(504);
    }

    @Test
    void mapsConnectionTimedOutMessageToGatewayTimeout() {
        OpenAIIoException error = new OpenAIIoException("Request failed",
                new java.net.ConnectException("Connection timed out: getsockopt"));

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_TIMEOUT");
        assertThat(result.status().value()).isEqualTo(504);
    }

    @Test
    void mapsIoFailureToUnavailable() {
        OpenAIIoException error = new OpenAIIoException("connection reset", new IOException("reset"));

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_UNAVAILABLE");
    }

    @Test
    void mapsUnknownOpenAiErrorToModelError() {
        var result = ModelErrorClassifier.classify(new OpenAIException("boom"));

        assertThat(result.code()).isEqualTo("MODEL_ERROR");
    }

    @Test
    void doesNotLeakRawErrorMessage() {
        var result = ModelErrorClassifier.classify(
                new IllegalStateException("provider detail: apiKey=secret"));

        assertThat(result.code()).isEqualTo("MODEL_ERROR");
        assertThat(result.message()).doesNotContain("provider", "apiKey", "secret");
    }

    @Test
    void unwrapsCompletionExceptionToClassifyModelError() {
        UnauthorizedException unauthorized = mock(UnauthorizedException.class);
        when(unauthorized.statusCode()).thenReturn(401);

        var result = ModelErrorClassifier.classify(
                new java.util.concurrent.CompletionException(unauthorized));

        assertThat(result.code()).isEqualTo("MODEL_AUTH_FAILED");
        assertThat(result.message()).doesNotContain("401", "Authentication Fails");
    }

    @Test
    void mapsGenericServiceError() {
        OpenAIServiceException error = mock(OpenAIServiceException.class);
        when(error.statusCode()).thenReturn(500);

        var result = ModelErrorClassifier.classify(error);

        assertThat(result.code()).isEqualTo("MODEL_ERROR");
    }
}
