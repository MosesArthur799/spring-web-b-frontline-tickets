package com.frontline.tickets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Claim a ticket: the happy paths, staff access and every error path except retries (see ClaimRetryTest).
@ExtendWith(OutputCaptureExtension.class)
class ClaimApiTest extends ApiTestSupport {

    // ---- happy paths ----

    @Test
    void claimsATicket() throws Exception {
        claim(EARLY_BIRD, newKey(), AMA)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/claims/1")))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.eventId").value(1))
                .andExpect(jsonPath("$.ticketTypeId").value(2))
                .andExpect(jsonPath("$.eventName").value("Highlife Night"))
                .andExpect(jsonPath("$.ticketTypeName").value("Early bird"))
                .andExpect(jsonPath("$.price").value(100.0))
                .andExpect(jsonPath("$.buyerName").value("Ama M."))
                .andExpect(jsonPath("$.buyerPhone").value("********4567"))
                .andExpect(jsonPath("$.buyerEmail").value("a***@example.com"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.claimedAt").exists())
                .andExpect(jsonPath("$.cancelledAt").isEmpty())
                .andExpect(jsonPath("$.idempotencyKey").doesNotExist());
    }

    @Test
    void findsAClaimByIdAndByBuyerEmailAndInTheHistory() throws Exception {
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isCreated());
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isCreated());

        mockMvc.perform(get("/api/claims/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2));

        mockMvc.perform(asStaff(get("/api/claims").param("buyerEmail", " AMA@example.COM ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[1].id").value(2));

        mockMvc.perform(asStaff(get(EARLY_BIRD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(1));
    }

    @Test
    void lookupByAnUnknownEmailGivesAnEmptyList() throws Exception {
        mockMvc.perform(asStaff(get("/api/claims").param("buyerEmail", "nobody@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aClaimKeepsThePriceAndNamesItWasMadeWith() throws Exception {
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isCreated());

        mockMvc.perform(put("/api/events/1/ticket-types/2").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Late bird\",\"price\":180.00,\"capacity\":50}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/claims/1"))
                .andExpect(jsonPath("$.ticketTypeName").value("Early bird"))
                .andExpect(jsonPath("$.price").value(100.0));
    }

    @Test
    void theOpenApiDescriptionListsTheClaimEndpoints() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/events/{eventId}/ticket-types/{ticketTypeId}/claims'].post").exists())
                .andExpect(jsonPath("$.paths['/api/events/{eventId}/ticket-types/{ticketTypeId}/claims'].post.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/claims/{claimId}'].get").exists())
                .andExpect(jsonPath("$.paths['/api/claims'].get").exists())
                .andExpect(jsonPath("$.paths['/api/claims/{claimId}/cancellation'].post").exists())
                .andExpect(jsonPath("$.paths['/api/events/{eventId}/ticket-types/{ticketTypeId}/claims'].post.responses['201'].headers.Location").exists())
                .andExpect(jsonPath("$.paths['/api/events/{eventId}/ticket-types/{ticketTypeId}/claims'].post.responses['409'].content.*.schema['$ref']")
                        .value(hasItem(endsWith("/ApiError"))))
                .andExpect(jsonPath("$.paths['/api/claims/{claimId}'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/claims'].get.responses['401']").exists())
                .andExpect(jsonPath("$.info.title").value("Frontline Tickets API"));
    }

    // ---- staff access ----

    @Test
    void staffSeeTheBuyerDetailsInFullAndEveryoneElseSeesThemMasked() throws Exception {
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isCreated());

        mockMvc.perform(get("/api/claims/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buyerName").value("Ama M."))
                .andExpect(jsonPath("$.buyerPhone").value("********4567"))
                .andExpect(jsonPath("$.buyerEmail").value("a***@example.com"));

        mockMvc.perform(asStaff(get("/api/claims/1")))
                .andExpect(jsonPath("$.buyerName").value("Ama Mensah"))
                .andExpect(jsonPath("$.buyerPhone").value("233241234567"))
                .andExpect(jsonPath("$.buyerEmail").value("ama@example.com"));
    }

    @Test
    void theEmailLookupAndTheHistoryAreStaffOnly() throws Exception {
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isCreated());

        mockMvc.perform(get("/api/claims").param("buyerEmail", "ama@example.com"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Staff only: send a valid X-Staff-Token header"));
        mockMvc.perform(get("/api/claims").param("buyerEmail", "ama@example.com").header(STAFF_HEADER, "wrong-token"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(EARLY_BIRD))
                .andExpect(status().isUnauthorized());
    }

    // ---- 400 ----

    @Test
    void rejectsAMissingKey() throws Exception {
        claim(EARLY_BIRD, null, AMA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
    }

    @Test
    void rejectsAKeyThatIsNotAUuid() throws Exception {
        claim(EARLY_BIRD, "order-123", AMA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").value("Idempotency-Key must be a UUID"));
    }

    @Test
    void rejectsAnInvalidBodyWithFieldDetails() throws Exception {
        claim(EARLY_BIRD, newKey(), "{\"buyerName\":\"  \",\"buyerPhone\":\"024-123\",\"buyerEmail\":\"not-an-email\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fields.buyerName").exists())
                .andExpect(jsonPath("$.fields.buyerPhone").exists())
                .andExpect(jsonPath("$.fields.buyerEmail").exists());
    }

    @Test
    void rejectsABodyThatIsNotJson() throws Exception {
        claim(EARLY_BIRD, newKey(), "{not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void reportsABadBodyAndAMissingKeyTogether() throws Exception {
        claim(EARLY_BIRD, null, "{\"buyerName\":\"\",\"buyerPhone\":\"0241234567\",\"buyerEmail\":\"a@b.com\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.buyerName").exists())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").value("Idempotency-Key header is required"));
    }

    @Test
    void rejectsAnEmailWithoutADomainDot() throws Exception {
        claim(EARLY_BIRD, newKey(), "{\"buyerName\":\"Ama\",\"buyerPhone\":\"0241234567\",\"buyerEmail\":\"ama@x\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.buyerEmail").exists());
    }

    @Test
    void emailLookupWithoutTheParameterIsABadRequest() throws Exception {
        mockMvc.perform(asStaff(get("/api/claims")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.buyerEmail").exists());
    }

    @Test
    void emailLookupWithABlankParameterIsABadRequest() throws Exception {
        mockMvc.perform(asStaff(get("/api/claims").param("buyerEmail", "  ")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.buyerEmail").exists());
    }

    @Test
    void anIdThatIsNotANumberIsABadRequestInTheErrorShape() throws Exception {
        mockMvc.perform(get("/api/claims/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fields.claimId").value("must be a whole number"));
    }

    // ---- other HTTP errors keep the same error shape ----

    @Test
    void aWrongMethodGives405InTheErrorShape() throws Exception {
        mockMvc.perform(delete("/api/claims/1"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.error").value("Method Not Allowed"));
    }

    @Test
    void aWrongContentTypeGives415InTheErrorShape() throws Exception {
        mockMvc.perform(post(EARLY_BIRD).header("Idempotency-Key", newKey())
                        .contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
    }

    @Test
    void aBadRequestStoresNothing() throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, "{\"buyerName\":\"\",\"buyerPhone\":\"0241234567\",\"buyerEmail\":\"a@b.com\"}")
                .andExpect(status().isBadRequest());
        claim(EARLY_BIRD, key, AMA).andExpect(status().isCreated());
    }

    @Test
    void aRefusedClaimIsLoggedWithItsPathAndKeyButNotTheBuyer(CapturedOutput output) throws Exception {
        String key = newKey();
        claim(EARLY_BIRD, key, "{\"buyerName\":\"\",\"buyerPhone\":\"0241234567\",\"buyerEmail\":\"esi@example.com\"}")
                .andExpect(status().isBadRequest());

        String log = output.getOut();
        assertTrue(log.contains("Refused request: 400"));
        assertTrue(log.contains("POST " + EARLY_BIRD + ", key " + key));
        assertFalse(log.contains("esi@example.com"), "no buyer details in the log");
    }

    @Test
    void anAcceptHeaderWithoutJsonGets406AndNothingIsSaved() throws Exception {
        mockMvc.perform(post(EARLY_BIRD).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_XML).content(AMA))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(406));

        mockMvc.perform(asStaff(get(EARLY_BIRD))).andExpect(jsonPath("$.length()").value(0));
    }

    // ---- 404 ----

    @Test
    void refusesAnUnknownEvent() throws Exception {
        claim("/api/events/99/ticket-types/2/claims", newKey(), AMA).andExpect(status().isNotFound());
    }

    @Test
    void refusesAnUnknownTicketType() throws Exception {
        claim("/api/events/1/ticket-types/99/claims", newKey(), AMA).andExpect(status().isNotFound());
    }

    @Test
    void refusesATicketTypeOfAnotherEvent() throws Exception {
        claim("/api/events/1/ticket-types/3/claims", newKey(), AMA).andExpect(status().isNotFound());
    }

    @Test
    void aMissingClaimIsNotFound() throws Exception {
        mockMvc.perform(get("/api/claims/42"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Claim 42 not found"));
    }

    @Test
    void historyOfAnUnknownTicketTypeIsNotFound() throws Exception {
        mockMvc.perform(asStaff(get("/api/events/1/ticket-types/99/claims"))).andExpect(status().isNotFound());
    }

    // ---- 409 ----

    @Test
    void refusesAClaimWhenSoldOut() throws Exception {
        for (int i = 0; i < 5; i++) {
            claim(CONFERENCE_PASS, newKey(), AMA).andExpect(status().isCreated());
        }
        claim(CONFERENCE_PASS, newKey(), AMA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Ticket type 3 is sold out"));
    }

    @Test
    void refusesAClaimForAnEventThatHasAlreadyStarted() throws Exception {
        mockMvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Old show\",\"venue\":\"Accra\",\"startsAt\":\"2000-01-01T20:00:00\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/events/3/ticket-types").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Standard\",\"price\":50.00,\"capacity\":10}"))
                .andExpect(status().isCreated());

        claim("/api/events/3/ticket-types/4/claims", newKey(), AMA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Event 3 has already started"));
    }

    @Test
    void cuttingCapacityBelowTheClaimsKeepsThemButRefusesNewOnes() throws Exception {
        for (int i = 0; i < 3; i++) {
            claim(CONFERENCE_PASS, newKey(), AMA).andExpect(status().isCreated());
        }
        mockMvc.perform(put("/api/events/2/ticket-types/3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Conference pass\",\"price\":300.00,\"capacity\":2}"))
                .andExpect(status().isOk());

        mockMvc.perform(asStaff(get(CONFERENCE_PASS)))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[2].status").value("ACTIVE"));
        claim(CONFERENCE_PASS, newKey(), AMA).andExpect(status().isConflict());
    }
}
