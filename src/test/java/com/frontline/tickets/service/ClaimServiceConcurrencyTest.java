package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Many requests at the same moment. Uses the real service and in-memory repositories, no web layer,
// so all threads really hit the lock together.
class ClaimServiceConcurrencyTest {

    private static final int THREADS = 20;
    private static final ClaimRequest AMA = new ClaimRequest("Ama Mensah", "0241234567", "ama@example.com");

    private ClaimRepository claims;
    private ClaimService service;

    @BeforeEach
    void setUp() {
        claims = new ClaimRepository();
        service = new ClaimService(claims, new TicketTypeRepository(), new EventRepository());
    }

    /** Starts every task at the same moment and waits for all of them. */
    private <T> List<Future<T>> runTogether(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (Callable<T> task : tasks) {
            futures.add(pool.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        pool.shutdown();
        pool.awaitTermination(10, TimeUnit.SECONDS);
        return futures;
    }

    @Test
    void manyThreadsWithTheSameKeyMakeOneClaim() throws Exception {
        String key = UUID.randomUUID().toString();
        List<Callable<ClaimService.ClaimResult>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            tasks.add(() -> service.claim(1L, 2L, key, AMA));
        }

        List<Future<ClaimService.ClaimResult>> results = runTogether(tasks);

        Set<Long> ids = new java.util.HashSet<>();
        int created = 0;
        for (Future<ClaimService.ClaimResult> f : results) {
            ClaimService.ClaimResult r = f.get();
            ids.add(r.claim().id());
            if (!r.replayed()) {
                created++;
            }
        }
        assertEquals(1, claims.findByTicketTypeId(2L).size(), "only one claim stored");
        assertEquals(Set.of(1L), ids, "every caller got the same claim");
        assertEquals(1, created, "exactly one 201, the rest are replays");
    }

    @Test
    void manyThreadsWithDifferentKeysOnFiveSeatsMakeExactlyFiveClaims() throws Exception {
        AtomicInteger soldOut = new AtomicInteger();
        List<Callable<Long>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            tasks.add(() -> {
                try {
                    return service.claim(2L, 3L, UUID.randomUUID().toString(), AMA).claim().id();
                } catch (SoldOutException e) {
                    soldOut.incrementAndGet();
                    return null;
                }
            });
        }

        List<Future<Long>> results = runTogether(tasks);

        List<Long> ids = new ArrayList<>();
        for (Future<Long> f : results) {
            if (f.get() != null) {
                ids.add(f.get());
            }
        }
        assertEquals(5, claims.countActiveByTicketTypeId(3L), "exactly the 5 seats are taken");
        assertEquals(5, ids.stream().collect(Collectors.toSet()).size(), "5 different claims");
        assertEquals(THREADS - 5, soldOut.get(), "everyone else got sold out (409)");
    }
}
