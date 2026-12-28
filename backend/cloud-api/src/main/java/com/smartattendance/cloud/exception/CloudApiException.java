package com.smartattendance.cloud.exception;

import org.springframework.http.HttpStatus;

public class CloudApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public CloudApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
