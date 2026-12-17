package com.llmgateway.gateway.exception;

public class UnsupportedModelException extends RuntimeException {
    public UnsupportedModelException(String model) {
        super("Unsupported model: " + model);
    }
}
