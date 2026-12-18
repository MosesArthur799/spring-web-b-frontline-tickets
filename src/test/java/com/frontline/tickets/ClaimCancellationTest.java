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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// The improvement: a one-way cancellation that frees the seat and keeps the claim.
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ClaimCancellationTest {

    static final String CONFERENCE_PASS = "/api/events/2/ticket-types/3/claims"; // 5 seats
    static final String AMA = "{\"buyerName\":\"Ama Mensah\",\"buyerPhone\":\"0241234567\",\"buyerEmail\":\"ama@example.com\"}";

    @Autowired
    private MockMvc mockMvc;

    private ResultActions claim() throws Exception {
        return mockMvc.perform(post(CONFERENCE_PASS).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(AMA));
    }

    private ResultActions cancel(long id) throws Exception {
        return mockMvc.perform(post("/api/claims/" + id + "/cancellation"));
    }

    @Test
    void cancelsAClaimAndKeepsIt() throws Exception {
        claim().andExpect(status().isCreated());

        cancel(1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelledAt").exists())
                .andExpect(jsonPath("$.buyerName").value("Ama Mensah"));

        mockMvc.perform(get("/api/claims/1")).andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(get(CONFERENCE_PASS)).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void cancellingTwiceChangesNothing() throws Exception {
        claim().andExpect(status().isCreated());
        String first = cancel(1).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = cancel(1).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(first, second);
    }

    @Test
    void cancellingAMissingClaimIsNotFound() throws Exception {
        cancel(42).andExpect(status().isNotFound());
    }

    @Test
    void cancellingFreesTheSeat() throws Exception {
        for (int i = 0; i < 5; i++) {
            claim().andExpect(status().isCreated());
        }
        claim().andExpect(status().isConflict());

        cancel(3).andExpect(status().isOk());

        claim().andExpect(status().isCreated());
        claim().andExpect(status().isConflict());
    }

    @Test
    void aClaimCanBeCancelledAfterItsTicketTypeIsDeleted() throws Exception {
        claim().andExpect(status().isCreated());
        mockMvc.perform(delete("/api/events/2/ticket-types/3")).andExpect(status().isNoContent());

        cancel(1).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }
}
