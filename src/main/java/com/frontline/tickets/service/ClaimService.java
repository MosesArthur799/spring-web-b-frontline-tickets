package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.exception.EventStartedException;
import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.model.Claim;
import com.frontline.tickets.model.Event;
import com.frontline.tickets.model.TicketType;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * All the claim rules live here: the retry check, the 404 checks, the seat count, the copies made
 * onto the claim, and cancellation.
 *
 * What the lock protects (see InventoryLock):
 * - Active claims for a ticket type never go above its capacity at the moment they are made.
 * - One idempotency key belongs to at most one claim, so a retry can never make a second claim.
 * - A cancelled claim never becomes active again.
 * claim() and cancel() run inside synchronized (inventoryLock). TicketTypeService.update/delete and
 * EventService.delete use the same lock, so a capacity cut or a delete cannot happen in the middle
 * of a seat count. The lock works inside one running copy of the app only (one JVM).
 *
 * Every decision is logged with the key, never with the buyer's name, phone or email.
 */
@Service
public class ClaimService {

    private static final Logger log = LoggerFactory.getLogger(ClaimService.class);

    /** The result of a POST: the claim, and whether it was a replay (true) or a new claim (false). */
    public record ClaimResult(ClaimResponse claim, boolean replayed) {}

    private final ClaimRepository claimRepository;
    private final TicketTypeRepository ticketTypeRepository;
    private final EventRepository eventRepository;
    private final InventoryLock inventoryLock;
    private final Clock clock;

    public ClaimService(ClaimRepository claimRepository, TicketTypeRepository ticketTypeRepository,
                        EventRepository eventRepository, InventoryLock inventoryLock, Clock clock) {
        this.claimRepository = claimRepository;
        this.ticketTypeRepository = ticketTypeRepository;
        this.eventRepository = eventRepository;
        this.inventoryLock = inventoryLock;
        this.clock = clock;
    }

