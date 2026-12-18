package com.frontline.tickets.repository;

import com.frontline.tickets.model.Claim;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** In-memory claim storage. Storage only: no business rules live here. Claims are never deleted. */
@Repository
public class ClaimRepository {

    /** Oldest first by the time the claim was made; two claims made in the same instant go by id. */
    private static final Comparator<Claim> OLDEST_FIRST =
            Comparator.comparing(Claim::getClaimedAt).thenComparing(Claim::getId);

    private final Map<Long, Claim> store = new ConcurrentHashMap<>();

    /**
     * Idempotency key -> claim id. Works like a unique index on a key column in a database: one key
     * can belong to one claim only, and finding a claim by its key is one map read, not a scan.
     */
    private final Map<String, Long> idByKey = new ConcurrentHashMap<>();

    private final AtomicLong sequence = new AtomicLong();

    /**
     * Saves a claim. A new claim (no id yet) gets the next id and its key is added to the key index.
     * The key check is atomic by itself, so it is a real backstop even if a caller forgot the lock.
     * If the key already belongs to another claim the save is refused. The service's lock should
     * make that impossible, so it would be a bug: it fails loudly (500) instead of storing a duplicate.
     */
    public Claim save(Claim claim) {
        if (claim.getId() != null) {
            store.put(claim.getId(), claim);
            return claim;
        }
        // computeIfAbsent checks the key and records it in one atomic step, even without the lock.
        // The new id is only taken when the key is free, so a refused duplicate leaves no gap.
        AtomicBoolean keyWasFree = new AtomicBoolean(false);
        Long id = idByKey.computeIfAbsent(claim.getIdempotencyKey(), key -> {
            keyWasFree.set(true);
            return sequence.incrementAndGet();
        });
        if (!keyWasFree.get()) {
            throw new IllegalStateException("This idempotency key is already stored for claim " + id);
        }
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
                .sorted(OLDEST_FIRST)
                .toList();
    }

    /** All claims for one buyer email (the service passes it already lowercased), oldest first. */
    public List<Claim> findByBuyerEmail(String buyerEmail) {
        return store.values().stream()
                .filter(c -> c.getBuyerEmail().equals(buyerEmail))
                .sorted(OLDEST_FIRST)
                .toList();
    }

    /** The claim that owns this key, if any. Uses the key index, so it does not scan every claim. */
    public Optional<Claim> findByIdempotencyKey(String key) {
        Long id = idByKey.get(key);
        if (id == null) {
            return Optional.empty();
        }
        return findById(id);
    }

    /** Seats in use for a ticket type: cancelled claims do not count. */
    public long countActiveByTicketTypeId(Long ticketTypeId) {
        return store.values().stream()
                .filter(c -> c.getTicketTypeId().equals(ticketTypeId))
                .filter(Claim::isActive)
                .count();
    }

    /** Empties the store and starts ids from 1 again. Used by the tests to start each test clean. */
    public void reset() {
        store.clear();
        idByKey.clear();
        sequence.set(0);
    }
}
