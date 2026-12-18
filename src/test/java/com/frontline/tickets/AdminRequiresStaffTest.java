package com.frontline.tickets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// With the switch on (frontline.admin-requires-staff=true), changing events and ticket types needs the staff token.
// Its own Spring context, so the other tests keep the default (switch off, existing contract unchanged).
@SpringBootTest(properties = {"frontline.staff-token=admin-test", "frontline.admin-requires-staff=true"})
@AutoConfigureMockMvc
class AdminRequiresStaffTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void changingEventsAndTicketTypesWithoutTheTokenIsRefused() throws Exception {
        mockMvc.perform(delete("/api/events/1")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/events/2/ticket-types/3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Conference pass\",\"price\":300.00,\"capacity\":1}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Show\",\"venue\":\"Accra\",\"startsAt\":\"2027-03-06T18:00:00\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/events/1")).andExpect(status().isOk()); // reading stays open
    }

    @Test
    void staffCanStillChangeThem() throws Exception {
        mockMvc.perform(put("/api/events/2/ticket-types/3").header("X-Staff-Token", "admin-test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Conference pass\",\"price\":300.00,\"capacity\":5}"))
                .andExpect(status().isOk());
    }
}
