package com.frontline.tickets.repository;

import com.frontline.tickets.model.Claim;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** In-memory claim storage. Storage only: no business rules live here. Claims are never deleted. */
@Repository
public class ClaimRepository {

    private final Map<Long, Claim> store = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    public Claim save(Claim claim) {
        Long id = claim.getId() != null ? claim.getId() : sequence.incrementAndGet();
        Claim saved = claim.withId(id);
        store.put(id, saved);
        return saved;
    }

    public Optional<Claim> findById(Long id) {
        return Optional.ofNullable(store.get(id));
    }

    /** All claims for one ticket type, oldest first, cancelled ones included. */
    public List<Claim> findByTicketTypeId(Long ticketTypeId) {
        return store.values().stream()
                .filter(c -> c.getTicketTypeId().equals(ticketTypeId))
                .sorted(Comparator.comparing(Claim::getId))
                .toList();
    }

    /** All claims for one buyer email (the service passes it already lowercased), oldest first. */
    public List<Claim> findByBuyerEmail(String buyerEmail) {
        return store.values().stream()
                .filter(c -> c.getBuyerEmail().equals(buyerEmail))
                .sorted(Comparator.comparing(Claim::getId))
                .toList();
    }

    public Optional<Claim> findByIdempotencyKey(String key) {
        return store.values().stream()
                .filter(c -> c.getIdempotencyKey().equals(key))
                .findFirst();
    }

    /** Seats in use for a ticket type: cancelled claims do not count. */
    public int countActiveByTicketTypeId(Long ticketTypeId) {
        int count = 0;
        for (Claim claim : findByTicketTypeId(ticketTypeId)) {
            if (claim.isActive()) {
                count++;
            }
        }
        return count;
    }
}
