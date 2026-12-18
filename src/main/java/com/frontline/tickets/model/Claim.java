package com.frontline.tickets.model;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One ticket given to one buyer. Works like a receipt: the event name, ticket type name and
 * price are copied when the claim is made, so later edits to the event or ticket type never
 * change what the claim shows. The only change a claim can have is a one-way cancellation.
 *
 * New claims are made with newActive(...); the long constructor is private.
 */
public class Claim {
    private final Long id;
    private final Long eventId;
    private final Long ticketTypeId;
    private final String eventName;
    private final String ticketTypeName;
    private final BigDecimal price;
    private final String buyerName;
    private final String buyerPhone;
    private final String buyerEmail;
    private final ClaimStatus status;
    private final Instant claimedAt;
    private final Instant cancelledAt;
    private final String idempotencyKey;

    private Claim(Long id, Long eventId, Long ticketTypeId, String eventName, String ticketTypeName,
                  BigDecimal price, String buyerName, String buyerPhone, String buyerEmail,
                  ClaimStatus status, Instant claimedAt, Instant cancelledAt, String idempotencyKey) {
        this.id = id;
        this.eventId = eventId;
        this.ticketTypeId = ticketTypeId;
        this.eventName = eventName;
        this.ticketTypeName = ticketTypeName;
        this.price = price;
        this.buyerName = buyerName;
        this.buyerPhone = buyerPhone;
        this.buyerEmail = buyerEmail;
        this.status = status;
        this.claimedAt = claimedAt;
        this.cancelledAt = cancelledAt;
        this.idempotencyKey = idempotencyKey;
    }

    /**
     * A new, active claim with no id yet (the repository gives it one). The event name, ticket
     * type name and price are copied from the event and ticket type, like a receipt.
     */
    public static Claim newActive(Event event, TicketType ticketType, String buyerName, String buyerPhone,
                                  String buyerEmail, String idempotencyKey, Instant claimedAt) {
        return new Claim(null, event.getId(), ticketType.getId(),
                event.getName(), ticketType.getName(), ticketType.getPrice(),
                buyerName, buyerPhone, buyerEmail,
                ClaimStatus.ACTIVE, claimedAt, null, idempotencyKey);
    }

    /** A copy of this claim with the given id; every other value is kept. */
    public Claim withId(Long newId) {
        return new Claim(newId, eventId, ticketTypeId, eventName, ticketTypeName, price,
                buyerName, buyerPhone, buyerEmail, status, claimedAt, cancelledAt, idempotencyKey);
    }

    /** A copy of this claim marked as cancelled at the given time; every other value is kept. */
    public Claim withCancellation(Instant when) {
        return new Claim(id, eventId, ticketTypeId, eventName, ticketTypeName, price,
                buyerName, buyerPhone, buyerEmail, ClaimStatus.CANCELLED, claimedAt, when, idempotencyKey);
    }

    public boolean isActive() {
        return status == ClaimStatus.ACTIVE;
    }

    public Long getId() {
        return id;
    }

    public Long getEventId() {
        return eventId;
    }

    public Long getTicketTypeId() {
        return ticketTypeId;
    }

    public String getEventName() {
        return eventName;
    }

    public String getTicketTypeName() {
        return ticketTypeName;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getBuyerName() {
        return buyerName;
    }

    public String getBuyerPhone() {
        return buyerPhone;
    }

    public String getBuyerEmail() {
        return buyerEmail;
    }

    public ClaimStatus getStatus() {
        return status;
    }

    public Instant getClaimedAt() {
        return claimedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }
}
