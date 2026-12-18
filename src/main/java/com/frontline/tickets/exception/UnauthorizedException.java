package com.frontline.tickets.exception;

/** The caller is not staff (no X-Staff-Token header, or the wrong one). Mapped to 401 Unauthorized. */
public class UnauthorizedException extends RuntimeException {
    public UnauthorizedException(String message) {
        super(message);
    }
}
