package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

/** Shared fixtures for the service tests, so every test uses the same buyers. */
final class ClaimRequests {

    static final ClaimRequest AMA = new ClaimRequest("Ama Mensah", "+233241234567", "Ama@Example.com");
    static final ClaimRequest KOFI = new ClaimRequest("Kofi Boateng", "0201234567", "kofi@example.com");

    /** 18 Dec 2026, noon: before both seeded events, so claims for them are allowed. */
    static final Clock NOW = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);

    private ClaimRequests() {
    }

    /** A service on fresh seeded data: 2 events, 3 ticket types (Conference pass has 5 seats), no claims. */
    static ClaimService newService(ClaimRepository claims) {
        return new ClaimService(claims, new TicketTypeRepository(), new EventRepository(), new InventoryLock(), NOW);
    }
}
