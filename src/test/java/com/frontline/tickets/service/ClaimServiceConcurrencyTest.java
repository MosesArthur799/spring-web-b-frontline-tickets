package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

// Many requests at the same moment. Uses the real service and in-memory repositories (no web layer),
// so all threads really reach the synchronized claim() method together.
class ClaimServiceConcurrencyTest {

    private static final int THREADS = 20;
    private static final int CONFERENCE_PASS_SEATS = 5;
    private static final long WAIT_MILLIS = 10_000;
    private static final ClaimRequest AMA = new ClaimRequest("Ama Mensah", "0241234567", "ama@example.com");

    private ClaimRepository claims;
    private ClaimService service;

    @BeforeEach
    void setUp() {
        claims = new ClaimRepository();
        service = new ClaimService(claims, new TicketTypeRepository(), new EventRepository(), new InventoryLock());
    }

    /**
     * Starts one thread per job. Every thread waits at the "start gate" until all are ready, then
     * they all run at once. Finally waits for every thread to finish (with a time limit).
     */
    private void runAllAtOnce(List<Runnable> jobs) throws InterruptedException {
        CountDownLatch startGate = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (Runnable job : jobs) {
            Thread thread = new Thread(() -> {
                try {
                    startGate.await();
                    job.run();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            threads.add(thread);
            thread.start();
        }
        startGate.countDown(); // open the gate: every thread starts now

        for (Thread thread : threads) {
            thread.join(WAIT_MILLIS);
            assertFalse(thread.isAlive(), "a thread did not finish in time");
        }
    }

    @Test
    void manyThreadsWithTheSameKeyMakeOneClaim() throws InterruptedException {
        String key = UUID.randomUUID().toString();
        List<ClaimService.ClaimResult> results = Collections.synchronizedList(new ArrayList<>());

        List<Runnable> jobs = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            jobs.add(() -> results.add(service.claim(1L, 2L, key, AMA)));
        }
        runAllAtOnce(jobs);

        Set<Long> ids = new HashSet<>();
        int created = 0;
        for (ClaimService.ClaimResult result : results) {
            ids.add(result.claim().id());
            if (!result.replayed()) {
                created++;
            }
        }
        assertEquals(THREADS, results.size(), "every thread got an answer");
        assertEquals(1, claims.findByTicketTypeId(2L).size(), "only one claim stored");
        assertEquals(Set.of(1L), ids, "every caller got the same claim");
        assertEquals(1, created, "exactly one 201, the rest are replays");
        assertEquals(1L, claims.findByIdempotencyKey(key).orElseThrow().getId(), "the stored key points at that claim");
    }

    @Test
    void manyThreadsWithDifferentKeysOnFiveSeatsMakeExactlyFiveClaims() throws InterruptedException {
        List<Long> claimIds = Collections.synchronizedList(new ArrayList<>());
        List<String> soldOut = Collections.synchronizedList(new ArrayList<>());

        List<Runnable> jobs = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            jobs.add(() -> {
                try {
                    String newKey = UUID.randomUUID().toString();
                    claimIds.add(service.claim(2L, 3L, newKey, AMA).claim().id());
                } catch (SoldOutException e) {
                    soldOut.add(e.getMessage());
                }
            });
        }
        runAllAtOnce(jobs);

        // The final stored state, not only what the threads saw:
        assertEquals(CONFERENCE_PASS_SEATS, claims.countActiveByTicketTypeId(3L), "exactly the 5 seats are taken");
        assertEquals(CONFERENCE_PASS_SEATS, claims.findByTicketTypeId(3L).size(), "no extra claim was stored");
        assertEquals(CONFERENCE_PASS_SEATS, new HashSet<>(claimIds).size(), "5 different claims");
        assertEquals(THREADS - CONFERENCE_PASS_SEATS, soldOut.size(), "everyone else got sold out (409)");
    }
}
