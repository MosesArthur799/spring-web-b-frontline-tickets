package com.frontline.tickets;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// The improvement: a one-way, staff-only cancellation that frees the seat and keeps the claim.
class ClaimCancellationTest extends ApiTestSupport {

    private ResultActions claimAConferencePass() throws Exception {
        return claim(CONFERENCE_PASS, newKey(), AMA);
    }

    @Test
    void cancelsAClaimAndKeepsIt() throws Exception {
        claimAConferencePass().andExpect(status().isCreated());

        cancel(1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelledAt").exists())
                .andExpect(jsonPath("$.buyerName").value("Ama Mensah"));

        mockMvc.perform(get("/api/claims/1")).andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(asStaff(get(CONFERENCE_PASS))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void cancellingTwiceChangesNothing() throws Exception {
        claimAConferencePass().andExpect(status().isCreated());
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
            claimAConferencePass().andExpect(status().isCreated());
        }
        claimAConferencePass().andExpect(status().isConflict());

        cancel(3).andExpect(status().isOk());

        claimAConferencePass().andExpect(status().isCreated());
        claimAConferencePass().andExpect(status().isConflict());
    }

    @Test
    void aClaimCanBeCancelledAfterItsTicketTypeIsDeleted() throws Exception {
        claimAConferencePass().andExpect(status().isCreated());
        mockMvc.perform(delete("/api/events/2/ticket-types/3")).andExpect(status().isNoContent());

        cancel(1).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void cancellingWithoutTheStaffTokenIsRefusedAndChangesNothing() throws Exception {
        claimAConferencePass().andExpect(status().isCreated());

        mockMvc.perform(post("/api/claims/1/cancellation"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/claims/1")).andExpect(jsonPath("$.status").value("ACTIVE"));
    }
}
