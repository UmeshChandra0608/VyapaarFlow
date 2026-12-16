package com.vyapaarflow.exception;

import org.springframework.http.HttpStatus;

/**
 * Base runtime exception carrying an explicit HTTP status for API error responses.
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
