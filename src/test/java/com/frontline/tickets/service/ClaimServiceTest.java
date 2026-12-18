package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The service on its own (no web layer): input clean-up, key case, and what it logs.
@ExtendWith(OutputCaptureExtension.class)
class ClaimServiceTest {

    private static final ClaimRequest AMA = new ClaimRequest("Ama Mensah", "+233241234567", "Ama@Example.com");
    private static final ClaimRequest KOFI = new ClaimRequest("Kofi Boateng", "0201234567", "kofi@example.com");

    private final ClaimService service = new ClaimService(
            new ClaimRepository(), new TicketTypeRepository(), new EventRepository(), new InventoryLock());

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    @Test
    void storesThePhoneAsDigitsAndTheEmailLowercased() {
        ClaimResponse claim = service.claim(1L, 2L, newKey(), AMA).claim();

        assertEquals("233241234567", claim.buyerPhone());
        assertEquals("ama@example.com", claim.buyerEmail());
    }

    @Test
    void anUpperCaseKeyCountsAsTheSameKey() {
        String key = newKey();
        ClaimService.ClaimResult first = service.claim(1L, 2L, key, AMA);
        ClaimService.ClaimResult again = service.claim(1L, 2L, key.toUpperCase(), AMA);

        assertTrue(again.replayed());
        assertEquals(first.claim().id(), again.claim().id());
    }

    @Test
    void logsASoldOutRefusalWithItsKeyButNoBuyerDetails(CapturedOutput output) {
        for (int i = 0; i < 5; i++) {
            service.claim(2L, 3L, newKey(), AMA);
        }
        String key = newKey();

        assertThrows(SoldOutException.class, () -> service.claim(2L, 3L, key, AMA));
        assertTrue(output.getOut().contains("Refused claim: ticket type 3 is sold out"), "the reason is logged");
        assertTrue(output.getOut().contains(key), "the key is logged");
        assertFalse(output.getOut().contains("233241234567"), "the phone is not logged");
        assertFalse(output.getOut().contains("ama@example.com"), "the email is not logged");
    }

    @Test
    void logsAReusedKeyWithTheKey(CapturedOutput output) {
        String key = newKey();
        service.claim(1L, 2L, key, AMA);

        assertThrows(IdempotencyKeyReusedException.class, () -> service.claim(1L, 2L, key, KOFI));
        assertTrue(output.getOut().contains("Refused claim: key " + key + " already belongs to claim 1"));
    }
}
