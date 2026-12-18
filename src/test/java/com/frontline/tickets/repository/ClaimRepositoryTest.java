package com.frontline.tickets.repository;

import com.frontline.tickets.model.Claim;
import com.frontline.tickets.model.ClaimStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// Storage only: ids, lookups, ordering, and the active-seat count.
class ClaimRepositoryTest {

    private final ClaimRepository repository = new ClaimRepository();

    private Claim claim(Long ticketTypeId, String email, String key) {
        return new Claim(null, 1L, ticketTypeId, "Highlife Night", "Early bird", new BigDecimal("100.00"),
                "Ama", "0241234567", email, ClaimStatus.ACTIVE, Instant.now(), null, key);
    }

    @Test
    void givesNewClaimsTheNextId() {
        assertEquals(1L, repository.save(claim(2L, "a@x.com", "k1")).getId());
        assertEquals(2L, repository.save(claim(2L, "a@x.com", "k2")).getId());
    }

    @Test
    void savingAnExistingClaimKeepsItsId() {
        Claim saved = repository.save(claim(2L, "a@x.com", "k1"));
        Claim cancelled = repository.save(saved.withCancellation(Instant.now()));

        assertEquals(saved.getId(), cancelled.getId());
        assertEquals(ClaimStatus.CANCELLED, repository.findById(saved.getId()).orElseThrow().getStatus());
    }

    @Test
    void findsByTicketTypeOldestFirst() {
        repository.save(claim(2L, "a@x.com", "k1"));
        repository.save(claim(1L, "a@x.com", "k2"));
        repository.save(claim(2L, "a@x.com", "k3"));

        List<Claim> found = repository.findByTicketTypeId(2L);
        assertEquals(2, found.size());
        assertEquals(1L, found.get(0).getId());
        assertEquals(3L, found.get(1).getId());
    }

    @Test
    void findsByEmailAndByKey() {
        repository.save(claim(2L, "a@x.com", "k1"));
        repository.save(claim(2L, "b@x.com", "k2"));

        assertEquals(1, repository.findByBuyerEmail("b@x.com").size());
        assertEquals("b@x.com", repository.findByIdempotencyKey("k2").orElseThrow().getBuyerEmail());
        assertTrue(repository.findByIdempotencyKey("nope").isEmpty());
        assertTrue(repository.findById(99L).isEmpty());
    }

    @Test
    void countsOnlyActiveClaims() {
        Claim first = repository.save(claim(2L, "a@x.com", "k1"));
        repository.save(claim(2L, "a@x.com", "k2"));
        repository.save(first.withCancellation(Instant.now()));

        assertEquals(1, repository.countActiveByTicketTypeId(2L));
    }
}
