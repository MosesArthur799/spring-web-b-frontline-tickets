package com.frontline.tickets.exception;

/** The event has already started, so no more tickets can be claimed for it. Mapped to 409 Conflict. */
public class EventStartedException extends RuntimeException {
    public EventStartedException(String message) {
        super(message);
    }
}
