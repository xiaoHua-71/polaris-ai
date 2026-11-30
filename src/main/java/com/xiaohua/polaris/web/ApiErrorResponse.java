package com.xiaohua.polaris.web;

public record ApiErrorResponse(String code, String message, String traceId) {
}
