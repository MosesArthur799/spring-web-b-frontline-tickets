package com.frontline.tickets;

import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Shared set-up for every API test class:
 * - one Spring context for all of them (it starts once, so the tests stay fast),
 * - the in-memory data reset before every test, instead of restarting Spring each time,
 * - the fixtures (URIs, buyers, staff token) and request helpers used everywhere.
 */
@SpringBootTest(properties = "frontline.staff-token=" + ApiTestSupport.STAFF_TOKEN)
@AutoConfigureMockMvc
abstract class ApiTestSupport {

    static final String STAFF_HEADER = "X-Staff-Token";
    static final String STAFF_TOKEN = "test-staff";

    static final String EARLY_BIRD = "/api/events/1/ticket-types/2/claims";
    static final String GENERAL = "/api/events/1/ticket-types/1/claims";
    static final String CONFERENCE_PASS = "/api/events/2/ticket-types/3/claims"; // 5 seats

    static final String AMA = "{\"buyerName\":\"Ama Mensah\",\"buyerPhone\":\"+233241234567\",\"buyerEmail\":\"Ama@Example.com\"}";
    static final String KOFI = "{\"buyerName\":\"Kofi Boateng\",\"buyerPhone\":\"0201234567\",\"buyerEmail\":\"kofi@example.com\"}";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    private EventRepository events;

    @Autowired
    private TicketTypeRepository ticketTypes;

    @Autowired
    private ClaimRepository claims;

    /** Every test starts from the seeded data: 2 events, 3 ticket types, no claims, ids from 1. */
    @BeforeEach
    void resetData() {
        events.reset();
        ticketTypes.reset();
        claims.reset();
    }

    static String newKey() {
        return UUID.randomUUID().toString();
    }

    /** Adds the staff token to a request. */
    static MockHttpServletRequestBuilder asStaff(MockHttpServletRequestBuilder request) {
        return request.header(STAFF_HEADER, STAFF_TOKEN);
    }

    /** POST a claim. A null key sends no Idempotency-Key header. */
    ResultActions claim(String uri, String key, String body) throws Exception {
        MockHttpServletRequestBuilder request = post(uri).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mockMvc.perform(request);
    }

    /** Cancel a claim as staff. */
    ResultActions cancel(long claimId) throws Exception {
        return mockMvc.perform(asStaff(post("/api/claims/" + claimId + "/cancellation")));
    }
}