    /** Claim one ticket. Follows the order of checks in the design note, section 5. */
    public ClaimResult claim(Long eventId, Long ticketTypeId, String idempotencyKey, ClaimRequest request) {
        // 1. Clean up the input. The controller has already checked the key and the body.
        String key = cleanKey(idempotencyKey);
        String name = request.buyerName();
        String phone = cleanPhone(request.buyerPhone());
        String email = cleanEmail(request.buyerEmail());

        // Only one claim, cancel or capacity change at a time from here on (one JVM only).
        synchronized (inventoryLock) {
            // 2. Seen this key before? Same request -> the stored claim again; different request -> 422.
            Optional<Claim> existing = claimRepository.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                Claim stored = existing.get();
                if (isSameRequest(stored, eventId, ticketTypeId, name, phone, email)) {
                    log.info("Replayed claim {} for key {}", stored.getId(), key);
                    return new ClaimResult(toResponse(stored), true);
                }
                log.warn("Refused claim: key {} already belongs to claim {}, which was a different request",
                        key, stored.getId());
                throw new IdempotencyKeyReusedException(
                        "Idempotency-Key " + key + " was already used for a different request");
            }

            // 3. The event and ticket type must exist and belong together -> otherwise 404.
            Event event = findEvent(eventId);
            TicketType ticketType = findTicketType(eventId, ticketTypeId);

            // The event must not have started yet -> otherwise 409.
            if (!event.getStartsAt().isAfter(LocalDateTime.now(clock))) {
                log.warn("Refused claim: event {} has already started, key {}", eventId, key);
                throw new EventStartedException("Event " + eventId + " has already started");
            }

            // 4. Seats left = capacity - active claims. None left -> 409.
            long seatsTaken = claimRepository.countActiveByTicketTypeId(ticketTypeId);
            if (seatsTaken >= ticketType.getCapacity()) {
                log.warn("Refused claim: ticket type {} is sold out ({} of {} seats taken), key {}",
                        ticketTypeId, seatsTaken, ticketType.getCapacity(), key);
                throw new SoldOutException("Ticket type " + ticketTypeId + " is sold out");
            }

            // 5. Copy the names and price onto the claim, then save it with its key -> 201.
            Claim newClaim = Claim.newActive(event, ticketType, name, phone, email, key, Instant.now(clock));
            Claim saved = claimRepository.save(newClaim);
            log.info("Created claim {} for ticket type {} with key {}", saved.getId(), ticketTypeId, key);
            return new ClaimResult(toResponse(saved), false);
        }
    }

    /** Claim history for one ticket type, oldest first. 404 if the event or ticket type is gone. */
    public List<ClaimResponse> history(Long eventId, Long ticketTypeId) {
        findEvent(eventId);
        findTicketType(eventId, ticketTypeId);
        return toResponses(claimRepository.findByTicketTypeId(ticketTypeId));
    }

    /** One claim by id; works even after its event or ticket type was deleted. */
    public ClaimResponse get(Long claimId) {
        return toResponse(findClaim(claimId));
    }

    /** All claims for one buyer, oldest first. */
    public List<ClaimResponse> findByBuyerEmail(String buyerEmail) {
        return toResponses(claimRepository.findByBuyerEmail(cleanEmail(buyerEmail)));
    }

    /** One-way cancellation. Cancelling twice changes nothing and keeps the first cancel time. */
    public ClaimResponse cancel(Long claimId) {
        // Same lock as claim(): a seat is never freed in the middle of a seat count (one JVM only).
        synchronized (inventoryLock) {
            Claim claim = findClaim(claimId);
            if (!claim.isActive()) {
                return toResponse(claim);
            }
            Claim cancelled = claimRepository.save(claim.withCancellation(Instant.now(clock)));
            log.info("Cancelled claim {}; its seat is free again", claimId);
            return toResponse(cancelled);
        }
    }

    // ---- lookups that throw 404 ----

    private Event findEvent(Long eventId) {
        Optional<Event> event = eventRepository.findById(eventId);
        if (event.isEmpty()) {
            throw new NotFoundException("Event " + eventId + " not found");
        }
        return event.get();
    }

    private TicketType findTicketType(Long eventId, Long ticketTypeId) {
        Optional<TicketType> ticketType = ticketTypeRepository.findById(ticketTypeId);
        if (ticketType.isEmpty() || !ticketType.get().getEventId().equals(eventId)) {
            throw new NotFoundException("Ticket type " + ticketTypeId + " not found for event " + eventId);
        }
        return ticketType.get();
    }

    private Claim findClaim(Long claimId) {
        Optional<Claim> claim = claimRepository.findById(claimId);
        if (claim.isEmpty()) {
            throw new NotFoundException("Claim " + claimId + " not found");
        }
        return claim.get();
    }

    // ---- the "same request" rule ----

    private static boolean isSameRequest(Claim stored, Long eventId, Long ticketTypeId,
                                         String name, String phone, String email) {
        return stored.getEventId().equals(eventId)
                && stored.getTicketTypeId().equals(ticketTypeId)
                && stored.getBuyerName().equalsIgnoreCase(name)
                && stored.getBuyerPhone().equals(phone)
                && stored.getBuyerEmail().equals(email);
    }

    // ---- clean-up of input ----

    /**
     * Stored in lowercase, so upper and lower case count as the same key. Whether the key is there
     * and is a UUID is checked in one place only: the controller, together with the body.
     */
    static String cleanKey(String key) {
        return key.trim().toLowerCase();
    }

    /** Digits only: "+233241234567" becomes "233241234567". */
    static String cleanPhone(String phone) {
        if (phone.startsWith("+")) {
            return phone.substring(1);
        }
        return phone;
    }

    static String cleanEmail(String email) {
        return email.trim().toLowerCase();
    }

    // ---- model -> DTO ----

    static ClaimResponse toResponse(Claim c) {
        return new ClaimResponse(c.getId(), c.getEventId(), c.getTicketTypeId(),
                c.getEventName(), c.getTicketTypeName(), c.getPrice(),
                c.getBuyerName(), c.getBuyerPhone(), c.getBuyerEmail(),
                c.getStatus(), c.getClaimedAt(), c.getCancelledAt());
    }

    private static List<ClaimResponse> toResponses(List<Claim> claims) {
        List<ClaimResponse> responses = new ArrayList<>();
        for (Claim claim : claims) {
            responses.add(toResponse(claim));
        }
        return responses;
    }
}
