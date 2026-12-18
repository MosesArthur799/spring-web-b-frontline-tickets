package com.frontline.tickets.exception;

/** An Idempotency-Key was sent again with a different request. Mapped to 422 Unprocessable Content. */
public class IdempotencyKeyReusedException extends RuntimeException {
    public IdempotencyKeyReusedException(String message) {
        super(message);
    }
}
