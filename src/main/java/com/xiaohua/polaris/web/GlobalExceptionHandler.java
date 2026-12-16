package com.xiaohua.polaris.web;

import com.openai.errors.OpenAIException;
import com.xiaohua.polaris.observability.TraceId;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleResponseStatus(ResponseStatusException error) {
        HttpStatus status = HttpStatus.resolve(error.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String message = StringUtils.hasText(error.getReason()) ? error.getReason() : status.getReasonPhrase();
        return ResponseEntity.status(status).body(new ApiErrorResponse(status.name(), message, null));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class,
            MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiErrorResponse> handleInvalidRequest(Exception error) {
        return ResponseEntity.badRequest()
                .body(new ApiErrorResponse("INVALID_REQUEST", "请求参数或请求体格式错误", null));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(NoResourceFoundException error) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiErrorResponse("NOT_FOUND", "接口不存在", null));
    }

    @ExceptionHandler(OpenAIException.class)
    public ResponseEntity<ApiErrorResponse> handleModelError(OpenAIException error, HttpServletRequest request) {
        ModelErrorClassifier.ModelError modelError = ModelErrorClassifier.classify(error);
        String traceId = TraceId.currentOrNew();
        log.error("模型调用失败 traceId={} code={} status={} path={}", traceId, modelError.code(),
                modelError.status().value(), request.getRequestURI(), error);
        return ResponseEntity.status(modelError.status())
                .body(new ApiErrorResponse(modelError.code(), modelError.message(), traceId));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception error, HttpServletRequest request) {
        String traceId = TraceId.currentOrNew();
        log.error("未处理异常 traceId={} path={}", traceId, request.getRequestURI(), error);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorResponse("INTERNAL_ERROR", "服务内部错误，请稍后重试", traceId));
    }
}
