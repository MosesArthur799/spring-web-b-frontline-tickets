package com.frontline.tickets.exception;

/** The ticket type has no seats left. Mapped to 409 Conflict. */
public class SoldOutException extends RuntimeException {
    public SoldOutException(String message) {
        super(message);
    }
}
