package com.xiaohua.polaris.web;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Locale;
import java.util.concurrent.TimeoutException;

import com.openai.errors.BadRequestException;
import com.openai.errors.NotFoundException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIException;
import com.openai.errors.OpenAIServiceException;
import com.openai.errors.PermissionDeniedException;
import com.openai.errors.RateLimitException;
import com.openai.errors.UnauthorizedException;
import org.springframework.http.HttpStatus;

public final class ModelErrorClassifier {

    public record ModelError(HttpStatus status, String code, String message) {
    }

    private ModelErrorClassifier() {
    }

    public static ModelError classify(Throwable error) {
        if (isTimeout(error)) {
            return new ModelError(HttpStatus.GATEWAY_TIMEOUT, "MODEL_TIMEOUT",
                    "模型调用超时，请稍后重试");
        }
        Throwable modelError = modelCause(error);
        if (modelError instanceof OpenAIServiceException service) {
            int status = service.statusCode();
            if (status == 401 || status == 403
                    || modelError instanceof UnauthorizedException
                    || modelError instanceof PermissionDeniedException) {
                return new ModelError(HttpStatus.BAD_GATEWAY, "MODEL_AUTH_FAILED",
                        "模型鉴权失败，请检查 DEEPSEEK_API_KEY 是否有效");
            }
            if (status == 404 || modelError instanceof NotFoundException) {
                return new ModelError(HttpStatus.BAD_GATEWAY, "MODEL_NOT_FOUND",
                        "模型不存在或不可用，请检查 DEEPSEEK_MODEL");
            }
            if (status == 429 || modelError instanceof RateLimitException) {
                return new ModelError(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_RATE_LIMITED",
                        "模型服务限流，请稍后重试");
            }
            if (status == 400 && modelError instanceof BadRequestException
                    && looksLikeModelError(modelError.getMessage())) {
                return new ModelError(HttpStatus.BAD_GATEWAY, "MODEL_NOT_FOUND",
                        "模型不存在或不可用，请检查 DEEPSEEK_MODEL");
            }
            return new ModelError(HttpStatus.BAD_GATEWAY, "MODEL_ERROR", "模型调用失败，请稍后重试");
        }
        if (modelError instanceof OpenAIIoException) {
            return new ModelError(HttpStatus.BAD_GATEWAY, "MODEL_UNAVAILABLE",
                    "模型服务不可达，请检查网络或 DEEPSEEK_BASE_URL");
        }
        return new ModelError(HttpStatus.BAD_GATEWAY, "MODEL_ERROR", "模型调用失败，请稍后重试");
    }

    private static Throwable modelCause(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof OpenAIException) {
                return current;
            }
            if (current.getCause() == current) {
                break;
            }
        }
        return error;
    }

    private static boolean looksLikeModelError(String message) {
        String text = message == null ? "" : message.toLowerCase(Locale.ROOT);
        return text.contains("model")
                && (text.contains("not exist") || text.contains("not found")
                        || text.contains("does not exist") || text.contains("invalid")
                        || text.contains("supported api model") || text.contains("model names"));
    }

    private static boolean isTimeout(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof TimeoutException
                    || current instanceof HttpTimeoutException
                    || current instanceof SocketTimeoutException) {
                return true;
            }
            String message = current.getMessage();
            if (message != null) {
                String text = message.toLowerCase(Locale.ROOT);
                if (text.contains("timeout") || text.contains("timed out") || text.contains("time out")) {
                    return true;
                }
            }
            if (current.getCause() == current) {
                break;
            }
        }
        return false;
    }
}
