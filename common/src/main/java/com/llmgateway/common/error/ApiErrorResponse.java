package com.llmgateway.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * OpenAI-compatible error envelope:
 * { "error": { "message": "...", "type": "...", "param": "...", "code": "..." } }
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(ErrorDetail error) {

    public static ApiErrorResponse of(String message, String type, String code) {
        return new ApiErrorResponse(new ErrorDetail(message, type, null, code));
    }

    public static ApiErrorResponse of(String message, String type, String param, String code) {
        return new ApiErrorResponse(new ErrorDetail(message, type, param, code));
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ErrorDetail(
            String message,
            String type,
            String param,
            String code
    ) {}
}
