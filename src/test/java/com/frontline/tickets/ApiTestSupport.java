package com.frontline.tickets;

import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
@Import(ApiTestSupport.FixedClock.class)
abstract class ApiTestSupport {

    /** "Now" for every API test: 18 Dec 2026, noon. The seeded events are after it, so claims for them stay allowed. */
    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);
        }
    }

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
    protected TicketTypeRepository ticketTypes;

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
