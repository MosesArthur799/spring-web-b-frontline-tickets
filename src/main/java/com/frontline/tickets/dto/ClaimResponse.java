package com.frontline.tickets.dto;

import com.frontline.tickets.model.ClaimStatus;

import java.math.BigDecimal;
import java.time.Instant;

/** What the API returns for a claim. The idempotency key is never included. */
public record ClaimResponse(
        Long id,
        Long eventId,
        Long ticketTypeId,
        String eventName,
        String ticketTypeName,
        BigDecimal price,
        String buyerName,
        String buyerPhone,
        String buyerEmail,
        ClaimStatus status,
        Instant claimedAt,
        Instant cancelledAt) {
}
