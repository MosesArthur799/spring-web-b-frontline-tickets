package com.frontline.tickets.repository;

import com.frontline.tickets.model.Claim;
import com.frontline.tickets.model.ClaimStatus;
import com.frontline.tickets.model.Event;
import com.frontline.tickets.model.TicketType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// Storage only: ids, lookups, ordering, the key index, and the active-seat count.
class ClaimRepositoryTest {

    private static final Event HIGHLIFE_NIGHT =
            new Event(1L, "Highlife Night", "Accra Arena", LocalDateTime.of(2026, 12, 19, 20, 0));
    private static final TicketType GENERAL = new TicketType(1L, 1L, "General admission", new BigDecimal("150.00"), 500);
    private static final TicketType EARLY_BIRD = new TicketType(2L, 1L, "Early bird", new BigDecimal("100.00"), 50);
    private static final Instant NOON = Instant.parse("2026-12-18T12:00:00Z");

    private final ClaimRepository repository = new ClaimRepository();

    private Claim claim(TicketType ticketType, String email, String key, Instant claimedAt) {
        return Claim.newActive(HIGHLIFE_NIGHT, ticketType, "Ama", "0241234567", email, key, claimedAt);
    }

    @Test
    void givesNewClaimsTheNextId() {
        assertEquals(1L, repository.save(claim(EARLY_BIRD, "a@x.com", "k1", NOON)).getId());
        assertEquals(2L, repository.save(claim(EARLY_BIRD, "a@x.com", "k2", NOON)).getId());
    }

    @Test
    void savingAnExistingClaimKeepsItsId() {
        Claim saved = repository.save(claim(EARLY_BIRD, "a@x.com", "k1", NOON));
        Claim cancelled = repository.save(saved.withCancellation(Instant.now()));

        assertEquals(saved.getId(), cancelled.getId());
        assertEquals(ClaimStatus.CANCELLED, repository.findById(saved.getId()).orElseThrow().getStatus());
    }

    @Test
    void findsByTicketTypeOldestFirstByClaimTime() {
        repository.save(claim(EARLY_BIRD, "a@x.com", "k1", NOON.plusSeconds(60)));
        repository.save(claim(GENERAL, "a@x.com", "k2", NOON));
        repository.save(claim(EARLY_BIRD, "a@x.com", "k3", NOON)); // made earlier, saved later

        List<Claim> found = repository.findByTicketTypeId(2L);
        assertEquals(2, found.size());
        assertEquals("k3", found.get(0).getIdempotencyKey());
        assertEquals("k1", found.get(1).getIdempotencyKey());
    }

    @Test
    void findsByEmailAndByKey() {
        repository.save(claim(EARLY_BIRD, "a@x.com", "k1", NOON));
        repository.save(claim(EARLY_BIRD, "b@x.com", "k2", NOON));

        assertEquals(1, repository.findByBuyerEmail("b@x.com").size());
        assertEquals("b@x.com", repository.findByIdempotencyKey("k2").orElseThrow().getBuyerEmail());
        assertTrue(repository.findByIdempotencyKey("nope").isEmpty());
        assertTrue(repository.findById(99L).isEmpty());
    }

    @Test
    void refusesASecondClaimWithTheSameKey() {
        repository.save(claim(EARLY_BIRD, "a@x.com", "k1", NOON));

        assertThrows(IllegalStateException.class, () -> repository.save(claim(GENERAL, "b@x.com", "k1", NOON)));
        assertEquals(1L, repository.findByIdempotencyKey("k1").orElseThrow().getId(), "the key still points at claim 1");
        assertTrue(repository.findByTicketTypeId(1L).isEmpty(), "the duplicate was not stored");
        assertEquals(2L, repository.save(claim(EARLY_BIRD, "c@x.com", "k2", NOON)).getId(), "no id was used up");
    }

    @Test
    void countsOnlyActiveClaims() {
        Claim first = repository.save(claim(EARLY_BIRD, "a@x.com", "k1", NOON));
        repository.save(claim(EARLY_BIRD, "a@x.com", "k2", NOON));
        repository.save(first.withCancellation(Instant.now()));

        assertEquals(1, repository.countActiveByTicketTypeId(2L));
    }

    @Test
    void resetEmptiesTheStoreAndStartsIdsAgain() {
        repository.save(claim(EARLY_BIRD, "a@x.com", "k1", NOON));
        repository.reset();

        assertTrue(repository.findByIdempotencyKey("k1").isEmpty());
        assertEquals(1L, repository.save(claim(EARLY_BIRD, "a@x.com", "k1", NOON)).getId());
    }
}
