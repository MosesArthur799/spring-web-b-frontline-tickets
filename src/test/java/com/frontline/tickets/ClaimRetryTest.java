package com.frontline.tickets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Retry safety: the same request sent twice must never make two claims.
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ClaimRetryTest {

    static final String EARLY_BIRD = "/api/events/1/ticket-types/2/claims";
    static final String GENERAL = "/api/events/1/ticket-types/1/claims";
    static final String CONFERENCE_PASS = "/api/events/2/ticket-types/3/claims"; // 5 seats
    static final String AMA = "{\"buyerName\":\"Ama Mensah\",\"buyerPhone\":\"+233241234567\",\"buyerEmail\":\"ama@example.com\"}";
    static final String KOFI = "{\"buyerName\":\"Kofi Boateng\",\"buyerPhone\":\"0201234567\",\"buyerEmail\":\"kofi@example.com\"}";

    @Autowired
    private MockMvc mockMvc;

    private ResultActions claim(String uri, String key, String body) throws Exception {
        return mockMvc.perform(post(uri).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private void expectClaimCount(String historyUri, int count) throws Exception {
        mockMvc.perform(get(historyUri)).andExpect(jsonPath("$.length()").value(count));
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
        mockMvc.perform(get(EARLY_BIRD)).andExpect(status().isNotFound());
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isNotFound());
    }

    @Test
    void aLateRetryNeverRevivesACancelledClaim() throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, AMA).andExpect(status().isCreated());
        mockMvc.perform(post("/api/claims/1/cancellation")).andExpect(status().isOk());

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
        mockMvc.perform(post("/api/claims/1/cancellation")).andExpect(status().isOk());

        claim(CONFERENCE_PASS, key, AMA).andExpect(status().isCreated());
    }
}
