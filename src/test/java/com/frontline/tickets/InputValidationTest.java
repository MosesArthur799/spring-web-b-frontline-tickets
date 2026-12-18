package com.frontline.tickets;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Limits on the event and ticket type input, clear field errors, and what deleting an event removes.
class InputValidationTest extends ApiTestSupport {

    private void postTicketType(String body, String failingField) throws Exception {
        mockMvc.perform(post("/api/events/1/ticket-types").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields." + failingField).exists());
    }

    @Test
    void aMissingCapacityIsNamedAsAFieldError() throws Exception {
        postTicketType("{\"name\":\"X\",\"price\":1}", "capacity");
    }

    @Test
    void ticketTypeValuesHaveLimits() throws Exception {
        postTicketType("{\"name\":\"" + "x".repeat(101) + "\",\"price\":1,\"capacity\":10}", "name");
        postTicketType("{\"name\":\"X\",\"price\":0.001,\"capacity\":10}", "price");
        postTicketType("{\"name\":\"X\",\"price\":1,\"capacity\":2147483647}", "capacity");
    }

    @Test
    void eventNamesAndVenuesHaveLimits() throws Exception {
        mockMvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + "x".repeat(201) + "\",\"venue\":\"Accra\",\"startsAt\":\"2027-03-06T18:00:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").exists());
    }

    @Test
    void aBadDateIsNamedAsAFieldError() throws Exception {
        mockMvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Show\",\"venue\":\"Accra\",\"startsAt\":\"nope\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.startsAt").value("has the wrong type or format"));
    }

    @Test
    void deletingAnEventRemovesItsTicketTypesButKeepsItsClaims() throws Exception {
        claim(EARLY_BIRD, newKey(), AMA).andExpect(status().isCreated());

        mockMvc.perform(delete("/api/events/1")).andExpect(status().isNoContent());

        assertTrue(ticketTypes.findByEventId(1L).isEmpty(), "the event's ticket types are gone");
        mockMvc.perform(get("/api/claims/1")).andExpect(status().isOk());
    }
}
