package com.frontline.tickets;

import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Retry safety: the same request sent twice must never make two claims.
class ClaimRetryTest extends ApiTestSupport {

    private void expectClaimCount(String historyUri, int count) throws Exception {
        mockMvc.perform(asStaff(get(historyUri))).andExpect(jsonPath("$.length()").value(count));
    }

    @Test
    void theSameRequestTwiceGivesOneClaim() throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, AMA).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(1));

        claim(EARLY_BIRD, key, AMA)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(header().string("Location", endsWith("/api/claims/1")))
                .andExpect(jsonPath("$.id").value(1));

        expectClaimCount(EARLY_BIRD, 1);
    }

    @Test
    void aRetryMatchesAfterCleanUpOfCaseAndSpaces() throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, AMA).andExpect(status().isCreated());

        String sameBuyerWrittenDifferently =
                "{\"buyerName\":\"  ama MENSAH \",\"buyerPhone\":\"233241234567\",\"buyerEmail\":\" AMA@example.com\"}";
        claim(EARLY_BIRD, key.toUpperCase(), sameBuyerWrittenDifferently)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
        expectClaimCount(EARLY_BIRD, 1);
    }

    @Test
    void theSameKeyWithADifferentBuyerIsRefused() throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, AMA).andExpect(status().isCreated());

        claim(EARLY_BIRD, key, KOFI)
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.status").value(422));
        expectClaimCount(EARLY_BIRD, 1);
    }

    @Test
    void theSameKeyForTwoTicketTypesIsRefused() throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, AMA).andExpect(status().isCreated());

        claim(GENERAL, key, AMA).andExpect(status().is(422));
        expectClaimCount(GENERAL, 0);
    }

    @Test
    void aRetryAfterTheTicketTypeSellsOutStillGetsTheClaim() throws Exception {
        String key = newKey();
        claim(CONFERENCE_PASS, key, AMA).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(1));
        for (int i = 0; i < 4; i++) {
            claim(CONFERENCE_PASS, newKey(), KOFI).andExpect(status().isCreated());
        }
        claim(CONFERENCE_PASS, newKey(), KOFI).andExpect(status().isConflict());

        claim(CONFERENCE_PASS, key, AMA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
        expectClaimCount(CONFERENCE_PASS, 5);
    }

    @Test
    void aRetryAfterTheTicketTypeIsDeletedStillGetsTheClaim() throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, AMA).andExpect(status().isCreated());
        mockMvc.perform(delete("/api/events/1/ticket-types/2")).andExpect(status().isNoContent());

        claim(EARLY_BIRD, key, AMA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.ticketTypeName").value("Early bird"));
        mockMvc.perform(get("/api/claims/1")).andExpect(status().isOk());
        mockMvc.perform(asStaff(get(EARLY_BIRD))).andExpect(status().isNotFound());
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isNotFound());
    }

    @Test
    void aLateRetryNeverRevivesACancelledClaim() throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, AMA).andExpect(status().isCreated());
        cancel(1).andExpect(status().isOk());

        claim(EARLY_BIRD, key, AMA)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        expectClaimCount(EARLY_BIRD, 1);

        // Buying again after a cancel needs a new key.
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(2));
    }

    @Test
    void aFailedRequestCanBeRetriedAsNew() throws Exception {
        String key = newKey();
        for (int i = 0; i < 5; i++) {
            claim(CONFERENCE_PASS, newKey(), KOFI).andExpect(status().isCreated());
        }
        claim(CONFERENCE_PASS, key, AMA).andExpect(status().isConflict());
        cancel(1).andExpect(status().isOk());

        claim(CONFERENCE_PASS, key, AMA).andExpect(status().isCreated());
    }
}
