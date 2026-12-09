package com.seatflow.booking.web;

import org.springframework.http.HttpStatus;

/** An expected failure that becomes an RFC 9457 problem response. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
