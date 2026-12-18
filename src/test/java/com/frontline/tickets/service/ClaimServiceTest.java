package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.exception.InvalidIdempotencyKeyException;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

// The service's own input rules, for callers that do not go through the controller's validation.
class ClaimServiceTest {

    private static final ClaimRequest AMA = new ClaimRequest("Ama Mensah", "+233241234567", "Ama@Example.com");

    private final ClaimService service =
            new ClaimService(new ClaimRepository(), new TicketTypeRepository(), new EventRepository());

    @Test
    void refusesAMissingOrNonUuidKey() {
        InvalidIdempotencyKeyException missing =
                assertThrows(InvalidIdempotencyKeyException.class, () -> service.claim(1L, 2L, null, AMA));
        InvalidIdempotencyKeyException notUuid =
                assertThrows(InvalidIdempotencyKeyException.class, () -> service.claim(1L, 2L, "order-1", AMA));

        assertEquals("Idempotency-Key header is required", missing.getMessage());
        assertEquals("Idempotency-Key must be a UUID", notUuid.getMessage());
    }

    @Test
    void storesThePhoneAsDigitsAndTheEmailLowercased() {
        String upperCaseUuid = UUID.randomUUID().toString().toUpperCase();
        ClaimResponse claim = service.claim(1L, 2L, upperCaseUuid, AMA).claim();

        assertEquals("233241234567", claim.buyerPhone());
        assertEquals("ama@example.com", claim.buyerEmail());
    }
}
