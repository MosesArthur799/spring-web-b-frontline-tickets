package com.frontline.tickets.exception;

/** The Idempotency-Key header is missing or is not a UUID. Mapped to 400 Bad Request. */
public class InvalidIdempotencyKeyException extends RuntimeException {
    public InvalidIdempotencyKeyException(String message) { super(message); }
}
