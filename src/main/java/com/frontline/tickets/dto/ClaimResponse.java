package com.frontline.tickets.dto;

import com.frontline.tickets.model.ClaimStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * What the API returns for a claim. The idempotency key is never included.
 * Phone and email are shown in full to staff only; everyone else gets masked() values.
 */
public record ClaimResponse(
        @Schema(description = "Claim id; the same id is in the Location header") Long id,
        @Schema(description = "Id of the event the claim was made for. Public on purpose: the claim keeps it even if the event is deleted")
        Long eventId,
        @Schema(description = "Id of the ticket type the claim was made for. Public on purpose, like eventId")
        Long ticketTypeId,
        @Schema(description = "Event name when the claim was made (a copy; later edits do not change it)") String eventName,
        @Schema(description = "Ticket type name when the claim was made (a copy)") String ticketTypeName,
        @Schema(description = "Price paid: the ticket type price when the claim was made (a copy)") BigDecimal price,
        @Schema(description = "Buyer name") String buyerName,
        @Schema(description = "Digits only. Full for staff; otherwise only the last 4 digits", example = "********4567")
        String buyerPhone,
        @Schema(description = "Lowercase. Full for staff; otherwise the first letter and the domain", example = "a***@example.com")
        String buyerEmail,
        @Schema(description = "ACTIVE, or CANCELLED after a cancellation") ClaimStatus status,
        @Schema(description = "When the claim was made") Instant claimedAt,
        @Schema(description = "When the claim was cancelled; null while it is active") Instant cancelledAt) {

    private static final int VISIBLE_PHONE_DIGITS = 4;

    /** A copy with the phone and email partly hidden, for callers who are not staff. */
    public ClaimResponse masked() {
        return new ClaimResponse(id, eventId, ticketTypeId, eventName, ticketTypeName, price,
                buyerName, maskPhone(buyerPhone), maskEmail(buyerEmail), status, claimedAt, cancelledAt);
    }

    /** "233241234567" becomes "********4567": only the last 4 digits stay. */
    static String maskPhone(String phone) {
        if (phone.length() <= VISIBLE_PHONE_DIGITS) {
            return phone;
        }
        int hidden = phone.length() - VISIBLE_PHONE_DIGITS;
        return "*".repeat(hidden) + phone.substring(hidden);
    }

    /** "ama@example.com" becomes "a***@example.com": the first letter and the domain stay. */
    static String maskEmail(String email) {
        int at = email.indexOf('@');
        return email.charAt(0) + "***" + email.substring(at);
    }
}
